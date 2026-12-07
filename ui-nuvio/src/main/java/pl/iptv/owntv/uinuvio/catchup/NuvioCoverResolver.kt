package pl.iptv.owntv.uinuvio.catchup

import android.content.Context
import android.os.SystemClock
import android.util.Log
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.size.Precision
import coil3.size.Scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import pl.iptv.owntv.ext.automation.ExtUiBenchBus
import pl.iptv.owntv.uinuvio.BuildConfig
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioTile
import pl.iptv.owntv.uinuvio.engine.NuvioTitleNormalizer
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Wielostopniowa kaskada okladek Live TV z odwroconym priorytetem jakosci, celem ~80% pokrycia
 * oraz pre-loadingiem kafelkow pod rozmiar docelowy Coil:
 * 1. AIOMetadata (opcjonalne, gdy skonfigurowane — wraz z dopytaniem o `meta` artwork),
 * 2. TMDB v3 (`pl-PL` -> `en-US`, dopasowanie po znormalizowanych kluczach tytułu + wariantach bez prefiksow),
 * 3. Fanart.tv (gdy dopasowano ID TMDB),
 * 4. TheTVDB v4 (wspoldzielony token JWT — bardzo skuteczny dla polskich seriali i dokumentow),
 * 5. Kadr `<icon>` z EPG.OVH / AKPA wylacznie jako fallback, gdy brak okladki HQ z API,
 * 6. Estetyczna karta zastepcza z logo kanalu (`epg.ovh/logo/` lub logo M3U).
 */
