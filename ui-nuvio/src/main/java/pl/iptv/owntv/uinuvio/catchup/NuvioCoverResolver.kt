package pl.iptv.owntv.uinuvio.catchup

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioTitleNormalizer
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 5-stopniowa kaskada okladek Live TV (cel > 80% pokrycia, limit 3 rownoleglych zapytan IO,
 * trwaly cache dyskowy trafien i nietrafien z TTL 24 h):
 * 1. Obraz z EPG + wspoldzielenie miedzy emisjami tej samej serii,
 * 2. AIOMetadata (opcjonalne, gdy dostepne),
 * 3. TMDB po agresywnej polskiej normalizacji tytulu EPG (z odcinaniem sufiksow),
 * 4. Fanart.tv (opcjonalny klucz),
 * 5. Sygnal braku kadru (UI wyswietla estetyczna karte zastepcza z logo kanalu epg.ovh / M3U).
 */
class NuvioCoverResolver(
    context: Context,
    baseHttp: OkHttpClient,
) {
    private val cacheFile = File(File(context.applicationContext.filesDir, "nuvio_ui").apply { mkdirs() }, "cover_cache.json")
    private val ioSemaphore = Semaphore(3)
    private val memCache = ConcurrentHashMap<String, CacheItem>()
    private val seriesSharedArt = ConcurrentHashMap<String, String>()
    private val client by lazy {
        baseHttp.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    private var loaded = false

    private data class CacheItem(val url: String?, val savedAtMs: Long)

    fun cachedCoverOrNull(programme: NuvioProgramme?): String? {
        if (programme == null) return null
        if (!programme.imageUrl.isNullOrBlank()) return programme.imageUrl
        val key = NuvioTitleNormalizer.baseSeriesTitle(programme.title).lowercase()
        seriesSharedArt[key]?.let { return it }
        ensureLoaded()
        val item = memCache[key] ?: return null
        return if (System.currentTimeMillis() - item.savedAtMs <= CACHE_TTL_MS) item.url else null
    }

    suspend fun resolveCover(
        channel: NuvioChannel,
        programme: NuvioProgramme?,
    ): String? {
        if (programme == null) return null
        val normTitle = NuvioTitleNormalizer.baseSeriesTitle(programme.title)
        val key = normTitle.lowercase()
        if (key.length < 2) return null

        // Krok 1: Obraz z EPG + wspoldzielenie miedzy emisjami serii.
        programme.imageUrl?.takeIf { it.isNotBlank() }?.let { url ->
            seriesSharedArt[key] = url
            return url
        }
        seriesSharedArt[key]?.let { return it }

        ensureLoaded()
        val now = System.currentTimeMillis()
        memCache[key]?.let { existing ->
            if (now - existing.savedAtMs <= CACHE_TTL_MS) {
                return existing.url
            }
        }

        // Krok 2-4: Zewnetrzne metadane pod kontrola semafora IO (max 3 naraz).
        val resolved = ioSemaphore.withPermit {
            memCache[key]?.takeIf { now - it.savedAtMs <= CACHE_TTL_MS }?.let { return@withPermit it.url }
            fetchCascade(normTitle)
        }
        memCache[key] = CacheItem(resolved, now)
        if (resolved != null) seriesSharedArt[key] = resolved
        persistCacheThrottled()
        return resolved
    }

    fun channelLogoFallback(channel: NuvioChannel): String? {
        val raw = channel.logoUrl?.takeIf { it.isNotBlank() }
        if (raw != null) return raw
        val clean = channel.displayName
            .replace(Regex("""\b(HD|FHD|UHD|4K|SD|PL)\b""", RegexOption.IGNORE_CASE), "")
            .trim()
        if (clean.isBlank()) return null
        val encoded = URLEncoder.encode(clean, "UTF-8")
        return "https://epg.ovh/logo/$encoded.png"
    }

    private suspend fun fetchCascade(normTitle: String): String? = withContext(Dispatchers.IO) {
        // Krok 2-3: TMDB v3 (pl-PL) z opcjonalnym fallbackiem Fanart.tv po ID TMDB.
        fetchTmdbAndFanart(normTitle)?.let { return@withContext it }
        // Krok 4: AIOMetadata ElfHosted (lub publiczna Cinemeta jesli adres nieustawiony).
        fetchAioMetadata(normTitle)?.let { return@withContext it }
        null
    }

    private fun fetchAioMetadata(title: String): String? {
        val q = URLEncoder.encode(title, "UTF-8")
        val aioBase = pl.iptv.owntv.uinuvio.BuildConfig.AIOMETADATA_URL.trim().trimEnd('/')
        val catalogUrls = if (aioBase.isNotBlank()) {
            listOf(
                "$aioBase/catalog/series/search.series/search=$q.json",
                "$aioBase/catalog/movie/search.movie/search=$q.json",
            )
        } else {
            listOf("https://v3-cinemeta.strem.io/catalog/series/top/search=$q.json")
        }
        for (url in catalogUrls) {
            val hit = runCatching {
                val req = Request.Builder().url(url).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string() ?: return@use null
                    parseAioMetaImageUrl(body, title)
                }
            }.onFailure {
                // Celowo bez it.message, aby nie logowac prywatnego URL wtyczki.
                Log.w(TAG, "aio: ${it.javaClass.simpleName}")
            }.getOrNull()
            if (!hit.isNullOrBlank()) return hit
        }
        return null
    }

    private fun fetchTmdbAndFanart(title: String): String? {
        val apiKey = pl.iptv.owntv.uinuvio.BuildConfig.TMDB_API_KEY.trim()
        if (apiKey.isBlank()) return null
        val tmdbBody = runCatching {
            val k = URLEncoder.encode(apiKey, "UTF-8")
            val q = URLEncoder.encode(title, "UTF-8")
            val req = Request.Builder()
                .url("https://api.themoviedb.org/3/search/multi?api_key=$k&query=$q&language=pl-PL&include_adult=false")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.onFailure {
            // Celowo bez it.message, aby w logach nigdy nie pojawil sie URL z api_key.
            Log.w(TAG, "tmdb: ${it.javaClass.simpleName}")
        }.getOrNull() ?: return null

        parseTmdbImageUrl(tmdbBody)?.let { return it }

        val fanartKey = pl.iptv.owntv.uinuvio.BuildConfig.FANART_API_KEY.trim()
        if (fanartKey.isBlank()) return null
        val tmdbMatch = parseFirstTmdbItem(tmdbBody) ?: return null
        val kind = if (tmdbMatch.first == "movie") "movies" else "tv"
        return runCatching {
            val fk = URLEncoder.encode(fanartKey, "UTF-8")
            val req = Request.Builder()
                .url("https://webservice.fanart.tv/v3/$kind/${tmdbMatch.second}?api_key=$fk")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                parseFanartImageUrl(body)
            }
        }.onFailure {
            Log.w(TAG, "fanart: ${it.javaClass.simpleName}")
        }.getOrNull()
    }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            if (cacheFile.isFile && cacheFile.length() > 0L) {
                runCatching {
                    val obj = JSONObject(cacheFile.readText(Charsets.UTF_8))
                    val now = System.currentTimeMillis()
                    obj.keys().forEach { k ->
                        val entry = obj.optJSONObject(k) ?: return@forEach
                        val at = entry.optLong("at", 0L)
                        if (now - at <= CACHE_TTL_MS) {
                            val url = entry.optString("u").takeIf { it.isNotBlank() }
                            memCache[k] = CacheItem(url, at)
                            if (url != null) seriesSharedArt[k] = url
                        }
                    }
                }
            }
            loaded = true
        }
    }

    @Volatile
    private var lastPersistMs = 0L

    private fun persistCacheThrottled() {
        val now = System.currentTimeMillis()
        if (now - lastPersistMs < 15_000L) return
        lastPersistMs = now
        runCatching {
            val obj = JSONObject()
            memCache.entries.take(MAX_DISK_ENTRIES).forEach { (k, v) ->
                obj.put(k, JSONObject().put("u", v.url ?: "").put("at", v.savedAtMs))
            }
            val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
            tmp.writeText(obj.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(cacheFile)) {
                cacheFile.writeText(obj.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    companion object {
        private const val TAG = "ForkNuvioCovers"
        private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L
        private const val MAX_DISK_ENTRIES = 1_000

        internal fun parseTmdbImageUrl(body: String): String? {
            val results = JSONObject(body).optJSONArray("results") ?: return null
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val mediaType = item.optString("media_type")
                if (mediaType.isNotEmpty() && mediaType != "tv" && mediaType != "movie") continue
                val path = item.optString("backdrop_path").takeIf { it.startsWith("/") }
                    ?: item.optString("poster_path").takeIf { it.startsWith("/") }
                    ?: continue
                return "https://image.tmdb.org/t/p/w780$path"
            }
            return null
        }

        private fun parseFirstTmdbItem(body: String): Pair<String, Long>? {
            val results = JSONObject(body).optJSONArray("results") ?: return null
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val mediaType = item.optString("media_type")
                if (mediaType != "tv" && mediaType != "movie") continue
                val id = item.optLong("id", -1L)
                if (id > 0L) return mediaType to id
            }
            return null
        }

        internal fun parseAioMetaImageUrl(body: String, title: String): String? {
            val metas = JSONObject(body).optJSONArray("metas") ?: return null
            for (i in 0 until metas.length()) {
                val item = metas.optJSONObject(i) ?: continue
                val name = item.optString("name")
                if (name.isNotBlank() &&
                    !name.contains(title, ignoreCase = true) &&
                    !title.contains(name, ignoreCase = true)
                ) {
                    continue
                }
                val img = item.optString("background").takeIf { it.startsWith("http") }
                    ?: item.optString("poster").takeIf { it.startsWith("http") }
                if (img != null) return img
            }
            return null
        }

        internal fun parseFanartImageUrl(body: String): String? {
            val obj = JSONObject(body)
            val buckets = listOf("showbackground", "moviebackground", "tvthumb", "moviethumb", "tvposter", "movieposter")
            for (bucket in buckets) {
                val arr = obj.optJSONArray(bucket) ?: continue
                if (arr.length() > 0) {
                    val url = arr.optJSONObject(0)?.optString("url")?.takeIf { it.startsWith("http") }
                    if (url != null) return url
                }
            }
            return null
        }
    }
}
