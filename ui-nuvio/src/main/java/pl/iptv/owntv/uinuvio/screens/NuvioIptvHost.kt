package pl.iptv.owntv.uinuvio.screens

import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import pl.iptv.owntv.ext.automation.ExtUiBenchBus
import pl.iptv.owntv.ext.memory.PhysicalMemoryRegulator
import pl.iptv.owntv.ext.merge.LiveUnionFindMerger
import pl.iptv.owntv.ext.merge.VodSqlStreamMerger
import pl.iptv.owntv.ext.player.FailoverAndArchiveRouter
import pl.iptv.owntv.uinuvio.catchup.NuvioAiringRace
import pl.iptv.owntv.uinuvio.catchup.NuvioArchiveOffer
import pl.iptv.owntv.uinuvio.catchup.NuvioCatchupDepth
import pl.iptv.owntv.uinuvio.catchup.NuvioCatchupUrls
import pl.iptv.owntv.uinuvio.catchup.NuvioCoverResolver
import pl.iptv.owntv.uinuvio.ds.NuvioTheme
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioPlaybackBridge
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioRamGuard
import pl.iptv.owntv.uinuvio.engine.NuvioRecentEntry
import pl.iptv.owntv.uinuvio.engine.NuvioStartDestination
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import tv.own.owntv.core.database.OwnTVDatabase

private enum class NuvioDest { GUIDE, DISCOVER, SEARCH, RECENTS, SETTINGS, PLAYER }

