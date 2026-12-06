package pl.iptv.owntv.uinuvio.catchup

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import pl.iptv.owntv.ext.automation.ExtUiBenchBus
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioChannelNames
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Rownolegly wyscig zrodel Live TV: testuje warianty tego samego kanalu na roznych dostawcach
 * i uruchamia najszybciej odpowiadajacy strumien z preferencja najwyzszej jakosci (4K > FHD > HD).
 */
class NuvioLiveRace(
    private val repo: NuvioEngineRepository,
    private val stateStore: NuvioStateStore,
    baseHttp: OkHttpClient,
) {
    data class Win(
        val channel: NuvioChannel,
        val qualityScore: Int,
        val latencyMs: Long,
        val candidatesTested: Int,
    )

    private data class CachedWin(
        val channel: NuvioChannel,
        val qualityScore: Int,
        val storedAtMs: Long,
    )

    private val winners = ConcurrentHashMap<String, CachedWin>()

    private val probeClient by lazy {
        baseHttp.newBuilder()
            .connectTimeout(2500, TimeUnit.MILLISECONDS)
            .readTimeout(2500, TimeUnit.MILLISECONDS)
            .callTimeout(3500, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .build()
    }

    fun invalidate(channel: NuvioChannel) {
        val key = NuvioChannelNames.sameChannelKey(channel.name)
        if (key.isNotEmpty()) winners.remove(key)
    }

    suspend fun pickFastestLive(channel: NuvioChannel): Win {
        val t0 = SystemClock.elapsedRealtime()
        val key = NuvioChannelNames.sameChannelKey(channel.name)
        val now = System.currentTimeMillis()
        if (key.isNotEmpty()) {
            val cached = winners[key]
            if (cached != null && now - cached.storedAtMs < WINNER_TTL_MS && !stateStore.isUnavailable(cached.channel.id)) {
                return Win(cached.channel, cached.qualityScore, 0L, 1)
            }
        }

        val allVariants = repo.loadLiveVariants(channel, maxVariants = MAX_CANDIDATES)
        val candidates = allVariants.filterNot { stateStore.isUnavailable(it.id) }.ifEmpty { allVariants }
        if (candidates.size <= 1) {
            val only = candidates.firstOrNull() ?: channel
            val q = NuvioChannelNames.qualityScore(only.name, only.catchup, only.catchupDays, only.streamUrl)
            return Win(only, q, 0L, 1)
        }

        val topScore = NuvioChannelNames.qualityScore(
            candidates.first().name,
            candidates.first().catchup,
            candidates.first().catchupDays,
            candidates.first().streamUrl,
        )
        val win = raceCandidates(candidates, topScore, t0)
        if (win != null) {
            if (key.isNotEmpty()) {
                winners[key] = CachedWin(win.channel, win.qualityScore, System.currentTimeMillis())
            }
            Log.i(
                TAG,
                "LIVE_RACE winner='${win.channel.displayName}' src=${win.channel.sourceName ?: win.channel.sourceId} q=${win.qualityScore} ms=${win.latencyMs} cands=${win.candidatesTested}",
            )
            ExtUiBenchBus.recordMetric(
                "live_race_ms",
                win.latencyMs,
                "winner=${win.channel.displayName} q=${win.qualityScore} cands=${win.candidatesTested}",
            )
            return win
        }

        val fallback = candidates.first()
        val fallbackQ = NuvioChannelNames.qualityScore(fallback.name, fallback.catchup, fallback.catchupDays, fallback.streamUrl)
        val dt = SystemClock.elapsedRealtime() - t0
        Log.w(TAG, "LIVE_RACE timeout fallback='${fallback.displayName}' ms=$dt cands=${candidates.size}")
        return Win(fallback, fallbackQ, dt, candidates.size)
    }

    private suspend fun raceCandidates(
        candidates: List<NuvioChannel>,
        topScore: Int,
        t0: Long,
    ): Win? = coroutineScope {
        val winner = CompletableDeferred<Win?>()
        val remaining = AtomicInteger(candidates.size)
        val activeCalls = Collections.synchronizedList(ArrayList<Call>(candidates.size))

        val jobs = candidates.map { cand ->
            launch(Dispatchers.IO) {
                val candScore = NuvioChannelNames.qualityScore(cand.name, cand.catchup, cand.catchupDays, cand.streamUrl)
                if (candScore < topScore - 500) {
                    delay(HIGH_QUALITY_HEAD_START_MS)
                }
                val ok = runCatching {
                    probeLiveStream(cand.streamUrl, activeCalls)
                }.getOrDefault(false)
                if (ok) {
                    val dt = SystemClock.elapsedRealtime() - t0
                    winner.complete(Win(cand, candScore, dt, candidates.size))
                } else if (remaining.decrementAndGet() == 0) {
                    winner.complete(null)
                }
            }
        }

        val result = withTimeoutOrNull(RACE_TIMEOUT_MS) { winner.await() }
        jobs.forEach { it.cancel() }
        synchronized(activeCalls) {
            activeCalls.forEach { runCatching { it.cancel() } }
            activeCalls.clear()
        }
        result
    }

    private fun probeLiveStream(url: String, activeCalls: MutableList<Call>): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http", ignoreCase = true)) return false
        val req = Request.Builder().url(trimmed).build()
        val call = probeClient.newCall(req)
        activeCalls.add(call)
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) return false
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if ("text/html" in ct) return false
                val src = resp.body?.source() ?: return false
                src.request(1024L)
                val buf = src.buffer.clone()
                val size = buf.size
                if (size <= 0L) return false
                val head = buf.readUtf8(minOf(size, 512L)).trimStart('\uFEFF', ' ', '\n', '\r')
                if (head.startsWith("#EXTM3U")) return true
                size >= 188L
            }
        } finally {
            runCatching { call.cancel() }
        }
    }

    companion object {
        private const val TAG = "ForkNuvioLiveRace"
        private const val MAX_CANDIDATES = 6
        private const val HIGH_QUALITY_HEAD_START_MS = 180L
        private const val RACE_TIMEOUT_MS = 3200L
        private const val WINNER_TTL_MS = 5L * 60_000L
    }
}
