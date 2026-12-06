package pl.iptv.owntv.uinuvio.catchup

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import pl.iptv.owntv.uinuvio.BuildConfig
import pl.iptv.owntv.uinuvio.engine.NuvioShowIdentity
import java.io.File
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit

@Immutable
data class NuvioPerson(val name: String, val role: String)

@Immutable
data class NuvioProgrammeMeta(
    val title: String,
    val overview: String? = null,
    val rating: Double? = null,
    val voteCount: Int? = null,
    val year: Int? = null,
    val genres: List<String> = emptyList(),
    val isSeries: Boolean? = null,
    val backdropUrl: String? = null,
    val posterUrl: String? = null,
    val logoUrl: String? = null,
    val cast: List<NuvioPerson> = emptyList(),
    val directors: List<String> = emptyList(),
    val sourceLabel: String = "EPG",
)

@Immutable
data class NuvioEpisodeMeta(
    val season: Int,
    val episode: Int,
    val name: String? = null,
    val overview: String? = null,
    val stillUrl: String? = null,
)

/**
 * Bogate metadane strony programu i odcinkow: TheTVDB v4 (polskie seriale i opisy odcinkow)
 * + TMDB v3 `pl-PL` (oceny, gatunki, obsada, tla i plakaty). Uruchamiane wylacznie na zadanie dla otwartej strony.
 */
