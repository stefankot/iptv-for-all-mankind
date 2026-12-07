package pl.iptv.owntv.uinuvio.adskip

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pl.iptv.owntv.uinuvio.catchup.NuvioCatchupUrls
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioPlayState
import pl.iptv.owntv.uinuvio.engine.NuvioPlaybackBridge
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioUiPrefsState
import kotlin.math.abs
import kotlin.math.roundToLong

sealed interface AdSkipUiState {
    data object Idle : AdSkipUiState
    data object Detecting : AdSkipUiState

    data class OfferSkip(
        val channel: NuvioChannel,
        val programme: NuvioProgramme,
        val result: AdSkipResult,
        val targetMs: Long,
        val isBeforeEpg: Boolean,
    ) : AdSkipUiState

    data class UndoBanner(
        val channel: NuvioChannel,
        val originalProgramme: NuvioProgramme,
        val result: AdSkipResult,
        val previousPosMs: Long,
        val wasBeforeEpg: Boolean,
        val autoSkipped: Boolean,
    ) : AdSkipUiState
}

/**
 * Kontroler cyklu życia detekcji AdSkip v2.1 w odtwarzaczu Archiwum.
 */
class LiveTvAdSkipController(
    private val detector: AdSkipDetector,
    private val memory: AdSkipMemory,
    private val repo: NuvioEngineRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var uiState by mutableStateOf<AdSkipUiState>(AdSkipUiState.Idle)
        private set

    var adBreaks by mutableStateOf<List<AdBreakRange>>(emptyList())
        private set

    private var detectJob: Job? = null
    private var breakScanJob: Job? = null
    private var timerJob: Job? = null
    private var activeSessionKey: String? = null

    @Volatile
    private var userScrubbed = false

    @Volatile
    private var suppressNextStart = false

    @Volatile
    private var overlayVisible = false

    fun updateOverlayVisibility(visible: Boolean) {
        overlayVisible = visible
    }

    fun suppressNext() {
        suppressNextStart = true
    }

    fun onUserScrubbed() {
        userScrubbed = true
        val cur = uiState
        if (cur is AdSkipUiState.OfferSkip) {
            memory.appendUserAction(cur.channel.displayName, cur.programme.startMs / 1000L, "IGNORED_SCRUB", cur.result)
            uiState = AdSkipUiState.Idle
        }
    }

    fun startForArchive(
        channel: NuvioChannel,
        programme: NuvioProgramme,
        resumeOffsetMs: Long,
        prefs: NuvioUiPrefsState,
        bridge: NuvioPlaybackBridge,
    ) {
        if (suppressNextStart) {
            suppressNextStart = false
            return
        }
        val sessionKey = "${channel.id}|${programme.startMs}"
        if (!prefs.adSkipEnabled) {
            cancel()
            return
        }
        val isActiveSame = activeSessionKey == sessionKey &&
            (detectJob?.isActive == true || breakScanJob?.isActive == true || uiState !is AdSkipUiState.Idle || adBreaks.isNotEmpty())
        if (isActiveSame) {
            return
        }

        cancelJobsOnly()
        activeSessionKey = sessionKey
        userScrubbed = false

        val sSec = programme.startMs / 1000L
        val chKey = memory.channelKey(channel.sourceId, channel.guideKey, channel.name)
        val cachedBreaks = memory.loadCachedBreaks(chKey, sSec)
        adBreaks = cachedBreaks ?: emptyList()

        if (resumeOffsetMs > RESUME_SKIP_CUTOFF_MS) {
            uiState = AdSkipUiState.Idle
            if (cachedBreaks == null) {
                launchBreakScan(
                    sessionKey = sessionKey,
                    channel = channel,
                    programme = programme,
                    prefs = prefs,
                    ctx = null,
                    introBreak = null,
                )
            }
            return
        }

        uiState = AdSkipUiState.Detecting

        detectJob = scope.launch {
            try {
                val ua = repo.sourceUserAgent(channel.sourceId)
                val bundle = detector.detectWithContext(
                    channel = channel,
                    programme = programme,
                    userAgent = ua,
                    par = prefs.adSkipParallel,
                    enableBlack = prefs.adSkipBlackDetect,
                )
                if (!isActive || activeSessionKey != sessionKey) return@launch
                if (bundle == null) {
                    uiState = AdSkipUiState.Idle
                    return@launch
                }
                val result = bundle.result

                val landing = result.landingSec
                val hasIntroJump = landing != null && abs(landing) >= 1.0 &&
                    (result.state == "R→P" || result.state == "P→R→P")
                val introBreak = if (hasIntroJump && landing!! > 1.0) {
                    AdBreakRange(startSec = 0.0, endSec = landing, isIntro = true)
                } else null

                if (introBreak != null && adBreaks.isEmpty()) {
                    adBreaks = listOf(introBreak)
                }

                if (cachedBreaks == null) {
                    launchBreakScan(
                        sessionKey = sessionKey,
                        channel = channel,
                        programme = programme,
                        prefs = prefs,
                        ctx = bundle.breakContext,
                        introBreak = introBreak,
                    )
                }

                if (!hasIntroJump) {
                    uiState = AdSkipUiState.Idle
                    return@launch
                }

                // Poczekaj aż odtwarzacz wystartuje w trybie Archiwum (unikamy wyścigu ze starym isPlaying Live)
                val readySnap = bridge.snapshot.first { snap ->
                    (snap.isCatchupActive && snap.isPlaying && snap.currentChannelId == channel.id) ||
                        (!snap.isCatchupActive && snap.currentChannelId != null && snap.currentChannelId != channel.id)
                }
                if (!isActive || activeSessionKey != sessionKey || !readySnap.isCatchupActive || !readySnap.isPlaying) {
                    uiState = AdSkipUiState.Idle
                    return@launch
                }

                val targetMs = (landing!! * 1000.0).roundToLong()
                val curPosMs = bridge.snapshot.value.positionMs.coerceAtLeast(0L)
                if (targetMs >= 0L && curPosMs > targetMs + PAST_TARGET_TOLERANCE_MS) {
                    uiState = AdSkipUiState.Idle
                    return@launch
                }

                if (targetMs < 0L) {
                    val shiftedStartMs = programme.startMs + targetMs
                    val playable = NuvioCatchupUrls.isPlayableFrom(
                        hasCatchup = channel.catchup,
                        declaredDays = channel.catchupDays,
                        startMs = shiftedStartMs,
                        nowMs = System.currentTimeMillis(),
                    )
                    if (!playable) {
                        uiState = AdSkipUiState.Idle
                        return@launch
                    }
                    showOfferWithTimeout(
                        AdSkipUiState.OfferSkip(
                            channel = channel,
                            programme = programme,
                            result = result,
                            targetMs = targetMs,
                            isBeforeEpg = true,
                        ),
                        bridge = bridge,
                    )
                    return@launch
                }

                if (prefs.adSkipAuto && result.confidence == AdSkipConfidence.HIGH && !userScrubbed) {
                    bridge.seekToMs(targetMs)
                    memory.appendUserAction(channel.displayName, programme.startMs / 1000L, "AUTO_SKIP", result)
                    showUndoWithTimeout(
                        AdSkipUiState.UndoBanner(
                            channel = channel,
                            originalProgramme = programme,
                            result = result,
                            previousPosMs = curPosMs,
                            wasBeforeEpg = false,
                            autoSkipped = true,
                        ),
                    )
                } else {
                    showOfferWithTimeout(
                        AdSkipUiState.OfferSkip(
                            channel = channel,
                            programme = programme,
                            result = result,
                            targetMs = targetMs,
                            isBeforeEpg = false,
                        ),
                        bridge = bridge,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "AdSkip session failed: ${t.javaClass.simpleName}")
                if (activeSessionKey == sessionKey) uiState = AdSkipUiState.Idle
            }
        }
    }

    fun acceptOffer(
        bridge: NuvioPlaybackBridge,
        onPlayArchive: (NuvioChannel, NuvioProgramme, Long) -> Unit,
    ): Boolean {
        val offer = uiState as? AdSkipUiState.OfferSkip ?: return false
        timerJob?.cancel()
        if (offer.isBeforeEpg) {
            val shiftedStartMs = offer.programme.startMs + offer.targetMs
            val shiftSec = -offer.targetMs / 1000.0
            if (shiftSec > 0.0 && adBreaks.isNotEmpty()) {
                adBreaks = adBreaks.mapNotNull { b ->
                    val s = (b.startSec + shiftSec).coerceAtLeast(0.0)
                    val e = (b.endSec + shiftSec).coerceAtLeast(s)
                    if (e > s) b.copy(startSec = s, endSec = e) else null
                }
            }
            suppressNextStart = true
            memory.appendUserAction(offer.channel.displayName, offer.programme.startMs / 1000L, "FROM_START", offer.result)
            onPlayArchive(offer.channel, offer.programme.copy(startMs = shiftedStartMs), 0L)
            showUndoWithTimeout(
                AdSkipUiState.UndoBanner(
                    channel = offer.channel,
                    originalProgramme = offer.programme,
                    result = offer.result,
                    previousPosMs = 0L,
                    wasBeforeEpg = true,
                    autoSkipped = false,
                ),
            )
        } else {
            val prevPos = bridge.snapshot.value.positionMs.coerceAtLeast(0L)
            bridge.seekToMs(offer.targetMs)
            memory.appendUserAction(offer.channel.displayName, offer.programme.startMs / 1000L, "SKIP", offer.result)
            showUndoWithTimeout(
                AdSkipUiState.UndoBanner(
                    channel = offer.channel,
                    originalProgramme = offer.programme,
                    result = offer.result,
                    previousPosMs = prevPos,
                    wasBeforeEpg = false,
                    autoSkipped = false,
                ),
            )
        }
        return true
    }

    fun undo(
        bridge: NuvioPlaybackBridge,
        onPlayArchive: (NuvioChannel, NuvioProgramme, Long) -> Unit,
    ): Boolean {
        val banner = uiState as? AdSkipUiState.UndoBanner ?: return false
        timerJob?.cancel()
        memory.appendUserAction(banner.channel.displayName, banner.originalProgramme.startMs / 1000L, "UNDO", banner.result)
        if (banner.wasBeforeEpg) {
            suppressNextStart = true
            onPlayArchive(banner.channel, banner.originalProgramme, banner.previousPosMs)
        } else {
            bridge.seekToMs(banner.previousPosMs)
        }
        uiState = AdSkipUiState.Idle
        return true
    }

    fun cancel() {
        activeSessionKey = null
        cancelJobsOnly()
        adBreaks = emptyList()
        uiState = AdSkipUiState.Idle
    }

    private fun cancelJobsOnly() {
        detectJob?.cancel()
        detectJob = null
        breakScanJob?.cancel()
        breakScanJob = null
        timerJob?.cancel()
        timerJob = null
    }

    private fun launchBreakScan(
        sessionKey: String,
        channel: NuvioChannel,
        programme: NuvioProgramme,
        prefs: NuvioUiPrefsState,
        ctx: AdSkipBreakScanContext?,
        introBreak: AdBreakRange?,
    ) {
        breakScanJob?.cancel()
        breakScanJob = scope.launch {
            try {
                val ua = repo.sourceUserAgent(channel.sourceId)
                val breaks = if (ctx != null) {
                    detector.scanMidrollBreaks(
                        ctx = ctx,
                        introBreak = introBreak,
                        par = prefs.adSkipParallel,
                        onProgress = { list ->
                            if (activeSessionKey == sessionKey) adBreaks = list
                        },
                    )
                } else {
                    detector.scanProgrammeBreaksOnly(
                        channel = channel,
                        programme = programme,
                        userAgent = ua,
                        par = prefs.adSkipParallel,
                        introBreak = introBreak,
                        onProgress = { list ->
                            if (activeSessionKey == sessionKey) adBreaks = list
                        },
                    )
                }
                if (isActive && activeSessionKey == sessionKey) {
                    adBreaks = breaks
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "AdSkip break scan failed: ${t.javaClass.simpleName}")
            }
        }
    }

    private fun showOfferWithTimeout(offer: AdSkipUiState.OfferSkip, bridge: NuvioPlaybackBridge) {
        uiState = offer
        timerJob?.cancel()
        timerJob = scope.launch {
            val createdAt = System.currentTimeMillis()
            var visibleElapsedMs = 0L
            var lastTick = createdAt
            while (isActive && visibleElapsedMs < OFFER_TIMEOUT_MS && System.currentTimeMillis() - createdAt < MAX_OFFER_WALL_MS) {
                delay(250L)
                val now = System.currentTimeMillis()
                if (overlayVisible) {
                    visibleElapsedMs += (now - lastTick)
                }
                lastTick = now
                if (!offer.isBeforeEpg && bridge.snapshot.value.positionMs > offer.targetMs + PAST_TARGET_TOLERANCE_MS) {
                    break
                }
            }
            if (uiState == offer) {
                memory.appendUserAction(offer.channel.displayName, offer.programme.startMs / 1000L, "IGNORED", offer.result)
                uiState = AdSkipUiState.Idle
            }
        }
    }

    private fun showUndoWithTimeout(banner: AdSkipUiState.UndoBanner) {
        uiState = banner
        timerJob?.cancel()
        timerJob = scope.launch {
            delay(UNDO_TIMEOUT_MS)
            if (uiState == banner) {
                uiState = AdSkipUiState.Idle
            }
        }
    }

    companion object {
        private const val TAG = "ForkAdSkip"
        private const val RESUME_SKIP_CUTOFF_MS = 5_000L
        private const val PAST_TARGET_TOLERANCE_MS = 2_000L
        private const val OFFER_TIMEOUT_MS = 10_000L
        private const val MAX_OFFER_WALL_MS = 25_000L
        private const val UNDO_TIMEOUT_MS = 8_000L
    }
}