@Composable
fun NuvioIptvHost(
    bridge: NuvioPlaybackBridge,
    onExitApp: () -> Unit,
    onReportFullyDrawn: () -> Unit,
    onOpenClassicSources: () -> Unit,
    onOpenClassicSettings: () -> Unit,
    onSwitchToClassicUi: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val repo: NuvioEngineRepository = koinInject()
    val stateStore: NuvioStateStore = koinInject()
    val ramGuard: NuvioRamGuard = koinInject()
    val catchupDepth: NuvioCatchupDepth = koinInject()
    val airingRace: NuvioAiringRace = koinInject()
    val archiveOffer: NuvioArchiveOffer = koinInject()
    val coverResolver: NuvioCoverResolver = koinInject()
    val memoryRegulator: PhysicalMemoryRegulator = koinInject()
    val router: FailoverAndArchiveRouter = koinInject()
    val liveMerger: LiveUnionFindMerger = koinInject()
    val vodMerger: VodSqlStreamMerger = koinInject()
    val db: OwnTVDatabase = koinInject()

    val scope = rememberCoroutineScope()
    val hostStartMs = remember { SystemClock.elapsedRealtime() }
    val prefs by stateStore.prefs.collectAsStateWithLifecycle()
    val favIds by bridge.favoriteChannelIds.collectAsStateWithLifecycle()

    var dest by remember {
        mutableStateOf(
            if (prefs.startOn == NuvioStartDestination.RECENTS) NuvioDest.RECENTS else NuvioDest.GUIDE,
        )
    }
    var searchSeedQuery by remember { mutableStateOf("") }
    var activeChannel by remember { mutableStateOf<NuvioChannel?>(null) }
    var activeArchiveProg by remember { mutableStateOf<NuvioProgramme?>(null) }
    var drawnReported by remember { mutableStateOf(false) }

    fun markDrawnOnce() {
        if (!drawnReported) {
            drawnReported = true
            ExtUiBenchBus.recordMetric("cold_live_tv_ms", SystemClock.elapsedRealtime() - hostStartMs)
            onReportFullyDrawn()
        }
    }

    fun launchLive(channel: NuvioChannel, zapList: List<NuvioChannel> = emptyList()) {
        bridge.stopPreview()
        archiveOffer.clear()
        activeChannel = channel
        activeArchiveProg = null
        stateStore.recordRecent(
            NuvioRecentEntry(
                channelId = channel.id,
                programmeTitle = null,
                startMs = null,
                stopMs = null,
                watchedAtMs = System.currentTimeMillis(),
                isArchive = false,
            ),
        )
        bridge.playLive(channel.id, zapList.map { it.id })
        dest = NuvioDest.PLAYER
    }

    fun launchArchive(channel: NuvioChannel, programme: NuvioProgramme, resumeOffsetMs: Long = 0L) {
        bridge.stopPreview()
        archiveOffer.clear()
        scope.launch {
            val win = runCatching { airingRace.pickBestAiring(channel, programme) }.getOrNull()
            val targetCh = win?.channel ?: channel
            val targetProg = win?.programme ?: programme
            val url = win?.url ?: NuvioCatchupUrls.resolveUrl(router, targetCh, targetProg)
            activeChannel = targetCh
            activeArchiveProg = targetProg
            stateStore.recordRecent(
                NuvioRecentEntry(
                    channelId = targetCh.id,
                    programmeTitle = targetProg.title,
                    startMs = targetProg.startMs,
                    stopMs = targetProg.stopMs,
                    watchedAtMs = System.currentTimeMillis(),
                    isArchive = true,
                ),
            )
            bridge.playCatchup(
                channelId = targetCh.id,
                programme = targetProg,
                resolvedArchiveUrl = url,
                startOffsetMs = resumeOffsetMs,
            )
            ExtUiBenchBus.recordMetric("play_catchup_launched_ms", 0L, "ch=${targetCh.displayName} prog=${targetProg.title}")
            dest = NuvioDest.PLAYER
        }
    }

    DisposableEffect(Unit) {
        ramGuard.onEnterTvSection()
        onDispose {
            bridge.stopPreview()
            ramGuard.onLeaveTvSection()
        }
    }

    // Sonda glebokosci archiwum (1..21 dni, raz na 24 h na zrodlo).
    LaunchedEffect(Unit) {
        stateStore.ensureLoaded()
        val sourceIds = repo.activeSources().map { it.id }
        catchupDepth.probeStaleSources(repo, sourceIds)
    }

    // Szyna automatyzacji ADB (`UI_GOTO`, `UI_BENCH_DUMP`) dla weryfikacji na JMGO.
    LaunchedEffect(Unit) {
        var uiGotoJob: Job? = null
        ExtUiBenchBus.commands.collect { cmd ->
            when (cmd.type) {
                "UI_GOTO" -> {
                    uiGotoJob?.cancel()
                    uiGotoJob = launch {
                        when (cmd.screen) {
                            "GUIDE" -> {
                                if (dest == NuvioDest.PLAYER) bridge.exitPlayer()
                                dest = NuvioDest.GUIDE
                            }
                            "DISCOVER" -> {
                                bridge.stopPreview()
                                if (dest == NuvioDest.PLAYER) bridge.exitPlayer()
                                dest = NuvioDest.DISCOVER
                            }
                            "SEARCH" -> {
                                bridge.stopPreview()
                                if (dest == NuvioDest.PLAYER) bridge.exitPlayer()
                                searchSeedQuery = cmd.query
                                dest = NuvioDest.SEARCH
                            }
                            "RECENTS" -> {
                                bridge.stopPreview()
                                if (dest == NuvioDest.PLAYER) bridge.exitPlayer()
                                dest = NuvioDest.RECENTS
                            }
                            "SETTINGS" -> {
                                bridge.stopPreview()
                                if (dest == NuvioDest.PLAYER) bridge.exitPlayer()
                                dest = NuvioDest.SETTINGS
                            }
                            "PLAY_LIVE" -> {
                                val srcs = repo.activeSources().map { it.id }
                                val ch = if (cmd.channelId > 0L) repo.getChannel(cmd.channelId)
                                else repo.loadChannelsWindow(srcs, limit = 10).firstOrNull()
                                if (ch != null) launchLive(ch)
                            }
                            "PLAY_CATCHUP" -> {
                                val srcs = repo.activeSources().map { it.id }
                                val now = System.currentTimeMillis()
                                val candidates = if (cmd.channelId > 0L) listOfNotNull(repo.getChannel(cmd.channelId))
                                else repo.loadCatchupChannelsWithEpg(srcs, nowMs = now, limit = 3)
                                for (ch in candidates) {
                                    val progs = repo.loadGuideRow(ch, now - 16L * 3_600_000L, now, withDescription = false)
                                    val past = progs.lastOrNull { it.isPastAt(now) }
                                    if (past != null) {
                                        ExtUiBenchBus.recordMetric("play_catchup_selected_ms", 0L, "ch=${ch.displayName} prog=${past.title}")
                                        launchArchive(ch, past, 0L)
                                        break
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    NuvioTheme(highContrast = prefs.highContrast) {
        Box(modifier.fillMaxSize()) {
            when (dest) {
                NuvioDest.GUIDE -> NuvioLiveTvScreen(
                    repo = repo,
                    stateStore = stateStore,
                    bridge = bridge,
                    catchupDepth = catchupDepth,
                    coverResolver = coverResolver,
                    onFirstContentReady = ::markDrawnOnce,
                    onOpenDiscover = { dest = NuvioDest.DISCOVER },
                    onOpenSearch = { searchSeedQuery = ""; dest = NuvioDest.SEARCH },
                    onOpenRecents = { dest = NuvioDest.RECENTS },
                    onOpenSettings = { dest = NuvioDest.SETTINGS },
                    onOpenSources = {
                        bridge.stopPreview()
                        onOpenClassicSources()
                    },
                    onPlayLive = { ch, list -> launchLive(ch, list) },
                    onPlayArchive = { ch, prog, offset -> launchArchive(ch, prog, offset) },
                    onBack = onExitApp,
                )
                NuvioDest.DISCOVER -> NuvioDiscoverScreen(
                    repo = repo,
                    stateStore = stateStore,
                    coverResolver = coverResolver,
                    favoriteIds = favIds,
                    onBack = { dest = NuvioDest.GUIDE },
                    onOpenGuide = { dest = NuvioDest.GUIDE },
                    onOpenSearch = { searchSeedQuery = ""; dest = NuvioDest.SEARCH },
                    onOpenRecents = { dest = NuvioDest.RECENTS },
                    onOpenSettings = { dest = NuvioDest.SETTINGS },
                    onPlayLive = { launchLive(it) },
                    onPlayArchive = { ch, prog, off -> launchArchive(ch, prog, off) },
                    onOpenProgramme = { ch, _ -> launchLive(ch) },
                )
                NuvioDest.SEARCH -> NuvioSearchScreen(
                    repo = repo,
                    stateStore = stateStore,
                    initialQuery = searchSeedQuery,
                    onBack = { dest = NuvioDest.GUIDE },
                    onPlayLive = { launchLive(it) },
                    onPlayArchive = { ch, prog -> launchArchive(ch, prog, 0L) },
                    onOpenProgramme = { ch, _ -> launchLive(ch) },
                )
                NuvioDest.RECENTS -> NuvioRecentsScreen(
                    repo = repo,
                    stateStore = stateStore,
                    onBack = {
                        markDrawnOnce()
                        dest = NuvioDest.GUIDE
                    },
                    onOpenGuide = { dest = NuvioDest.GUIDE },
                    onOpenDiscover = { dest = NuvioDest.DISCOVER },
                    onOpenSearch = { searchSeedQuery = ""; dest = NuvioDest.SEARCH },
                    onOpenSettings = { dest = NuvioDest.SETTINGS },
                    onPlayLive = { launchLive(it) },
                    onPlayArchive = { ch, prog, off -> launchArchive(ch, prog, off) },
                    onOpenProgramme = { ch, _ -> launchLive(ch) },
                )
                NuvioDest.SETTINGS -> NuvioSettingsScreen(
                    stateStore = stateStore,
                    memoryRegulator = memoryRegulator,
                    router = router,
                    liveMerger = liveMerger,
                    vodMerger = vodMerger,
                    db = db,
                    onBack = { dest = NuvioDest.GUIDE },
                    onOpenSources = onOpenClassicSources,
                    onOpenClassicSettings = onOpenClassicSettings,
                    onSwitchClassicUi = onSwitchToClassicUi,
                )
                NuvioDest.PLAYER -> {
                    val ch = activeChannel
                    if (ch == null) {
                        dest = NuvioDest.GUIDE
                    } else {
                        NuvioLivePlayerOverlay(
                            initialChannel = ch,
                            initialArchiveProgramme = activeArchiveProg,
                            repo = repo,
                            stateStore = stateStore,
                            bridge = bridge,
                            catchupDepth = catchupDepth,
                            archiveOffer = archiveOffer,
                            onPlayLive = { launchLive(it) },
                            onPlayArchive = { tch, tpr, off -> launchArchive(tch, tpr, off) },
                            onExitPlayer = { dest = NuvioDest.GUIDE },
                        )
                    }
                }
            }
            if (dest == NuvioDest.RECENTS && !drawnReported) {
                LaunchedEffect(Unit) { markDrawnOnce() }
            }
        }
    }
}