class NuvioProgrammeMetaResolver(
    context: Context,
    baseHttp: OkHttpClient,
) {
    private val appCtx = context.applicationContext
    private val cacheDir = File(File(appCtx.filesDir, "nuvio_ui"), "meta_cache").apply { mkdirs() }
    private val progCacheFile = File(cacheDir, "prog_meta_v1.json")
    private val tokenSp = appCtx.getSharedPreferences(SP_TVDB, Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val client by lazy {
        baseHttp.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }
    private var progMem: JSONObject? = null

    @Volatile
    private var lastTvdbStatus: String = if (BuildConfig.TVDB_API_KEY.isBlank()) "brak klucza" else "gotowy"

    @Volatile
    private var lastTmdbStatus: String = if (BuildConfig.TMDB_API_KEY.isBlank()) "brak klucza" else "gotowy"

    fun tvdbStatus(): String = lastTvdbStatus
    fun tmdbStatus(): String = lastTmdbStatus

    suspend fun resolveProgramme(title: String, isSeriesHint: Boolean): NuvioProgrammeMeta? {
        val displayTitle = NuvioShowIdentity.showDisplayTitle(title)
        val normKey = NuvioShowIdentity.normalizeTitle(displayTitle)
        if (normKey.length < 2) return null
        val cacheKey = "$normKey|${if (isSeriesHint) 1 else 0}"
        return withContext(Dispatchers.IO) {
            lock.withLock {
                val cache = loadProgCacheLocked()
                cache.optJSONObject(cacheKey)?.let { row ->
                    val ttl = if (row.has("m")) HIT_TTL_MS else MISS_TTL_MS
                    if (System.currentTimeMillis() - row.optLong("t") < ttl) {
                        val m = row.optJSONObject("m") ?: return@withLock null
                        return@withLock metaFromJson(m)
                    }
                }
                val tmdb = runCatching { fetchTmdbMeta(displayTitle, isSeriesHint) }
                    .onFailure { lastTmdbStatus = "błąd: ${it.message?.take(40)}"; Log.w(TAG, "tmdb: ${it.message}") }
                    .getOrNull()
                val tvdb = if (isSeriesHint || tmdb == null || tmdb.isSeries == true) {
                    runCatching { fetchTvdbSeriesMeta(displayTitle)?.second }
                        .onFailure { lastTvdbStatus = "błąd: ${it.message?.take(40)}"; Log.w(TAG, "tvdb: ${it.message}") }
                        .getOrNull()
                } else null

                val merged = mergeMeta(displayTitle, tmdb, tvdb)
                val entry = JSONObject().put("t", System.currentTimeMillis())
                if (merged != null) entry.put("m", metaToJson(merged))
                if (cache.length() > MAX_CACHE_ENTRIES) {
                    cache.keys().next()?.let { cache.remove(it) }
                }
                cache.put(cacheKey, entry)
                saveProgCacheLocked(cache)
                merged
            }
        }
    }

    suspend fun resolveEpisode(title: String, season: Int?, episode: Int?): NuvioEpisodeMeta? {
        if (episode == null || BuildConfig.TVDB_API_KEY.isBlank()) return null
        val displayTitle = NuvioShowIdentity.showDisplayTitle(title)
        val normKey = NuvioShowIdentity.normalizeTitle(displayTitle)
        if (normKey.length < 2) return null
        return withContext(Dispatchers.IO) {
            lock.withLock {
                val hit = runCatching { fetchTvdbSeriesMeta(displayTitle) }.getOrNull() ?: return@withLock null
                val eps = runCatching { fetchTvdbEpisodesLocked(hit.first) }.getOrNull() ?: return@withLock null
                val found = if (season != null) {
                    eps.firstOrNull { it.optInt("s") == season && it.optInt("e") == episode }
                } else {
                    eps.filter { it.optInt("s") > 0 && it.optInt("e") == episode }.singleOrNull()
                        ?: eps.firstOrNull { it.optInt("a") == episode }
                } ?: return@withLock null
                NuvioEpisodeMeta(
                    season = found.optInt("s", season ?: 0),
                    episode = found.optInt("e", episode),
                    name = found.optString("n").takeIf { it.isNotBlank() && it != "null" },
                    overview = found.optString("o").takeIf { it.isNotBlank() && it != "null" },
                    stillUrl = found.optString("i").takeIf { it.startsWith("http") },
                )
            }
        }
    }

    private fun mergeMeta(title: String, tmdb: NuvioProgrammeMeta?, tvdb: NuvioProgrammeMeta?): NuvioProgrammeMeta? {
        if (tmdb == null && tvdb == null) return null
        val sourceLabel = when {
            tvdb != null && tmdb != null -> "TVDB + TMDB"
            tvdb != null -> "TVDB"
            else -> "TMDB"
        }
        return NuvioProgrammeMeta(
            title = tvdb?.title?.takeIf { it.isNotBlank() } ?: tmdb?.title ?: title,
            overview = tvdb?.overview?.takeIf { it.isNotBlank() } ?: tmdb?.overview,
            rating = tmdb?.rating,
            voteCount = tmdb?.voteCount,
            year = tmdb?.year ?: tvdb?.year,
            genres = (tmdb?.genres.orEmpty().ifEmpty { tvdb?.genres.orEmpty() }).distinct(),
            isSeries = tmdb?.isSeries ?: tvdb?.isSeries,
            backdropUrl = tmdb?.backdropUrl ?: tvdb?.backdropUrl,
            posterUrl = tmdb?.posterUrl ?: tvdb?.posterUrl,
            logoUrl = tvdb?.logoUrl ?: tmdb?.logoUrl,
            cast = tmdb?.cast.orEmpty(),
            directors = tmdb?.directors.orEmpty(),
            sourceLabel = sourceLabel,
        )
    }

    // ---- TMDB v3 ----
    private fun fetchTmdbMeta(title: String, isSeriesHint: Boolean): NuvioProgrammeMeta? {
        val apiKey = BuildConfig.TMDB_API_KEY.trim()
        if (apiKey.isBlank()) return null
        val encoded = URLEncoder.encode(title, "UTF-8")
        val searchUrl = "https://api.themoviedb.org/3/search/multi?api_key=$apiKey&language=pl-PL&include_adult=false&query=$encoded"
        val results = httpGetJson(searchUrl)?.optJSONArray("results") ?: return null
        val targetNorm = NuvioShowIdentity.normalizeTitle(title)
        var picked: JSONObject? = null
        for (i in 0 until minOf(results.length(), 8)) {
            val item = results.optJSONObject(i) ?: continue
            val mediaType = item.optString("media_type")
            if (mediaType != "tv" && mediaType != "movie") continue
            val candTitle = item.optString(if (mediaType == "tv") "name" else "title")
            val origTitle = item.optString(if (mediaType == "tv") "original_name" else "original_title")
            if (NuvioShowIdentity.normalizeTitle(candTitle) == targetNorm ||
                NuvioShowIdentity.normalizeTitle(origTitle) == targetNorm
            ) {
                picked = item
                break
            }
            if (picked == null && (isSeriesHint && mediaType == "tv" || !isSeriesHint)) {
                picked = item
            }
        }
        val match = picked ?: return null
        val mediaType = match.optString("media_type")
        val id = match.optLong("id", 0L)
        if (id <= 0L) return null
        val detailUrl = "https://api.themoviedb.org/3/$mediaType/$id?api_key=$apiKey&language=pl-PL&append_to_response=credits"
        val detail = httpGetJson(detailUrl) ?: match
        val genres = ArrayList<String>(4)
        detail.optJSONArray("genres")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }?.let { genres.add(it) }
            }
        }
        val cast = ArrayList<NuvioPerson>(12)
        val directors = ArrayList<String>(2)
        detail.optJSONObject("credits")?.let { cred ->
            cred.optJSONArray("cast")?.let { arr ->
                for (i in 0 until minOf(arr.length(), 14)) {
                    val p = arr.optJSONObject(i) ?: continue
                    val n = p.optString("name").takeIf { it.isNotBlank() } ?: continue
                    val ch = p.optString("character").takeIf { it.isNotBlank() } ?: "Obsada"
                    cast.add(NuvioPerson(n, ch))
                }
            }
            cred.optJSONArray("crew")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONObject(i) ?: continue
                    if (p.optString("job").equals("Director", ignoreCase = true)) {
                        p.optString("name").takeIf { it.isNotBlank() }?.let { directors.add(it) }
                    }
                }
            }
        }
        val backdrop = detail.optString("backdrop_path").takeIf { it.startsWith("/") }
            ?.let { "https://image.tmdb.org/t/p/w780$it" }
        val poster = detail.optString("poster_path").takeIf { it.startsWith("/") }
            ?.let { "https://image.tmdb.org/t/p/w342$it" }
        val dateStr = detail.optString(if (mediaType == "tv") "first_air_date" else "release_date")
        val year = dateStr.take(4).toIntOrNull()
        val rating = detail.optDouble("vote_average", 0.0).takeIf { it > 0.0 }
        val votes = detail.optInt("vote_count", 0).takeIf { it > 0 }
        lastTmdbStatus = "ok"
        return NuvioProgrammeMeta(
            title = detail.optString(if (mediaType == "tv") "name" else "title").ifBlank { title },
            overview = detail.optString("overview").takeIf { it.isNotBlank() && it != "null" },
            rating = rating,
            voteCount = votes,
            year = year,
            genres = genres,
            isSeries = mediaType == "tv",
            backdropUrl = backdrop,
            posterUrl = poster,
            cast = cast,
            directors = directors.distinct(),
            sourceLabel = "TMDB",
        )
    }

    // ---- TheTVDB v4 ----
    private fun fetchTvdbSeriesMeta(title: String): Pair<Long, NuvioProgrammeMeta>? {
        val apiKey = BuildConfig.TVDB_API_KEY.trim()
        if (apiKey.isBlank()) return null
        val token = tvdbToken(apiKey) ?: return null
        val targetNorm = fold(title)
        val encoded = URLEncoder.encode(title, "UTF-8")
        val searchJson = tvdbGet(token, "$TVDB_BASE/search?query=$encoded&type=series") ?: return null
        val arr = searchJson.optJSONArray("data") ?: return null
        var hit: JSONObject? = null
        for (i in 0 until minOf(arr.length(), 8)) {
            val item = arr.optJSONObject(i) ?: continue
            val name = item.optString("name")
            val polName = item.optJSONObject("translations")?.optString("pol")
            if (fold(name) == targetNorm || (!polName.isNullOrBlank() && fold(polName) == targetNorm)) {
                hit = item
                break
            }
            if (hit == null && i == 0) hit = item
        }
        val selected = hit ?: return null
        val id = selected.optString("tvdb_id").toLongOrNull() ?: selected.optLong("id", 0L)
        if (id <= 0L) return null
        val trPol = tvdbGet(token, "$TVDB_BASE/series/$id/translations/pol")?.optJSONObject("data")
        val polTitle = trPol?.optString("name")?.takeIf { it.isNotBlank() && it != "null" }
            ?: selected.optJSONObject("translations")?.optString("pol")?.takeIf { it.isNotBlank() && it != "null" }
            ?: selected.optString("name")
        val polOverview = trPol?.optString("overview")?.takeIf { it.isNotBlank() && it != "null" }
            ?: selected.optJSONObject("overviews")?.optString("pol")?.takeIf { it.isNotBlank() && it != "null" }
            ?: selected.optString("overview").takeIf { it.isNotBlank() && it != "null" }
        val imgRaw = selected.optString("image_url").takeIf { it.isNotBlank() && it != "null" }
        val posterUrl = imgRaw?.let { if (it.startsWith("http")) it else "$TVDB_ART$it" }
        val year = selected.optString("year").take(4).toIntOrNull()
        lastTvdbStatus = "zalogowano"
        return id to NuvioProgrammeMeta(
            title = polTitle.ifBlank { title },
            overview = polOverview,
            year = year,
            isSeries = true,
            posterUrl = posterUrl,
            sourceLabel = "TVDB",
        )
    }

    private fun fetchTvdbEpisodesLocked(seriesId: Long): List<JSONObject>? {
        val f = File(cacheDir, "tvdb_ep_$seriesId.json")
        runCatching { JSONObject(f.readText()) }.getOrNull()?.let { obj ->
            if (System.currentTimeMillis() - obj.optLong("t") < EP_TTL_MS) {
                return obj.optJSONArray("e")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
            }
        }
        val apiKey = BuildConfig.TVDB_API_KEY.trim()
        if (apiKey.isBlank()) return null
        val token = tvdbToken(apiKey) ?: return null
        val out = JSONArray()
        var page = 0
        while (page < 6) {
            val d = tvdbGet(token, "$TVDB_BASE/series/$seriesId/episodes/default/pol?page=$page") ?: break
            val eps = d.optJSONObject("data")?.optJSONArray("episodes") ?: break
            for (i in 0 until eps.length()) {
                val e = eps.optJSONObject(i) ?: continue
                val img = e.optString("image").takeIf { it.isNotBlank() && it != "null" }
                    ?.let { if (it.startsWith("http")) it else "$TVDB_ART$it" }
                out.put(
                    JSONObject()
                        .put("s", e.optInt("seasonNumber"))
                        .put("e", e.optInt("number"))
                        .put("a", e.optInt("absoluteNumber"))
                        .put("n", e.optString("name").takeIf { it != "null" })
                        .put("o", e.optString("overview").takeIf { it != "null" }?.take(500))
                        .put("i", img),
                )
            }
            val next = d.optJSONObject("links")?.optString("next")
            if (next.isNullOrBlank() || next == "null") break
            page++
        }
        runCatching {
            f.writeText(JSONObject().put("t", System.currentTimeMillis()).put("e", out).toString())
        }
        return (0 until out.length()).mapNotNull { out.optJSONObject(it) }
    }

    private fun tvdbToken(apiKey: String): String? {
        val savedAt = tokenSp.getLong("token_ts", 0L)
        val cached = tokenSp.getString("token", null)
        if (!cached.isNullOrBlank() && System.currentTimeMillis() - savedAt < TOKEN_DAYS * 86_400_000L) {
            return cached
        }
        val body = JSONObject().put("apikey", apiKey).toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val req = Request.Builder().url("$TVDB_BASE/login").post(body).build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    lastTvdbStatus = "HTTP ${resp.code}"
                    return@runCatching null
                }
                val token = JSONObject(resp.body.string()).optJSONObject("data")?.optString("token")
                if (!token.isNullOrBlank()) {
                    tokenSp.edit().putString("token", token).putLong("token_ts", System.currentTimeMillis()).apply()
                    lastTvdbStatus = "zalogowano"
                    token
                } else null
            }
        }.onFailure { lastTvdbStatus = "błąd: ${it.message?.take(40)}" }.getOrNull()
    }

    private fun tvdbGet(token: String, url: String): JSONObject? {
        val req = Request.Builder().url(url).header("Authorization", "Bearer $token").build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                JSONObject(resp.body.string())
            }
        }.getOrNull()
    }

    private fun httpGetJson(url: String): JSONObject? {
        val req = Request.Builder().url(url).build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                JSONObject(resp.body.string())
            }
        }.getOrNull()
    }

    private fun loadProgCacheLocked(): JSONObject {
        progMem?.let { return it }
        val loaded = if (progCacheFile.isFile) {
            runCatching { JSONObject(progCacheFile.readText()) }.getOrElse { JSONObject() }
        } else JSONObject()
        progMem = loaded
        return loaded
    }

    private fun saveProgCacheLocked(obj: JSONObject) {
        progMem = obj
        runCatching { progCacheFile.writeText(obj.toString()) }
    }

    private fun metaToJson(m: NuvioProgrammeMeta): JSONObject = JSONObject().apply {
        put("title", m.title)
        put("overview", m.overview)
        if (m.rating != null) put("rating", m.rating)
        if (m.voteCount != null) put("votes", m.voteCount)
        if (m.year != null) put("year", m.year)
        put("genres", JSONArray(m.genres))
        if (m.isSeries != null) put("isSeries", m.isSeries)
        put("backdrop", m.backdropUrl)
        put("poster", m.posterUrl)
        put("logo", m.logoUrl)
        put("source", m.sourceLabel)
        put("directors", JSONArray(m.directors))
        val castArr = JSONArray()
        m.cast.forEach { castArr.put(JSONObject().put("n", it.name).put("r", it.role)) }
        put("cast", castArr)
    }

    private fun metaFromJson(o: JSONObject): NuvioProgrammeMeta {
        val genres = o.optJSONArray("genres")?.let { a ->
            (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
        }.orEmpty()
        val directors = o.optJSONArray("directors")?.let { a ->
            (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
        }.orEmpty()
        val cast = o.optJSONArray("cast")?.let { a ->
            (0 until a.length()).mapNotNull {
                val p = a.optJSONObject(it) ?: return@mapNotNull null
                NuvioPerson(p.optString("n"), p.optString("r"))
            }
        }.orEmpty()
        return NuvioProgrammeMeta(
            title = o.optString("title"),
            overview = o.optString("overview").takeIf { it.isNotBlank() && it != "null" },
            rating = if (o.has("rating")) o.optDouble("rating") else null,
            voteCount = if (o.has("votes")) o.optInt("votes") else null,
            year = if (o.has("year")) o.optInt("year") else null,
            genres = genres,
            isSeries = if (o.has("isSeries")) o.optBoolean("isSeries") else null,
            backdropUrl = o.optString("backdrop").takeIf { it.startsWith("http") },
            posterUrl = o.optString("poster").takeIf { it.startsWith("http") },
            logoUrl = o.optString("logo").takeIf { it.startsWith("http") },
            cast = cast,
            directors = directors,
            sourceLabel = o.optString("source", "TMDB"),
        )
    }

    private fun fold(raw: String): String {
        val lower = raw.lowercase(Locale.ROOT).replace('ł', 'l')
        return Normalizer.normalize(lower, Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()
    }

    companion object {
        private const val TAG = "ForkNuvioMeta"
        private const val TVDB_BASE = "https://api4.thetvdb.com/v4"
        private const val TVDB_ART = "https://artworks.thetvdb.com"
        private const val SP_TVDB = "nuvio_tvdb_auth"
        private const val TOKEN_DAYS = 25L
        private const val HIT_TTL_MS = 7L * 86_400_000L
        private const val MISS_TTL_MS = 86_400_000L
        private const val EP_TTL_MS = 3L * 86_400_000L
        private const val MAX_CACHE_ENTRIES = 600
    }
}
