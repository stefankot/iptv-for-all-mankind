package pl.iptv.owntv.uinuvio.catchup

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import pl.iptv.owntv.ext.automation.ExtUiBenchBus
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioChannelNames
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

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
            .connectTimeout(3200, TimeUnit.MILLISECONDS)
            .readTimeout(3200, TimeUnit.MILLISECONDS)
            .callTimeout(4000, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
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
        val win = withTimeoutOrNull(RACE_TIMEOUT_MS) {
            raceCandidates(candidates, topScore, t0)
        }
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

        val jobs = candidates.map { cand ->
            launch(Dispatchers.IO) {
                val candScore = NuvioChannelNames.qualityScore(cand.name, cand.catchup, cand.catchupDays, cand.streamUrl)
                if (candScore < topScore - 500) {
                    delay(HIGH_QUALITY_HEAD_START_MS)
                }
                val ct0 = SystemClock.elapsedRealtime()
                val ok = runCatching { probeLiveStreamAsync(cand.streamUrl) }.getOrDefault(false)
                val cDt = SystemClock.elapsedRealtime() - ct0
                Log.i(TAG, "cand src=${cand.sourceName ?: cand.sourceId} q=$candScore ok=$ok ms=$cDt")
                if (ok) {
                    val dt = SystemClock.elapsedRealtime() - t0
                    winner.complete(Win(cand, candScore, dt, candidates.size))
                } else if (remaining.decrementAndGet() == 0) {
                    winner.complete(null)
                }
            }
        }

        val result = winner.await()
        jobs.forEach { it.cancel() }
        result
    }

    private suspend fun probeLiveStreamAsync(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http", ignoreCase = true)) return false
        val req = Request.Builder().url(trimmed).build()
        val call = probeClient.newCall(req)
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resume(false)
                }

                override fun onResponse(call: Call, response: Response) {
                    val ok = response.use { resp ->
                        if (!resp.isSuccessful) {
                            Log.d(TAG, "probe reject status=${resp.code}")
                            return@use false
                        }
                        val ct = resp.header("Content-Type").orEmpty().lowercase()
                        if ("text/html" in ct) return@use false
                        if ("mpegurl" in ct || "video/" in ct || "mp2t" in ct) {
                            return@use true
                        }
                        val src = resp.body?.source() ?: return@use false
                        val buf = ByteArray(256)
                        val read = runCatching { src.read(buf, 0, buf.size) }.getOrDefault(-1)
                        if (read <= 0) return@use false
                        val head = String(buf, 0, read, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r')
                        head.startsWith("#EXTM3U") || read >= 64
                    }
                    runCatching { call.cancel() }
                    if (cont.isActive) cont.resume(ok)
                }
            })
        }
    }

    companion object {
        private const val TAG = "ForkNuvioLiveRace"
        private const val MAX_CANDIDATES = 6
        private const val HIGH_QUALITY_HEAD_START_MS = 150L
        private const val RACE_TIMEOUT_MS = 3800L
        private const val WINNER_TTL_MS = 5L * 60_000L
    }
}