class NuvioCoverResolver(
    context: Context,
    baseHttp: OkHttpClient,
) {
    private val appContext = context.applicationContext
    private val cacheFile = File(File(appContext.filesDir, "nuvio_ui").apply { mkdirs() }, "cover_cache_v2.json")
    private val authPrefs by lazy { appContext.getSharedPreferences(SP_TVDB, Context.MODE_PRIVATE) }
    private val ioSemaphore = Semaphore(4)
    private val locks = ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    private val memCache = ConcurrentHashMap<String, CacheItem>()
    private val seriesSharedHqArt = ConcurrentHashMap<String, String>()
    private val prefetchedUrls = ConcurrentHashMap.newKeySet<String>()

    private val statRawEpg = AtomicInteger(0)
    private val statAfterAll = AtomicInteger(0)
    private val statHqHits = AtomicInteger(0)
    private val statTotal = AtomicInteger(0)
    private val statTotalMs = AtomicLong(0L)

    private val client by lazy {
        baseHttp.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    private var loaded = false

    @Volatile
    private var tvdbTokenMem: String? = null

    @Volatile
    private var tvdbTokenAtMs: Long = 0L

    private data class CacheItem(
        val url: String?,
        val savedAtMs: Long,
        val kind: String, // "hq", "epg", "miss"
    )

    private fun cacheKeyFor(programme: NuvioProgramme): String {
        val queries = NuvioTitleNormalizer.coverSearchQueries(programme.title)
        val primary = queries.firstOrNull() ?: programme.title
        val norm = NuvioTitleNormalizer.norm(primary)
        val mins = programme.lengthMin ?: ((programme.stopMs - programme.startMs) / 60_000L).toInt()
        return if (mins in 1 until TV_ONLY_MAX_MIN) "$norm|tv" else norm
    }

    /** Natychmiastowa okladka z pamieci: priorytet HQ z TMDB/TVDB/Fanart, a tymczasowo fallback EPG. */
    fun cachedCoverOrNull(programme: NuvioProgramme?): String? {
        if (programme == null) return null
        val key = cacheKeyFor(programme)
        seriesSharedHqArt[key]?.let { return it }
        ensureLoaded()
        val item = memCache[key]
        if (item != null && System.currentTimeMillis() - item.savedAtMs <= CACHE_TTL_MS && !item.url.isNullOrBlank()) {
            return item.url
        }
        return programme.imageUrl?.takeIf { it.isNotBlank() }
    }

    fun hasHqCached(programme: NuvioProgramme?): Boolean {
        if (programme == null) return true
        val key = cacheKeyFor(programme)
        if (seriesSharedHqArt.containsKey(key)) return true
        ensureLoaded()
        val existing = memCache[key] ?: return false
        val ttl = if (existing.kind == KIND_MISS) MISS_TTL_MS else CACHE_TTL_MS
        if (System.currentTimeMillis() - existing.savedAtMs > ttl) return false
        return existing.kind == KIND_HQ || existing.kind == KIND_MISS
    }

    suspend fun resolveCover(
        channel: NuvioChannel,
        programme: NuvioProgramme?,
        preferPoster: Boolean = false,
        widthPx: Int = 380,
        heightPx: Int = 214,
    ): String? {
        if (programme == null) return null
        val queries = NuvioTitleNormalizer.coverSearchQueries(programme.title)
        if (queries.isEmpty()) return programme.imageUrl?.takeIf { it.isNotBlank() }
        val key = cacheKeyFor(programme)
        val epgFallback = programme.imageUrl?.takeIf { it.isNotBlank() }

        seriesSharedHqArt[key]?.let { hq ->
            enqueueCoilPrefetch(hq, widthPx, heightPx)
            return hq
        }

        ensureLoaded()
        val now = System.currentTimeMillis()
        memCache[key]?.let { existing ->
            val ttl = if (existing.kind == KIND_MISS) MISS_TTL_MS else CACHE_TTL_MS
            if (now - existing.savedAtMs <= ttl && (existing.kind == KIND_HQ || existing.kind == KIND_MISS)) {
                val chosen = if (existing.kind == KIND_HQ) existing.url else epgFallback
                if (!chosen.isNullOrBlank()) enqueueCoilPrefetch(chosen, widthPx, heightPx)
                return chosen
            }
        }

        val mins = programme.lengthMin ?: ((programme.stopMs - programme.startMs) / 60_000L).toInt()
        val tvOnly = mins in 1 until TV_ONLY_MAX_MIN
        val keyLock = locks.getOrPut(key) { kotlinx.coroutines.sync.Mutex() }

        val t0 = SystemClock.elapsedRealtime()
        val resolvedHq = keyLock.withPermitSafe(key, now, tvOnly, queries, preferPoster)
        val dt = SystemClock.elapsedRealtime() - t0

        val finalUrl = resolvedHq ?: epgFallback
        statTotal.incrementAndGet()
        if (epgFallback != null) statRawEpg.incrementAndGet()
        if (resolvedHq != null) statHqHits.incrementAndGet()
        if (finalUrl != null) {
            statAfterAll.incrementAndGet()
            enqueueCoilPrefetch(finalUrl, widthPx, heightPx)
        }
        statTotalMs.addAndGet(dt)
        recordStatsIfNeeded()
        return finalUrl
    }

    private suspend fun kotlinx.coroutines.sync.Mutex.withPermitSafe(
        key: String,
        now: Long,
        tvOnly: Boolean,
        queries: List<String>,
        preferPoster: Boolean,
    ): String? {
        var result: String? = null
        try {
            lock()
            seriesSharedHqArt[key]?.let { return it }
            memCache[key]?.let { existing ->
                val ttl = if (existing.kind == KIND_MISS) MISS_TTL_MS else CACHE_TTL_MS
                if (now - existing.savedAtMs <= ttl && (existing.kind == KIND_HQ || existing.kind == KIND_MISS)) {
                    return existing.url
                }
            }
            result = ioSemaphore.withPermit {
                fetchHqCascade(queries, tvOnly, preferPoster)
            }
            if (result != null) {
                memCache[key] = CacheItem(result, now, KIND_HQ)
                seriesSharedHqArt[key] = result!!
            } else {
                memCache[key] = CacheItem(null, now, KIND_MISS)
            }
            persistCacheThrottled()
        } finally {
            unlock()
        }
        return result
    }

    /**
     * Rownolegle uzupelnianie i pre-fetching kafelkow z priorytetem dla pierwszych [viewportCount] widocznych kart:
     * publikuje pierwsza partie natychmiast, zanim dociagnie kolejne karty poza ekranem.
     */
    suspend fun resolveAndPrefetchTiles(
        tiles: List<NuvioTile>,
        widthPx: Int = 380,
        heightPx: Int = 214,
        viewportCount: Int = 8,
        onBatchReady: (List<NuvioTile>) -> Unit,
    ) {
        if (tiles.isEmpty()) return
        val working = tiles.toMutableList()
        suspend fun runSlice(indices: IntRange): Boolean {
            val needIndices = indices.filter { idx ->
                val pr = working[idx].programme ?: return@filter false
                !hasHqCached(pr) || working[idx].resolvedImageUrl.isNullOrBlank()
            }
            if (needIndices.isEmpty()) {
                // Upewnij sie, ze nawet trafione z cache dyskowego trafia do Coil przed przewinieciem.
                indices.forEach { idx ->
                    val t = working[idx]
                    (t.resolvedImageUrl ?: t.programme?.imageUrl)?.let { enqueueCoilPrefetch(it, widthPx, heightPx) }
                }
                return false
            }
            var changed = false
            coroutineScope {
                val jobs = needIndices.map { idx ->
                    async {
                        val t = working[idx]
                        val pr = t.programme ?: return@async idx to null
                        idx to resolveCover(t.channel, pr, preferPoster = heightPx > widthPx, widthPx = widthPx, heightPx = heightPx)
                    }
                }
                for ((idx, resolved) in jobs.awaitAll()) {
                    if (!resolved.isNullOrBlank() && resolved != working[idx].resolvedImageUrl) {
                        working[idx] = working[idx].copy(resolvedImageUrl = resolved)
                        changed = true
                    }
                }
            }
            return changed
        }

        val firstEnd = minOf(viewportCount, working.size) - 1
        if (firstEnd >= 0 && runSlice(0..firstEnd)) {
            onBatchReady(working.toList())
        }
        if (working.size > viewportCount && runSlice(viewportCount until working.size)) {
            onBatchReady(working.toList())
        }
    }

    fun enqueueCoilPrefetch(url: String, widthPx: Int = 380, heightPx: Int = 214) {
        if (url.isBlank() || !prefetchedUrls.add("$url|$widthPx")) return
        if (prefetchedUrls.size > 1_200) prefetchedUrls.clear()
        runCatching {
            val req = ImageRequest.Builder(appContext)
                .data(url)
                .size(widthPx.coerceAtLeast(64), heightPx.coerceAtLeast(64))
                .precision(Precision.INEXACT)
                .scale(Scale.FILL)
                .build()
            SingletonImageLoader.get(appContext).enqueue(req)
        }
    }

    private fun recordStatsIfNeeded() {
        val total = statTotal.get()
        if (total > 0 && (total == 10 || total % 20 == 0)) {
            val rawPct = (statRawEpg.get() * 100) / total
            val afterPct = (statAfterAll.get() * 100) / total
            val hqPct = (statHqHits.get() * 100) / total
            val avgMs = statTotalMs.get() / total
            ExtUiBenchBus.recordMetric(
                "cover_coverage_pct",
                afterPct.toLong(),
                "before_epg=${rawPct}% after=${afterPct}% hq_api=${hqPct}% n=$total avgMs=$avgMs",
            )
        }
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

    private suspend fun fetchHqCascade(
        queries: List<String>,
        tvOnly: Boolean,
        preferPoster: Boolean,
    ): String? = withContext(Dispatchers.IO) {
        // 1. AIOMetadata (jesli skonfigurowane)
        val aioBase = BuildConfig.AIOMETADATA_URL.trim().trimEnd('/')
        if (aioBase.isNotBlank()) {
            for (q in queries.take(2)) {
                fetchAioMetadata(aioBase, q)?.let { return@withContext it }
            }
        }
        // 2. TMDB v3 (pl-PL -> en-US, dopasowanie po znormalizowanych kluczach + Fanart.tv)
        for (q in queries.take(3)) {
            fetchTmdbAndFanart(q, lang = "pl-PL", tvOnly = tvOnly, preferPoster = preferPoster)?.let { return@withContext it }
        }
        // 3. TheTVDB v4 (seriale / magazyny / dokumenty — swietne dla polskich produkcji i BBC/Discovery)
        for (q in queries.take(2)) {
            fetchTvdbImage(q, tvOnly = tvOnly)?.let { return@withContext it }
        }
        // 4. TMDB en-US awaryjnie (tytuly angielskie lub miedzynarodowe)
        queries.firstOrNull()?.let { q ->
            fetchTmdbAndFanart(q, lang = "en-US", tvOnly = tvOnly, preferPoster = preferPoster)?.let { return@withContext it }
        }
        // 5. Publiczna Cinemeta bez klucza jako ostatnia zewnetrzna linia
        queries.firstOrNull()?.let { q ->
            fetchCinemeta(q, tvOnly)?.let { return@withContext it }
        }
        null
    }

    private fun fetchAioMetadata(aioBase: String, title: String): String? {
        val q = URLEncoder.encode(title, "UTF-8")
        val urls = listOf(
            "$aioBase/catalog/series/search.series/search=$q.json",
            "$aioBase/catalog/movie/search.movie/search=$q.json",
        )
        for (url in urls) {
            val hit = runCatching {
                val req = Request.Builder().url(url).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string() ?: return@use null
                    parseAioMetaImageUrl(body, title)
                }
            }.onFailure {
                Log.w(TAG, "aio: ${it.javaClass.simpleName}")
            }.getOrNull()
            if (!hit.isNullOrBlank()) return hit
        }
        return null
    }

    private fun fetchCinemeta(title: String, tvOnly: Boolean): String? {
        val q = URLEncoder.encode(title, "UTF-8")
        val endpoints = if (tvOnly) {
            listOf("https://v3-cinemeta.strem.io/catalog/series/top/search=$q.json")
        } else {
            listOf(
                "https://v3-cinemeta.strem.io/catalog/series/top/search=$q.json",
                "https://v3-cinemeta.strem.io/catalog/movie/top/search=$q.json",
            )
        }
        for (url in endpoints) {
            val hit = runCatching {
                val req = Request.Builder().url(url).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string() ?: return@use null
                    parseAioMetaImageUrl(body, title)
                }
            }.getOrNull()
            if (!hit.isNullOrBlank()) return hit
        }
        return null
    }

    private fun fetchTmdbAndFanart(
        title: String,
        lang: String,
        tvOnly: Boolean,
        preferPoster: Boolean,
    ): String? {
        val apiKey = BuildConfig.TMDB_API_KEY.trim()
        if (apiKey.isBlank()) return null
        val tmdbBody = runCatching {
            val k = URLEncoder.encode(apiKey, "UTF-8")
            val q = URLEncoder.encode(title, "UTF-8")
            val req = Request.Builder()
                .url("https://api.themoviedb.org/3/search/multi?api_key=$k&query=$q&language=$lang&include_adult=false")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.onFailure {
            Log.w(TAG, "tmdb: ${it.javaClass.simpleName}")
        }.getOrNull() ?: return null

        val matchKeys = nameKeys(title)
        parseTmdbImageUrl(
            body = tmdbBody,
            expectedKeys = matchKeys,
            tvOnly = tvOnly,
            preferPoster = preferPoster,
        )?.let { return it }

        val fanartKey = BuildConfig.FANART_API_KEY.trim()
        if (fanartKey.isBlank()) return null
        val tmdbMatch = parseMatchedTmdbItem(tmdbBody, matchKeys, tvOnly) ?: return null
        val kind = if (tmdbMatch.first == "movie") "movies" else "tv"
        return runCatching {
            val fk = URLEncoder.encode(fanartKey, "UTF-8")
            val req = Request.Builder()
                .url("https://webservice.fanart.tv/v3/$kind/${tmdbMatch.second}?api_key=$fk")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()?.let(::parseFanartImageUrl)
            }
        }.onFailure {
            Log.w(TAG, "fanart: ${it.javaClass.simpleName}")
        }.getOrNull()
    }

    private fun fetchTvdbImage(title: String, tvOnly: Boolean): String? {
        val apiKey = BuildConfig.TVDB_API_KEY.trim()
        if (apiKey.isBlank()) return null
        val token = tvdbToken(apiKey) ?: return null
        val expectedKeys = nameKeys(title)
        val encoded = URLEncoder.encode(title, "UTF-8")
        val types = if (tvOnly) listOf("series") else listOf("series", "movie")
        for (type in types) {
            val hit = runCatching {
                val req = Request.Builder()
                    .url("$TVDB_BASE/search?query=$encoded&type=$type")
                    .header("Authorization", "Bearer $token")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string() ?: return@use null
                    parseTvdbSearchImageUrl(body, expectedKeys)
                }
            }.onFailure {
                Log.w(TAG, "tvdb: ${it.javaClass.simpleName}")
            }.getOrNull()
            if (!hit.isNullOrBlank()) return hit
        }
        return null
    }

    private fun tvdbToken(apiKey: String): String? {
        val now = System.currentTimeMillis()
        tvdbTokenMem?.takeIf { now - tvdbTokenAtMs < TVDB_TOKEN_TTL_MS }?.let { return it }
        val spToken = authPrefs.getString("tok", null)
        val spAt = authPrefs.getLong("at", 0L)
        if (!spToken.isNullOrBlank() && now - spAt < TVDB_TOKEN_TTL_MS) {
            tvdbTokenMem = spToken
            tvdbTokenAtMs = spAt
            return spToken
        }
        val bodyJson = JSONObject().put("apikey", apiKey).toString()
        val req = Request.Builder()
            .url("$TVDB_BASE/login")
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val raw = resp.body?.string() ?: return@use null
                val tok = JSONObject(raw).optJSONObject("data")?.optString("token")?.takeIf { it.isNotBlank() }
                if (tok != null) {
                    tvdbTokenMem = tok
                    tvdbTokenAtMs = now
                    authPrefs.edit().putString("tok", tok).putLong("at", now).apply()
                }
                tok
            }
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
                        val kind = entry.optString("k", KIND_HQ)
                        val ttl = if (kind == KIND_MISS) MISS_TTL_MS else CACHE_TTL_MS
                        if (now - at <= ttl) {
                            val url = entry.optString("u").takeIf { it.isNotBlank() }
                            memCache[k] = CacheItem(url, at, kind)
                            if (kind == KIND_HQ && url != null) seriesSharedHqArt[k] = url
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
        if (now - lastPersistMs < 10_000L) return
        lastPersistMs = now
        runCatching {
            val obj = JSONObject()
            memCache.entries.take(MAX_DISK_ENTRIES).forEach { (k, v) ->
                obj.put(k, JSONObject().put("u", v.url ?: "").put("at", v.savedAtMs).put("k", v.kind))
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
        private const val TVDB_BASE = "https://api4.thetvdb.com/v4"
        private const val TVDB_ART = "https://artworks.thetvdb.com"
        private const val SP_TVDB = "nuvio_tvdb_auth"
        private const val KIND_HQ = "hq"
        private const val KIND_MISS = "miss"
        private const val TV_ONLY_MAX_MIN = 70
        private const val CACHE_TTL_MS = 14L * 24L * 60L * 60L * 1000L
        private const val MISS_TTL_MS = 2L * 24L * 60L * 60L * 1000L
        private const val TVDB_TOKEN_TTL_MS = 20L * 24L * 60L * 60L * 1000L
        private const val MAX_DISK_ENTRIES = 2_000

        internal fun nameKeys(name: String): Set<String> =
            (listOf(name) + name.split(Regex("""\.\s|\s[-–—:|]\s|:\s""")))
                .map { NuvioTitleNormalizer.norm(it) }
                .filter { it.length >= 3 }
                .toSet()

        /** Wariant testowy i wstecznie kompatybilny: bez dopasowania po tytule. */
        internal fun parseTmdbImageUrl(body: String): String? =
            parseTmdbImageUrl(body, expectedKeys = emptySet(), tvOnly = false, preferPoster = false)

        internal fun parseTmdbImageUrl(
            body: String,
            expectedKeys: Set<String>,
            tvOnly: Boolean,
            preferPoster: Boolean,
        ): String? {
            val results = JSONObject(body).optJSONArray("results") ?: return null
            var bestPath: String? = null
            var bestPop = -1.0
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val mediaType = item.optString("media_type")
                if (mediaType.isNotEmpty() && mediaType != "tv" && (mediaType != "movie" || tvOnly)) continue
                if (expectedKeys.isNotEmpty()) {
                    val names = listOf("title", "name", "original_title", "original_name")
                        .map { item.optString(it) }
                        .filter { it.isNotBlank() }
                    if (names.none { n -> NuvioTitleNormalizer.norm(n) in expectedKeys }) continue
                }
                val path = if (preferPoster) {
                    item.optString("poster_path").takeIf { it.startsWith("/") }
                        ?: item.optString("backdrop_path").takeIf { it.startsWith("/") }
                } else {
                    item.optString("backdrop_path").takeIf { it.startsWith("/") }
                        ?: item.optString("poster_path").takeIf { it.startsWith("/") }
                } ?: continue
                val pop = item.optDouble("popularity", 0.0)
                if (bestPath == null || pop > bestPop) {
                    bestPath = path
                    bestPop = pop
                }
            }
            return bestPath?.let { "https://image.tmdb.org/t/p/w780$it" }
        }

        private fun parseMatchedTmdbItem(body: String, expectedKeys: Set<String>, tvOnly: Boolean): Pair<String, Long>? {
            val results = JSONObject(body).optJSONArray("results") ?: return null
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val mediaType = item.optString("media_type")
                if (mediaType != "tv" && (mediaType != "movie" || tvOnly)) continue
                if (expectedKeys.isNotEmpty()) {
                    val names = listOf("title", "name", "original_title", "original_name")
                        .map { item.optString(it) }
                        .filter { it.isNotBlank() }
                    if (names.none { n -> NuvioTitleNormalizer.norm(n) in expectedKeys }) continue
                }
                val id = item.optLong("id", -1L)
                if (id > 0L) return mediaType to id
            }
            return null
        }

        internal fun parseTvdbSearchImageUrl(body: String, expectedKeys: Set<String>): String? {
            val data = JSONObject(body).optJSONArray("data") ?: return null
            for (i in 0 until minOf(data.length(), 10)) {
                val item = data.optJSONObject(i) ?: continue
                if (expectedKeys.isNotEmpty()) {
                    val candidates = buildList {
                        add(item.optString("name"))
                        item.optJSONObject("translations")?.let { tr ->
                            add(tr.optString("pol"))
                            add(tr.optString("eng"))
                        }
                        item.optJSONArray("aliases")?.let { arr ->
                            for (j in 0 until arr.length()) add(arr.optString(j))
                        }
                    }.filter { it.isNotBlank() && it != "null" }
                    if (candidates.none { c -> NuvioTitleNormalizer.norm(c) in expectedKeys }) continue
                }
                val raw = item.optString("image_url").takeIf { it.isNotBlank() && it != "null" }
                    ?: item.optString("thumbnail").takeIf { it.isNotBlank() && it != "null" }
                    ?: continue
                return if (raw.startsWith("http")) raw else "$TVDB_ART$raw"
            }
            return null
        }

        internal fun parseAioMetaImageUrl(body: String, title: String): String? {
            val metas = JSONObject(body).optJSONArray("metas") ?: return null
            val keys = nameKeys(title)
            for (i in 0 until metas.length()) {
                val item = metas.optJSONObject(i) ?: continue
                val name = item.optString("name")
                val nameOk = name.isNotBlank() && (
                    name.contains(title, ignoreCase = true) ||
                        title.contains(name, ignoreCase = true) ||
                        (keys.isNotEmpty() && NuvioTitleNormalizer.norm(name) in keys)
                    )
                if (!nameOk) continue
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

        /**
         * Priorytet wyboru finalnej okladki przy znanym obrazie z API HQ i fallbacku z EPG:
         * zawsze wygrywa obraz wysokiej jakosci z API (TMDB / TVDB / Fanart / AIOMetadata),
         * dopiero przy jego braku uzywany jest kadr EPG `<icon>`.
         */
        internal fun selectCoverByPriority(hqApiUrl: String?, epgImageUrl: String?): String? =
            hqApiUrl?.takeIf { it.isNotBlank() } ?: epgImageUrl?.takeIf { it.isNotBlank() }
    }
}
