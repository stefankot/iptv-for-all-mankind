package pl.iptv.owntv.uinuvio.catchup

import android.util.Log
import androidx.room.useReaderConnection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import pl.iptv.owntv.ext.player.FailoverAndArchiveRouter
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioTitleNormalizer
import tv.own.owntv.core.database.OwnTVDatabase
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Wyscig dzialajacych emisji (`ForgeAiringRace`):
 * 1. [pickBestAiring]: dla programu z archiwum szuka rownolegle do 6 kopii tego samego odcinka
 *    na kanalach z catch-up i uruchamia pierwsza, ktorej strumien odpowiada (HLS do 1. segmentu lub TS >= 188 B).
 * 2. [findEarlierCompleted]: dla programu lecacego na zywo szuka w tle zakonczonej wczesniejszej
 *    emisji tego samego odcinka (dla oferty pomijania reklam).
 */
class NuvioAiringRace(
    private val db: OwnTVDatabase,
    private val repo: NuvioEngineRepository,
    private val router: FailoverAndArchiveRouter,
    private val baseHttp: OkHttpClient,
) {
    data class Win(
        val channel: NuvioChannel,
        val programme: NuvioProgramme,
        val url: String,
    )

    private val probeClient by lazy {
        baseHttp.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    suspend fun pickBestAiring(
        channel: NuvioChannel,
        programme: NuvioProgramme,
    ): Win? {
        val now = System.currentTimeMillis()
        val others = withContext(Dispatchers.IO) {
            findMatchingAirings(programme, now, beforeMs = Long.MAX_VALUE)
        }.filterNot { it.first.id == channel.id && it.second.startMs == programme.startMs }
        if (others.isEmpty()) return null
        val candidates = listOf(channel to programme) + others.take(MAX_CANDIDATES - 1)
        Log.i(TAG, "pickBestAiring '${programme.title}' candidates=${candidates.size}")
        return race(candidates, now)
    }

    suspend fun findEarlierCompleted(
        channel: NuvioChannel,
        programme: NuvioProgramme,
    ): Win? {
        val now = System.currentTimeMillis()
        val earlier = withContext(Dispatchers.IO) {
            findMatchingAirings(programme, now, beforeMs = programme.startMs)
        }.filter { it.second.stopMs <= now }
        if (earlier.isEmpty()) return null
        Log.i(TAG, "findEarlier '${programme.title}' candidates=${earlier.size}")
        return race(earlier.take(MAX_CANDIDATES), now)
    }

    private suspend fun findMatchingAirings(
        target: NuvioProgramme,
        nowMs: Long,
        beforeMs: Long,
    ): List<Pair<NuvioChannel, NuvioProgramme>> {
        val base = NuvioTitleNormalizer.baseSeriesTitle(target.title)
        if (base.length < 3) return emptyList()
        val hits = repo.searchProgrammesFts(base, nowMs - 14L * 86_400_000L, minOf(nowMs, beforeMs), 40)
        // Ochrona przed powtarzalnym opisem serialu (bez numeru odcinka).
        val descCounts = HashMap<String, Int>()
        hits.forEach { (_, p) ->
            val d = p.description?.trim()?.take(100) ?: return@forEach
            descCounts[d] = (descCounts[d] ?: 0) + 1
        }
        val out = ArrayList<Pair<NuvioChannel, NuvioProgramme>>()
        for ((ch, p) in hits) {
            if (!ch.catchup || p.startMs >= beforeMs || p.startMs >= nowMs) continue
            if (!sameEpisode(target, p, descCounts)) continue
            out.add(ch to p)
        }
        return out.sortedWith(
            compareBy<Pair<NuvioChannel, NuvioProgramme>> { it.second.stopMs > nowMs }
                .thenByDescending { it.second.startMs },
        )
    }

    internal fun sameEpisode(
        a: NuvioProgramme,
        b: NuvioProgramme,
        descCounts: Map<String, Int>,
    ): Boolean {
        val titleA = NuvioTitleNormalizer.baseSeriesTitle(a.title)
        val titleB = NuvioTitleNormalizer.baseSeriesTitle(b.title)
        if (!titleA.equals(titleB, ignoreCase = true)) return false
        val epA = a.episodeLabel?.trim()?.lowercase()
        val epB = b.episodeLabel?.trim()?.lowercase()
        if (!epA.isNullOrBlank() && !epB.isNullOrBlank()) return epA == epB
        val dA = a.description?.trim()?.take(100)
        val dB = b.description?.trim()?.take(100)
        if (!dA.isNullOrBlank() && !dB.isNullOrBlank() && dA.equals(dB, ignoreCase = true)) {
            val isGeneric = (descCounts[dA] ?: 0) >= 3
            return !isGeneric
        }
        return false
    }

    private suspend fun race(
        candidates: List<Pair<NuvioChannel, NuvioProgramme>>,
        nowMs: Long,
    ): Win? = coroutineScope {
        val winner = CompletableDeferred<Win?>()
        val remaining = AtomicInteger(candidates.size)
        val jobs = candidates.map { (ch, p) ->
            launch(Dispatchers.IO) {
                val win = runCatching {
                    val url = NuvioCatchupUrls.resolveUrl(router, ch, p, nowMs) ?: return@runCatching null
                    if (answers(url)) Win(ch, p, url) else null
                }.onFailure {
                    Log.w(TAG, "race candidate ${ch.displayName}: ${it.javaClass.simpleName}: ${it.message}")
                }.getOrNull()
                if (win != null) {
                    winner.complete(win)
                } else if (remaining.decrementAndGet() == 0) {
                    winner.complete(null)
                }
            }
        }
        val out = withTimeoutOrNull(RACE_TIMEOUT_MS) { winner.await() }
        jobs.forEach { it.cancel() }
        out
    }

    suspend fun answers(url: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { probe(url, depth = 0) }.getOrDefault(false)
    }

    private fun probe(url: String, depth: Int): Boolean {
        if (depth > 3) return false
        val req = Request.Builder().url(url).build()
        probeClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return false
            val bytes = resp.peekBody(16_384).bytes()
            if (bytes.isEmpty()) return false
            val head = String(bytes, 0, minOf(bytes.size, 16_384), Charsets.UTF_8)
            val trimmed = head.trimStart('\uFEFF', ' ', '\n', '\r')
            if (!trimmed.startsWith("#EXTM3U")) {
                return depth > 0 || bytes.size >= 188
            }
            val next = trimmed.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                ?: return false
            val target = resp.request.url.resolve(next)?.toString()
                ?: next.toHttpUrlOrNull()?.toString()
                ?: return false
            return probe(target, depth + 1)
        }
    }

    companion object {
        private const val TAG = "ForkNuvioRace"
        private const val MAX_CANDIDATES = 6
        private const val RACE_TIMEOUT_MS = 10_000L
    }
}
