package pl.iptv.owntv.uinuvio.screens

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import pl.iptv.owntv.ext.automation.ExtUiBenchBus
import pl.iptv.owntv.ext.memory.PhysicalMemoryRegulator
import pl.iptv.owntv.ext.merge.LiveUnionFindMerger
import pl.iptv.owntv.ext.merge.VodSqlStreamMerger
import pl.iptv.owntv.ext.player.FailoverAndArchiveRouter
import pl.iptv.owntv.uinuvio.R
import pl.iptv.owntv.uinuvio.adskip.LiveTvAdSkipController
import pl.iptv.owntv.uinuvio.catchup.NuvioAiringRace
import pl.iptv.owntv.uinuvio.catchup.NuvioArchiveOffer
import pl.iptv.owntv.uinuvio.catchup.NuvioCatchupDepth
import pl.iptv.owntv.uinuvio.catchup.NuvioCatchupUrls
import pl.iptv.owntv.uinuvio.catchup.NuvioCoverResolver
import pl.iptv.owntv.uinuvio.catchup.NuvioLiveRace
import pl.iptv.owntv.uinuvio.catchup.NuvioProgrammeMetaResolver
import pl.iptv.owntv.uinuvio.ds.NuvioBlurBitmap
import pl.iptv.owntv.uinuvio.ds.NuvioDialogOverlay
import pl.iptv.owntv.uinuvio.ds.NuvioIcon
import pl.iptv.owntv.uinuvio.ds.NuvioColor
import pl.iptv.owntv.uinuvio.ds.NuvioRadius
import pl.iptv.owntv.uinuvio.ds.NuvioSize
import pl.iptv.owntv.uinuvio.ds.NuvioSpacing
import pl.iptv.owntv.uinuvio.ds.NuvioSurface
import pl.iptv.owntv.uinuvio.ds.NuvioSurfaceKind
import pl.iptv.owntv.uinuvio.ds.NuvioText
import pl.iptv.owntv.uinuvio.ds.NuvioTextVariant
import pl.iptv.owntv.uinuvio.ds.NuvioTheme
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioHabitEngine
import pl.iptv.owntv.uinuvio.engine.NuvioPlaybackBridge
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioRamGuard
import pl.iptv.owntv.uinuvio.engine.NuvioRecentEntry
import pl.iptv.owntv.uinuvio.engine.NuvioReminder
import pl.iptv.owntv.uinuvio.engine.NuvioShowIdentity
import pl.iptv.owntv.uinuvio.engine.NuvioStartDestination
import pl.iptv.owntv.uinuvio.engine.NuvioStartedShowAlert
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import tv.own.owntv.core.database.OwnTVDatabase
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class NuvioDest { GUIDE, DISCOVER, SEARCH, SETTINGS, PLAYER, PROGRAMME }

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
    val liveRace: NuvioLiveRace = koinInject()
    val archiveOffer: NuvioArchiveOffer = koinInject()
    val adSkipController: LiveTvAdSkipController = koinInject()
    val coverResolver: NuvioCoverResolver = koinInject()
    val metaResolver: NuvioProgrammeMetaResolver = koinInject()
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
            if (prefs.startOn == NuvioStartDestination.RECENTS) NuvioDest.DISCOVER else NuvioDest.GUIDE,
        )
    }
    var discoverInitialWatchedOnly by remember { mutableStateOf(prefs.startOn == NuvioStartDestination.RECENTS) }
    var showExitPrompt by remember { mutableStateOf(false) }
    var searchSeedQuery by remember { mutableStateOf("") }
    var activeChannel by remember { mutableStateOf<NuvioChannel?>(null) }
    var activeChannelList by remember { mutableStateOf<List<NuvioChannel>>(emptyList()) }
    var activeArchiveProg by remember { mutableStateOf<NuvioProgramme?>(null) }
    var activeArchiveResumeOffsetMs by remember { mutableLongStateOf(0L) }
    var detailTarget by remember { mutableStateOf<Pair<NuvioChannel, NuvioProgramme>?>(null) }
    var detailReturnDest by remember { mutableStateOf(NuvioDest.GUIDE) }
    var detailReturnArchivePosMs by remember { mutableLongStateOf(0L) }
    var detailFallbackBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var playerReturnDest by remember { mutableStateOf(NuvioDest.GUIDE) }
    var activeReminder by remember { mutableStateOf<NuvioReminder?>(null) }
    var activeStartAlert by remember { mutableStateOf<NuvioStartedShowAlert?>(null) }
    val dismissedStartAlertKeys = remember { HashSet<String>() }
    var liveLaunchJob by remember { mutableStateOf<Job?>(null) }
    var archiveLaunchJob by remember { mutableStateOf<Job?>(null) }
    var drawnReported by remember { mutableStateOf(false) }

    fun rememberPlayerReturnDest(fromDest: NuvioDest) {
        when (fromDest) {
            NuvioDest.PLAYER -> Unit
            NuvioDest.PROGRAMME -> {
                if (detailReturnDest != NuvioDest.PLAYER && detailReturnDest != NuvioDest.PROGRAMME) {
                    playerReturnDest = detailReturnDest
                }
            }
            else -> playerReturnDest = fromDest
        }
    }

    fun cancelLaunchJobs() {
        liveLaunchJob?.cancel()
        liveLaunchJob = null
        archiveLaunchJob?.cancel()
        archiveLaunchJob = null
    }

    fun markDrawnOnce() {
        if (!drawnReported) {
            drawnReported = true
            ExtUiBenchBus.recordMetric("cold_live_tv_ms", SystemClock.elapsedRealtime() - hostStartMs)
            onReportFullyDrawn()
        }
    }

    fun launchLive(channel: NuvioChannel, zapList: List<NuvioChannel> = emptyList()) {
        rememberPlayerReturnDest(dest)
        val previewMatches = bridge.snapshot.value.previewChannelId == channel.id
        if (!previewMatches) {
            bridge.stopPreview()
        }
        archiveOffer.clear()
        adSkipController.cancel()
        cancelLaunchJobs()
        activeChannel = channel
        if (zapList.isNotEmpty()) activeChannelList = zapList
        activeArchiveProg = null
        activeArchiveResumeOffsetMs = 0L
        dest = NuvioDest.PLAYER
        val bypassPreRace = !stateStore.isUnavailable(channel.id)
        if (bypassPreRace) {
            bridge.playLive(channel.id, zapList.map { it.id })
        }
        liveLaunchJob = scope.launch {
            val target = if (bypassPreRace) {
                channel
            } else {
                val win = runCatching { liveRace.pickFastestLive(channel) }.getOrNull()
                if (!isActive || dest != NuvioDest.PLAYER) return@launch
                (win?.channel ?: channel).also { resolved ->
                    activeChannel = resolved
                    if (resolved.id != channel.id) {
                        bridge.stopPreview()
                    }
                    bridge.playLive(resolved.id, zapList.map { it.id })
                }
            }
            val nowPlay = System.currentTimeMillis()
            stateStore.recordRecent(
                NuvioRecentEntry(
                    channelId = target.id,
                    programmeTitle = null,
                    startMs = null,
                    stopMs = null,
                    watchedAtMs = nowPlay,
                    isArchive = false,
                ),
            )
            runCatching {
                val livePr = repo.loadGuideRow(target, nowPlay - 300_000L, nowPlay + 300_000L, withDescription = false)
                    .firstOrNull { it.isLiveAt(nowPlay) }
                stateStore.recordHabitEvent(livePr?.title, target.id, nowPlay)
            }
        }
    }

    fun launchArchive(channel: NuvioChannel, programme: NuvioProgramme, resumeOffsetMs: Long = 0L) {
        rememberPlayerReturnDest(dest)
        bridge.stopPreview()
        archiveOffer.clear()
        adSkipController.cancel()
        cancelLaunchJobs()
        activeChannel = channel
        activeArchiveProg = programme
        activeArchiveResumeOffsetMs = resumeOffsetMs
        dest = NuvioDest.PLAYER
        archiveLaunchJob = scope.launch {
            val win = runCatching { airingRace.pickBestAiring(channel, programme) }.getOrNull()
            if (!isActive || dest != NuvioDest.PLAYER) return@launch
            val targetCh = win?.channel ?: channel
            val targetProg = win?.programme ?: programme
            val url = win?.url ?: NuvioCatchupUrls.resolveUrl(router, targetCh, targetProg)
            activeChannel = targetCh
            activeArchiveProg = targetProg
            val nowPlay = System.currentTimeMillis()
            stateStore.recordRecent(
                NuvioRecentEntry(
                    channelId = targetCh.id,
                    programmeTitle = targetProg.title,
                    startMs = targetProg.startMs,
                    stopMs = targetProg.stopMs,
                    watchedAtMs = nowPlay,
                    isArchive = true,
                ),
            )
            stateStore.recordHabitEvent(targetProg.title, targetCh.id, nowPlay)
            bridge.playCatchup(
                channelId = targetCh.id,
                programme = targetProg,
                resolvedArchiveUrl = url,
                startOffsetMs = resumeOffsetMs,
            )
            ExtUiBenchBus.recordMetric("play_catchup_launched_ms", 0L, "ch=${targetCh.displayName} prog=${targetProg.title}")
        }
    }

    fun openProgramme(channel: NuvioChannel, programme: NuvioProgramme, from: NuvioDest) {
        cancelLaunchJobs()
        bridge.stopPreview()
        detailFallbackBitmap = null
        detailTarget = channel to programme
        detailReturnDest = from
        if (from == NuvioDest.PLAYER) {
            detailReturnArchivePosMs = if (activeArchiveProg != null) bridge.snapshot.value.positionMs.coerceAtLeast(0L) else 0L
            scope.launch {
                val rawFrame = runCatching { bridge.captureLastFrame480x270() }.getOrNull()
                if (rawFrame != null) {
                    val blurred = runCatching {
                        NuvioBlurBitmap.blurScaled(rawFrame, cacheKey = "frame_${channel.id}_${programme.startMs}")
                    }.getOrNull()
                    detailFallbackBitmap = blurred
                    if (blurred !== rawFrame && !rawFrame.isRecycled) rawFrame.recycle()
                }
                bridge.exitPlayer()
                dest = NuvioDest.PROGRAMME
            }
        } else {
            detailReturnArchivePosMs = 0L
            dest = NuvioDest.PROGRAMME
        }
    }

    // Gwarancja wznowienia strumienia po powrocie z tla w pelnym ekranie (bez czarnego ekranu).
    val lifecycleOwner = LocalLifecycleOwner.current
    var stoppedInPlayer by remember { mutableStateOf(false) }
    var stoppedArchivePosMs by remember { mutableLongStateOf(0L) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    if (dest == NuvioDest.PLAYER) {
                        stoppedInPlayer = true
                        stoppedArchivePosMs = if (activeArchiveProg != null) bridge.snapshot.value.positionMs.coerceAtLeast(0L) else 0L
                    } else {
                        stoppedInPlayer = false
                    }
                }
                Lifecycle.Event.ON_START -> {
                    if (stoppedInPlayer && dest == NuvioDest.PLAYER) {
                        stoppedInPlayer = false
                        val ch = activeChannel
                        val arch = activeArchiveProg
                        val pos = stoppedArchivePosMs
                        scope.launch {
                            delay(650L)
                            val snap = bridge.snapshot.value
                            if (dest == NuvioDest.PLAYER && ch != null && !snap.isPlaying && !snap.isBuffering &&
                                snap.errorKind == pl.iptv.owntv.uinuvio.engine.NuvioErrorKind.NONE
                            ) {
                                if (arch != null) launchArchive(ch, arch, pos) else launchLive(ch, activeChannelList)
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(prefs.remindersEnabled) {
        if (!prefs.remindersEnabled) {
            activeReminder = null
            return@LaunchedEffect
        }
        while (true) {
            val due = stateStore.dueReminder(System.currentTimeMillis())
            if (due != null) {
                activeReminder = due
                delay(10_000L)
                stateStore.dismissReminder(due.key)
                activeReminder = null
            }
            delay(30_000L)
        }
    }

    // Wykrywanie startu nowego odcinka/wydania ulubionego lub nawykowego programu (dialog D-pad).
    LaunchedEffect(prefs.remindersEnabled) {
        if (!prefs.remindersEnabled) {
            activeStartAlert = null
            return@LaunchedEffect
        }
        delay(8_000L)
        while (true) {
            val now = System.currentTimeMillis()
            val followed = stateStore.followedShows.value
            val habits = NuvioHabitEngine.scoreForWindow(stateStore.habitEvents.value, now)
            val watchLog = stateStore.watchRecords.value
            val probeTitles = (followed.map { it.title } + habits.map { it.title })
                .distinctBy { NuvioShowIdentity.normalizeTitle(it) }
                .take(10)
            if (probeTitles.isNotEmpty() && activeStartAlert == null && !showExitPrompt) {
                val liveAirings = ArrayList<Pair<NuvioChannel, NuvioProgramme>>()
                for (title in probeTitles) {
                    val hits = runCatching {
                        repo.searchProgrammesFts(title, now - 12 * 60_000L, now + 60_000L, limit = 4)
                    }.getOrDefault(emptyList())
                    hits.filter { (_, pr) -> pr.isLiveAt(now) }.forEach { liveAirings.add(it) }
                }
                val alert = NuvioHabitEngine.findNewlyStartedAlert(
                    followedShows = followed,
                    habits = habits,
                    liveAirings = liveAirings,
                    watchRecords = watchLog,
                    nowMs = now,
                    dismissedKeys = dismissedStartAlertKeys,
                )
                if (alert != null && (dest != NuvioDest.PLAYER || activeChannel?.id != alert.channel.id)) {
                    activeStartAlert = alert
                }
            }
            delay(60_000L)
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
                                cancelLaunchJobs()
                                if (dest == NuvioDest.PLAYER) bridge.exitPlayer()
                                dest = NuvioDest.GUIDE
                            }
                            "DISCOVER" -> {
                                cancelLaunchJobs()
                                bridge.stopPreview()
                                if (dest == NuvioDest.PLAYER) bridge.exitPlayer()
                                discoverInitialWatchedOnly = false
                                dest = NuvioDest.DISCOVER
                            }
                            "SEARCH" -> {
                                cancelLaunchJobs()
                                bridge.stopPreview()
                                if (dest == NuvioDest.PLAYER) bridge.exitPlayer()
                                searchSeedQuery = cmd.query
                                dest = NuvioDest.SEARCH
                            }
                            "RECENTS" -> {
                                cancelLaunchJobs()
                                bridge.stopPreview()
                                if (dest == NuvioDest.PLAYER) bridge.exitPlayer()
                                discoverInitialWatchedOnly = true
                                dest = NuvioDest.DISCOVER
                            }
                            "SETTINGS" -> {
                                cancelLaunchJobs()
                                bridge.stopPreview()
                                if (dest == NuvioDest.PLAYER) bridge.exitPlayer()
                                dest = NuvioDest.SETTINGS
                            }
                            "PROGRAMME" -> {
                                cancelLaunchJobs()
                                bridge.stopPreview()
                                if (dest == NuvioDest.PLAYER) bridge.exitPlayer()
                                val now = System.currentTimeMillis()
                                val srcs = repo.activeSources().map { it.id }
                                val sampleChs = repo.loadChannelsWindow(srcs, limit = 16)
                                var pickedPair: Pair<NuvioChannel, NuvioProgramme>? = null
                                for (c in sampleChs) {
                                    val row = repo.loadGuideRow(c, now - 6L * 3_600_000L, now + 6L * 3_600_000L, withDescription = true)
                                    val liveOrFirst = row.firstOrNull { it.isLiveAt(now) } ?: row.firstOrNull()
                                    if (liveOrFirst != null) {
                                        pickedPair = c to liveOrFirst
                                        break
                                    }
                                }
                                val finalPair = pickedPair ?: detailTarget ?: sampleChs.firstOrNull()?.let { c ->
                                    c to NuvioProgramme(
                                        id = 0L,
                                        sourceId = c.sourceId,
                                        epgChannelId = c.epgChannelId ?: "",
                                        startMs = now - 1_800_000L,
                                        stopMs = now + 1_800_000L,
                                        title = c.displayName,
                                    )
                                }
                                if (finalPair != null) {
                                    detailTarget = finalPair
                                    detailReturnDest = NuvioDest.GUIDE
                                    dest = NuvioDest.PROGRAMME
                                }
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
        BackHandler(enabled = dest == NuvioDest.GUIDE || showExitPrompt) {
            if (showExitPrompt) {
                showExitPrompt = false
            } else {
                showExitPrompt = true
            }
        }
        Box(modifier.fillMaxSize()) {
            when (dest) {
                NuvioDest.GUIDE -> NuvioLiveTvScreen(
                    repo = repo,
                    stateStore = stateStore,
                    bridge = bridge,
                    catchupDepth = catchupDepth,
                    coverResolver = coverResolver,
                    onFirstContentReady = ::markDrawnOnce,
                    onOpenDiscover = { discoverInitialWatchedOnly = false; dest = NuvioDest.DISCOVER },
                    onOpenSearch = { searchSeedQuery = ""; dest = NuvioDest.SEARCH },
                    onOpenRecents = { discoverInitialWatchedOnly = true; dest = NuvioDest.DISCOVER },
                    onOpenSettings = { dest = NuvioDest.SETTINGS },
                    onOpenSources = {
                        bridge.stopPreview()
                        onOpenClassicSources()
                    },
                    onOpenProgramme = { ch, prog -> openProgramme(ch, prog, NuvioDest.GUIDE) },
                    onPlayLive = { ch, list -> launchLive(ch, list) },
                    onPlayArchive = { ch, prog, offset -> launchArchive(ch, prog, offset) },
                    onBack = { showExitPrompt = true },
                )
                NuvioDest.DISCOVER -> NuvioDiscoverScreen(
                    repo = repo,
                    stateStore = stateStore,
                    coverResolver = coverResolver,
                    favoriteIds = favIds,
                    initialWatchedOnly = discoverInitialWatchedOnly,
                    onBack = {
                        markDrawnOnce()
                        dest = NuvioDest.GUIDE
                    },
                    onOpenGuide = { dest = NuvioDest.GUIDE },
                    onOpenSearch = { searchSeedQuery = ""; dest = NuvioDest.SEARCH },
                    onOpenSettings = { dest = NuvioDest.SETTINGS },
                    onPlayLive = { launchLive(it) },
                    onPlayArchive = { ch, prog, off -> launchArchive(ch, prog, off) },
                    onOpenProgramme = { ch, prog -> openProgramme(ch, prog, NuvioDest.DISCOVER) },
                )
                NuvioDest.SEARCH -> NuvioSearchScreen(
                    repo = repo,
                    stateStore = stateStore,
                    coverResolver = coverResolver,
                    catchupDepth = catchupDepth,
                    initialQuery = searchSeedQuery,
                    onBack = { dest = NuvioDest.GUIDE },
                    onPlayLive = { launchLive(it) },
                    onPlayArchive = { ch, prog -> launchArchive(ch, prog, 0L) },
                    onOpenProgramme = { ch, prog -> openProgramme(ch, prog, NuvioDest.SEARCH) },
                )
                NuvioDest.SETTINGS -> NuvioSettingsScreen(
                    stateStore = stateStore,
                    bridge = bridge,
                    memoryRegulator = memoryRegulator,
                    router = router,
                    liveMerger = liveMerger,
                    vodMerger = vodMerger,
                    db = db,
                    metaResolver = metaResolver,
                    repo = repo,
                    onBack = { dest = NuvioDest.GUIDE },
                    onOpenSources = onOpenClassicSources,
                    onOpenClassicSettings = onOpenClassicSettings,
                    onSwitchClassicUi = onSwitchToClassicUi,
                )
                NuvioDest.PROGRAMME -> {
                    val target = detailTarget
                    if (target == null) {
                        dest = NuvioDest.GUIDE
                    } else {
                        NuvioProgrammeDetailScreen(
                            channel = target.first,
                            programme = target.second,
                            repo = repo,
                            stateStore = stateStore,
                            catchupDepth = catchupDepth,
                            coverResolver = coverResolver,
                            metaResolver = metaResolver,
                            fallbackBackdropBitmap = detailFallbackBitmap,
                            onPlayLive = { ch -> launchLive(ch) },
                            onPlayArchive = { ch, pr, off -> launchArchive(ch, pr, off) },
                            onBack = {
                                if (detailReturnDest == NuvioDest.PLAYER) {
                                    val ch = activeChannel
                                    val arch = activeArchiveProg
                                    when {
                                        arch != null && ch != null -> launchArchive(ch, arch, detailReturnArchivePosMs)
                                        ch != null -> launchLive(ch, activeChannelList)
                                        else -> dest = playerReturnDest
                                    }
                                } else {
                                    dest = detailReturnDest
                                }
                            },
                        )
                    }
                }
                NuvioDest.PLAYER -> {
                    val ch = activeChannel
                    if (ch == null) {
                        dest = NuvioDest.GUIDE
                    } else {
                        NuvioLivePlayerOverlay(
                            initialChannel = ch,
                            initialArchiveProgramme = activeArchiveProg,
                            initialArchiveResumeOffsetMs = activeArchiveResumeOffsetMs,
                            channelList = activeChannelList,
                            repo = repo,
                            stateStore = stateStore,
                            bridge = bridge,
                            catchupDepth = catchupDepth,
                            archiveOffer = archiveOffer,
                            adSkipController = adSkipController,
                            onOpenProgrammeDetail = { dCh, dPr -> openProgramme(dCh, dPr, NuvioDest.PLAYER) },
                            onPlaybackError = { errCh -> liveRace.invalidate(errCh) },
                            onPlayLive = { launchLive(it) },
                            onPlayArchive = { tch, tpr, off -> launchArchive(tch, tpr, off) },
                            onExitPlayer = {
                                cancelLaunchJobs()
                                adSkipController.cancel()
                                bridge.exitPlayer()
                                dest = playerReturnDest
                            },
                        )
                    }
                }
            }
            if (dest == NuvioDest.DISCOVER && !drawnReported) {
                LaunchedEffect(Unit) { markDrawnOnce() }
            }
            if (showExitPrompt) {
                NuvioDialogOverlay(
                    title = stringResource(R.string.nuvio_exit_title),
                    body = stringResource(R.string.nuvio_exit_body),
                    onDismiss = { showExitPrompt = false },
                    primaryLabel = stringResource(R.string.nuvio_exit_confirm),
                    onPrimary = {
                        showExitPrompt = false
                        onExitApp()
                    },
                    secondaryLabel = stringResource(R.string.nuvio_exit_cancel),
                    onSecondary = { showExitPrompt = false },
                    primaryFocusOnOpen = false,
                )
            }
            activeStartAlert?.let { alert ->
                val tFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
                NuvioDialogOverlay(
                    title = stringResource(R.string.nuvio_habit_dialog_title),
                    body = "${alert.programme.title} (${alert.reason})\n${alert.channel.displayName} · ${tFmt.format(Date(alert.programme.startMs))}",
                    onDismiss = {
                        dismissedStartAlertKeys.add(alert.alertKey)
                        activeStartAlert = null
                    },
                    primaryLabel = stringResource(R.string.nuvio_habit_dialog_switch),
                    onPrimary = {
                        dismissedStartAlertKeys.add(alert.alertKey)
                        activeStartAlert = null
                        launchLive(alert.channel)
                    },
                    secondaryLabel = stringResource(R.string.nuvio_habit_dialog_dismiss),
                    onSecondary = {
                        dismissedStartAlertKeys.add(alert.alertKey)
                        activeStartAlert = null
                    },
                    primaryFocusOnOpen = true,
                )
            }
            activeReminder?.let { rem ->
                val tFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
                NuvioSurface(
                    kind = NuvioSurfaceKind.Panel,
                    shape = RoundedCornerShape(NuvioRadius.Radius16),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(NuvioSpacing.Space40),
                ) {
                    Row(
                        Modifier.padding(horizontal = NuvioSpacing.Space16, vertical = NuvioSpacing.Space12),
                        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NuvioIcon("bell", size = NuvioSize.Icon20, tint = NuvioColor.delay)
                        NuvioText(
                            text = stringResource(
                                R.string.nuvio_reminder_soon,
                                rem.title,
                                rem.channelName,
                                tFmt.format(Date(rem.startMs)),
                            ),
                            variant = NuvioTextVariant.Label,
                            lines = 1,
                        )
                    }
                }
            }
        }
    }
}
