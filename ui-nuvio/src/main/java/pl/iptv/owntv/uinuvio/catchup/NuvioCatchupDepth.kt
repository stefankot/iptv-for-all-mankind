package pl.iptv.owntv.uinuvio.catchup

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import pl.iptv.owntv.ext.player.FailoverAndArchiveRouter
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import java.util.concurrent.TimeUnit

/**
 * Binarna sonda rzeczywistej glebokosci archiwum (1..21 dni, raz na dobe na zrodlo),
 * usuwajaca sztywny limit 7 dni z przewodnika, DayPicker i etykiet wygasania.
 */
class NuvioCatchupDepth(
    private val stateStore: NuvioStateStore,
    private val router: FailoverAndArchiveRouter,
    private val baseHttp: OkHttpClient,
) {
    private val mutex = Mutex()
    private val probeClient by lazy {
        baseHttp.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    fun realDaysFor(channel: NuvioChannel): Int {
        stateStore.ensureLoaded()
        return stateStore.getCatchupDepthDays(channel.sourceId)
            ?: channel.catchupDays.coerceAtLeast(if (channel.catchup) DEFAULT_FALLBACK_DAYS else 0)
    }

    fun maxDaysAcross(channels: List<NuvioChannel>): Int {
        val max = channels.maxOfOrNull { ch ->
            if (!ch.catchup) 0 else realDaysFor(ch)
        } ?: DEFAULT_FALLBACK_DAYS
        return max.coerceIn(DEFAULT_FALLBACK_DAYS, MAX_DAYS)
    }

    data class ArchiveAvailability(
        val expiresAtMs: Long,
        val remainingMs: Long,
    )

    fun availabilityFor(
        channel: NuvioChannel,
        programme: NuvioProgramme,
        nowMs: Long,
        allowInProgress: Boolean = false,
    ): ArchiveAvailability? {
        if (!channel.catchup || (!allowInProgress && programme.stopMs > nowMs)) return null
        val days = realDaysFor(channel)
        if (days <= 0) return null
        val expiresAtMs = programme.startMs + days * DAY_MS
        val remainingMs = expiresAtMs - nowMs
        if (remainingMs < 0L) return null
        return ArchiveAvailability(expiresAtMs = expiresAtMs, remainingMs = remainingMs)
    }

    fun hoursLeft(channel: NuvioChannel, programme: NuvioProgramme, nowMs: Long): Int? {
        val avail = availabilityFor(channel, programme, nowMs) ?: return null
        val left = (avail.remainingMs / HOUR_MS).toInt()
        return left.takeIf { it in 0 until EXPIRY_SHOW_HOURS }
    }

    suspend fun probeStaleSources(repo: NuvioEngineRepository, sourceIds: List<Long>) {
        if (sourceIds.isEmpty() || !mutex.tryLock()) return
        try {
            val now = System.currentTimeMillis()
            for (sid in sourceIds) {
                if (!stateStore.needsCatchupDepthProbe(sid, now)) continue
                val sample = repo.loadChannelsWindow(listOf(sid), limit = 30, respectDisabledCategories = false)
                    .firstOrNull { it.catchup }
                if (sample == null) {
                    stateStore.saveCatchupDepth(sid, null, now)
                    continue
                }
                val probed = try {
                    probeChannel(sample, now)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "probe sid=$sid: ${e.javaClass.simpleName}: ${e.message}")
                    null
                }
                stateStore.saveCatchupDepth(sid, probed, now)
                Log.i(TAG, "CatchupDepth sid=$sid channel=${sample.displayName} declared=${sample.catchupDays} real=${probed ?: "none"}")
            }
        } finally {
            mutex.unlock()
        }
    }

    private suspend fun probeChannel(channel: NuvioChannel, nowMs: Long): Int? {
        suspend fun ok(daysBack: Int): Boolean {
            val start = nowMs - daysBack * DAY_MS + HOUR_MS
            val probeProg = NuvioProgramme(
                id = -1L,
                sourceId = channel.sourceId,
                epgChannelId = channel.epgChannelId ?: "",
                startMs = start,
                stopMs = start + 30 * 60_000L,
                title = "probe",
            )
            val url = NuvioCatchupUrls.resolveUrl(router, channel, probeProg, nowMs) ?: return false
            return probeStreamHead(url)
        }
        if (!ok(1)) return null
        var lo = 1
        var hi = MAX_DAYS + 1
        val d0 = channel.catchupDays.coerceIn(1, MAX_DAYS)
        if (d0 > 1) {
            if (ok(d0)) lo = d0 else hi = d0
        }
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (ok(mid)) lo = mid else hi = mid
        }
        return lo
    }

    internal suspend fun probeStreamHead(url: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(url).build()
            probeClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching false
                val bytes = resp.peekBody(8_192).bytes()
                bytes.isNotEmpty()
            }
        }.getOrDefault(false)
    }

    companion object {
        private const val TAG = "ForkNuvioDepth"
        const val MAX_DAYS = 21
        const val DEFAULT_FALLBACK_DAYS = 7
        const val EXPIRY_SHOW_HOURS = 25
        private const val DAY_MS = 24L * 60L * 60L * 1000L
        private const val HOUR_MS = 60L * 60L * 1000L
    }
}
