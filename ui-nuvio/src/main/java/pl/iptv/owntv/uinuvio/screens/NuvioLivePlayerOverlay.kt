package pl.iptv.owntv.uinuvio.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import pl.iptv.owntv.uinuvio.R
import pl.iptv.owntv.uinuvio.catchup.NuvioArchiveEndCard
import pl.iptv.owntv.uinuvio.catchup.NuvioArchiveOffer
import pl.iptv.owntv.uinuvio.catchup.NuvioArchiveOfferCard
import pl.iptv.owntv.uinuvio.catchup.NuvioCatchupDepth
import pl.iptv.owntv.uinuvio.ds.NuvioButton
import pl.iptv.owntv.uinuvio.ds.NuvioButtonKind
import pl.iptv.owntv.uinuvio.ds.NuvioCardStatus
import pl.iptv.owntv.uinuvio.ds.NuvioClock
import pl.iptv.owntv.uinuvio.ds.NuvioColor
import pl.iptv.owntv.uinuvio.ds.NuvioDivider
import pl.iptv.owntv.uinuvio.ds.NuvioGradient
import pl.iptv.owntv.uinuvio.ds.NuvioListRow
import pl.iptv.owntv.uinuvio.ds.NuvioMediaCard
import pl.iptv.owntv.uinuvio.ds.NuvioMotion
import pl.iptv.owntv.uinuvio.ds.NuvioPanelOverlay
import pl.iptv.owntv.uinuvio.ds.NuvioPlayerControls
import pl.iptv.owntv.uinuvio.ds.NuvioPlayerLoadingOverlay
import pl.iptv.owntv.uinuvio.ds.NuvioPlayerMode
import pl.iptv.owntv.uinuvio.ds.NuvioRadius
import pl.iptv.owntv.uinuvio.ds.NuvioRowKind
import pl.iptv.owntv.uinuvio.ds.NuvioSize
import pl.iptv.owntv.uinuvio.ds.NuvioSpacing
import pl.iptv.owntv.uinuvio.ds.NuvioStatusDot
import pl.iptv.owntv.uinuvio.ds.NuvioSurface
import pl.iptv.owntv.uinuvio.ds.NuvioSurfaceKind
import pl.iptv.owntv.uinuvio.ds.NuvioTag
import pl.iptv.owntv.uinuvio.ds.NuvioTagKind
import pl.iptv.owntv.uinuvio.ds.NuvioText
import pl.iptv.owntv.uinuvio.ds.NuvioTextVariant
import pl.iptv.owntv.uinuvio.ds.NuvioTone
import pl.iptv.owntv.uinuvio.ds.NuvioTrailing
import pl.iptv.owntv.uinuvio.ds.nuvioOk
import pl.iptv.owntv.uinuvio.ds.nuvioPanelTrap
import pl.iptv.owntv.uinuvio.engine.NuvioAiringKind
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioEpgCategories
import pl.iptv.owntv.uinuvio.engine.NuvioErrorKind
import pl.iptv.owntv.uinuvio.engine.NuvioMyListEntry
import pl.iptv.owntv.uinuvio.engine.NuvioPlayState
import pl.iptv.owntv.uinuvio.engine.NuvioPlaybackBridge
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioRecentEntry
import pl.iptv.owntv.uinuvio.engine.NuvioResumeEntry
import pl.iptv.owntv.uinuvio.engine.NuvioScrubSteps
import pl.iptv.owntv.uinuvio.engine.NuvioShowIdentity
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import pl.iptv.owntv.uinuvio.engine.NuvioTile
import pl.iptv.owntv.uinuvio.engine.NuvioTileMark
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val FOUR_HOURS_SEC = 4 * 3600
private const val LIVE_RESUME_MIN_MS = 30_000L
private const val LONG_DIR_MS = 520L
private const val SCRUB_IDLE_COMMIT_MS = 1200L

@Composable
fun NuvioLivePlayerOverlay(
    initialChannel: NuvioChannel,
    initialArchiveProgramme: NuvioProgramme?,
    channelList: List<NuvioChannel> = emptyList(),
    repo: NuvioEngineRepository,
    stateStore: NuvioStateStore,
    bridge: NuvioPlaybackBridge,
    catchupDepth: NuvioCatchupDepth,
    archiveOffer: NuvioArchiveOffer,
    onOpenProgrammeDetail: (NuvioChannel, NuvioProgramme) -> Unit = { _, _ -> },
    onPlaybackError: (NuvioChannel) -> Unit = {},
    onPlayLive: (NuvioChannel) -> Unit,
    onPlayArchive: (NuvioChannel, NuvioProgramme, Long) -> Unit,
    onExitPlayer: () -> Unit,
) {
    val p = NuvioColor
    val prefs by stateStore.prefs.collectAsStateWithLifecycle()
    val snap by bridge.snapshot.collectAsStateWithLifecycle()
    val favIds by bridge.favoriteChannelIds.collectAsStateWithLifecycle()
    val followedShows by stateStore.followedShows.collectAsStateWithLifecycle()
    val hiddenChannels by stateStore.hiddenChannelIds.collectAsStateWithLifecycle()

    var channel by remember(initialChannel.id, snap.currentChannelId) { mutableStateOf(initialChannel) }
    var archiveProgramme by remember(initialArchiveProgramme) { mutableStateOf(initialArchiveProgramme) }
    var sawCatchupActive by remember(initialArchiveProgramme) { mutableStateOf(snap.isCatchupActive) }
    var rowProgrammes by remember { mutableStateOf<List<NuvioProgramme>>(emptyList()) }
    var liveRowTiles by remember { mutableStateOf<List<NuvioTile>>(emptyList()) }
    var hudVisible by remember { mutableStateOf(true) }
    var hudLevel by remember { mutableIntStateOf(0) } // 0=HUD, 1=LiveRow, 2=Details
    var leanbackMode by remember { mutableStateOf(false) }
    var optionsOpen by remember { mutableStateOf(false) }
    var miniGuideOpen by remember { mutableStateOf(false) }
    var remoteGuideOpen by remember { mutableStateOf(false) }
    var audioPickerOpen by remember { mutableStateOf(false) }
    var subtitlePickerOpen by remember { mutableStateOf(false) }
    var seekFocused by remember { mutableStateOf(false) }
    var infoDownAtMs by remember { mutableLongStateOf(0L) }
    var touchTick by remember { mutableIntStateOf(0) }
    var endCardNext by remember { mutableStateOf<NuvioProgramme?>(null) }

    // Akcelerowane przewijanie na osi czasu (NuvioScrubSteps)
    var scrubTargetMs by remember { mutableStateOf<Long?>(null) }
    var scrubStreak by remember { mutableIntStateOf(0) }
    var scrubLastTickMs by remember { mutableLongStateOf(0L) }

    // Dlugie przytrzymanie kierunkow na ukrytym HUD
    var heldDirKey by remember { mutableStateOf<Key?>(null) }
    var heldDirDownAtMs by remember { mutableLongStateOf(0L) }
    var heldDirFired by remember { mutableStateOf(false) }

    // Skok numerem kanalu 0-9 w Live
    var digitBuffer by remember { mutableStateOf("") }

    val seekFocus = remember { FocusRequester() }
    val rootFocus = remember { FocusRequester() }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val dateTimeFmt = remember { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()) }

    LaunchedEffect(snap.isCatchupActive) {
        if (snap.isCatchupActive) {
            sawCatchupActive = true
        } else if (sawCatchupActive) {
            archiveProgramme = null
        }
    }

    val miniChannels by produceState(channelList, channelList) {
        value = if (channelList.isNotEmpty()) channelList
        else repo.loadChannelsWindow(repo.activeSources().map { it.id }, limit = 150)
    }

    val activeChannelId = snap.currentChannelId ?: channel.id
    LaunchedEffect(activeChannelId) {
        repo.getChannel(activeChannelId)?.let { channel = it }
        if (initialArchiveProgramme == null || activeChannelId != initialChannel.id && !snap.isCatchupActive && sawCatchupActive) {
            archiveProgramme = null
        }
        val now = System.currentTimeMillis()
        val activeArch = archiveProgramme
        val startBound = if (activeArch != null) {
            (activeArch.startMs - 7L * 86_400_000L)
        } else now - 6L * 3_600_000L
        val endBound = now + 8L * 3_600_000L
        val progs = repo.loadGuideRow(channel, startBound, endBound, withDescription = true)
        rowProgrammes = progs

        val anchor = activeArch ?: (progs.firstOrNull { it.isLiveAt(now) } ?: progs.firstOrNull())
        val showTiles = if (anchor != null) {
            repo.loadShowAirings(anchor, channel, now, pastDays = 7, futureDays = 0)
                .filter { it.kind != NuvioAiringKind.SOON }
                .take(12)
                .map {
                    NuvioTile(
                        channel = it.channel,
                        programme = it.programme,
                        mark = if (it.kind == NuvioAiringKind.LIVE) NuvioTileMark.LIVE else NuvioTileMark.ARCHIVE,
                        progress = if (it.kind == NuvioAiringKind.LIVE) it.programme.progressAt(now) else null,
                        series = true,
                        resolvedImageUrl = it.programme.imageUrl,
                    )
                }
        } else emptyList()
        liveRowTiles = if (showTiles.size >= 2) showTiles else repo.loadSameCategoryArchiveTiles(channel, now, limit = 12)
    }

    val nowMs = System.currentTimeMillis()
    val shownProgramme = remember(rowProgrammes, archiveProgramme, snap.playState, nowMs) {
        archiveProgramme ?: (rowProgrammes.firstOrNull { it.isLiveAt(nowMs) } ?: rowProgrammes.firstOrNull())
    }
    val nextProgramme = remember(rowProgrammes, shownProgramme, nowMs) {
        val ref = shownProgramme?.stopMs ?: nowMs
        rowProgrammes.firstOrNull { it.startMs >= ref - 60_000L && it.startMs != shownProgramme?.startMs }
    }

    val prevChannelObj by produceState<NuvioChannel?>(null, snap.previousChannelId) {
        value = snap.previousChannelId?.let { repo.getChannel(it) }
    }

    val isArchive = snap.playState == NuvioPlayState.ARCHIVE || archiveProgramme != null
    val allowZap = !isArchive || prefs.liveNoAskInArchive
    val subtitleTracks = bridge.subtitleTracks()
    val audioTracks = bridge.audioTracks()
    val noOverlayOpen = !optionsOpen && !miniGuideOpen && !remoteGuideOpen && !audioPickerOpen && !subtitlePickerOpen
    val archiveAvailability = remember(channel.id, shownProgramme?.startMs, isArchive, nowMs / 60_000L) {
        val pr = shownProgramme
        if (isArchive && pr != null) catchupDepth.availabilityFor(channel, pr, nowMs, allowInProgress = true) else null
    }
    val archiveExpiryLabel = archiveAvailability?.let { avail ->
        val minsTotal = (avail.remainingMs / 60_000L).coerceAtLeast(0L)
        val hoursTotal = minsTotal / 60L
        val days = (hoursTotal / 24L).toInt()
        val remHours = (hoursTotal % 24L).toInt()
        val remMins = (minsTotal % 60L).toInt()
        val leftStr = when {
            days > 0 -> stringResource(R.string.nuvio_player_archive_left_days, days, remHours)
            hoursTotal > 0L -> stringResource(R.string.nuvio_player_archive_left_hours, hoursTotal.toInt(), remMins)
            else -> stringResource(R.string.nuvio_player_archive_left_mins, remMins.coerceAtLeast(1))
        }
        stringResource(R.string.nuvio_player_archive_until, dateTimeFmt.format(Date(avail.expiresAtMs)), leftStr)
    }

    fun commitScrub() {
        val target = scrubTargetMs ?: return
        scrubTargetMs = null
        scrubStreak = 0
        if (isArchive) {
            bridge.seekToMs(target)
        } else {
            val sec = ((-target) / 1000L).toInt().coerceAtLeast(0)
            if (sec == 0) {
                bridge.goToLive()
            } else if (channel.catchup || snap.playState == NuvioPlayState.DELAY) {
                bridge.playTimeshiftAt(channel.id, sec)
            } else {
                val curOffMs = -((snap.timeshiftOffsetSec ?: 0) * 1000L)
                bridge.scrubLive(((target - curOffMs) / 1000L).toInt())
            }
        }
    }

    fun stepScrub(dir: Int) {
        val now = System.currentTimeMillis()
        val streak = if (now - scrubLastTickMs <= SCRUB_IDLE_COMMIT_MS) scrubStreak + 1 else 1
        scrubStreak = streak
        scrubLastTickMs = now
        val step = NuvioScrubSteps.stepMs(streak) * dir
        val minBound = if (isArchive) 0L else -(FOUR_HOURS_SEC * 1000L)
        val maxBound = if (isArchive) {
            (shownProgramme?.let { it.stopMs - it.startMs } ?: snap.durationMs).coerceAtLeast(60_000L)
        } else 0L
        val base = scrubTargetMs ?: if (isArchive) snap.positionMs.coerceAtLeast(0L) else -((snap.timeshiftOffsetSec ?: 0) * 1000L)
        scrubTargetMs = NuvioScrubSteps.heldBackTo(base + step, minBound, maxBound)
        hudVisible = true
        touchTick++
    }

    fun jumpToDigitBuffer() {
        val num = digitBuffer.toIntOrNull()
        digitBuffer = ""
        if (num == null || miniChannels.isEmpty()) return
        val target = miniChannels.firstOrNull { it.number == num }
            ?: miniChannels.getOrNull(num - 1)
            ?: return
        onPlayLive(target)
    }

    LaunchedEffect(scrubTargetMs, scrubLastTickMs) {
        if (scrubTargetMs == null) return@LaunchedEffect
        delay(SCRUB_IDLE_COMMIT_MS)
        commitScrub()
    }

    LaunchedEffect(digitBuffer) {
        if (digitBuffer.isEmpty()) return@LaunchedEffect
        delay(1100L)
        jumpToDigitBuffer()
    }

    // Oferta pomijania reklam (15 s po starcie kanalu na zywo).
    LaunchedEffect(channel.id, snap.playState) {
        if (snap.playState == NuvioPlayState.LIVE) {
            archiveOffer.watchChannel(channel, isArchivePlaying = false)
        } else {
            archiveOffer.clear()
        }
    }

    // Karta konca odcinka w archiwum (10 s odliczania).
    LaunchedEffect(snap.archiveEndedTick) {
        if (snap.archiveEndedTick <= 0 || snap.playState != NuvioPlayState.ARCHIVE) return@LaunchedEffect
        val cand = nextProgramme
        if (cand != null && cand.stopMs <= System.currentTimeMillis()) {
            endCardNext = cand
        }
    }

    // Rejestracja dostepnosci po 3 s poprawnego odtwarzania oraz zapis Wznow.
    val hasPlaybackError = snap.errorKind != NuvioErrorKind.NONE || snap.errorText != null
    LaunchedEffect(channel.id, snap.isPlaying, hasPlaybackError) {
        if (hasPlaybackError) {
            stateStore.markChannelUnavailable(channel.id)
            onPlaybackError(channel)
            hudVisible = true
            return@LaunchedEffect
        }
        if (snap.isPlaying) {
            delay(3_000L)
            stateStore.markChannelAvailable(channel.id)
        }
    }

    // Zapis programu w historii ogladania od razu po rozpoznaniu emisji na zywo
    LaunchedEffect(channel.id, shownProgramme?.startMs, snap.isPlaying) {
        val pr = shownProgramme ?: return@LaunchedEffect
        if (snap.isPlaying && snap.playState == NuvioPlayState.LIVE) {
            stateStore.recordRecent(
                NuvioRecentEntry(
                    channelId = channel.id,
                    programmeTitle = pr.title,
                    startMs = pr.startMs,
                    stopMs = pr.stopMs,
                    watchedAtMs = System.currentTimeMillis(),
                    isArchive = false,
                ),
            )
        }
    }

    // Zapis pozycji przy wyjsciu lub zmianie programu/kanalu (gwarantuje wznowienie od timestampu)
    DisposableEffect(channel.id, shownProgramme?.startMs, snap.playState) {
        val enterAtMs = System.currentTimeMillis()
        onDispose {
            val pr = shownProgramme ?: return@onDispose
            val curSnap = bridge.snapshot.value
            if (curSnap.playState == NuvioPlayState.ARCHIVE && curSnap.positionMs >= 10_000L) {
                stateStore.saveResume(
                    NuvioResumeEntry(
                        channelId = channel.id,
                        title = pr.title,
                        startMs = pr.startMs,
                        stopMs = pr.stopMs,
                        positionMs = pr.startMs + curSnap.positionMs,
                        updatedMs = System.currentTimeMillis(),
                        episodeLabel = pr.episodeLabel,
                        imageUrl = pr.imageUrl,
                    ),
                )
            } else if (curSnap.playState == NuvioPlayState.LIVE && System.currentTimeMillis() - enterAtMs >= 15_000L) {
                stateStore.saveResume(
                    NuvioResumeEntry(
                        channelId = channel.id,
                        title = pr.title,
                        startMs = pr.startMs,
                        stopMs = pr.stopMs,
                        positionMs = System.currentTimeMillis(),
                        updatedMs = System.currentTimeMillis(),
                        episodeLabel = pr.episodeLabel,
                        imageUrl = pr.imageUrl,
                    ),
                )
            }
        }
    }

    // Zapis pozycji archiwum, Live i WatchLog (co 15 s).
    LaunchedEffect(channel.id, snap.playState, snap.isPlaying) {
        if (!snap.isPlaying) return@LaunchedEffect
        if (snap.playState == NuvioPlayState.LIVE) {
            delay(LIVE_RESUME_MIN_MS)
            val pr = shownProgramme ?: return@LaunchedEffect
            val epKey = NuvioShowIdentity.episodeKey(pr.title, pr.description, pr.episodeLabel)
            val dur = (pr.stopMs - pr.startMs).coerceAtLeast(1L)
            val watched = (System.currentTimeMillis() - pr.startMs).coerceIn(0L, dur)
            stateStore.recordWatchProgress(pr.title, epKey, watched, dur)
            stateStore.saveResume(
                NuvioResumeEntry(
                    channelId = channel.id,
                    title = pr.title,
                    startMs = pr.startMs,
                    stopMs = pr.stopMs,
                    positionMs = System.currentTimeMillis(),
                    updatedMs = System.currentTimeMillis(),
                    episodeLabel = pr.episodeLabel,
                    imageUrl = pr.imageUrl,
                ),
            )
        } else if (snap.playState == NuvioPlayState.ARCHIVE) {
            while (true) {
                delay(15_000L)
                val pr = shownProgramme ?: break
                val pos = bridge.snapshot.value.positionMs.coerceAtLeast(0L)
                val dur = (pr.stopMs - pr.startMs).coerceAtLeast(1L)
                val epKey = NuvioShowIdentity.episodeKey(pr.title, pr.description, pr.episodeLabel)
                stateStore.recordWatchProgress(pr.title, epKey, pos, dur)
                stateStore.saveResume(
                    NuvioResumeEntry(
                        channelId = channel.id,
                        title = pr.title,
                        startMs = pr.startMs,
                        stopMs = pr.stopMs,
                        positionMs = pr.startMs + pos,
                        updatedMs = System.currentTimeMillis(),
                        episodeLabel = pr.episodeLabel,
                        imageUrl = pr.imageUrl,
                    ),
                )
            }
        }
    }

    // Auto-ukrywanie HUD po 5 s bezczynnosci (poza pauza, bledem, scrubem i panelami).
    LaunchedEffect(
        hudVisible,
        hudLevel,
        touchTick,
        snap.isPaused,
        hasPlaybackError,
        scrubTargetMs,
        optionsOpen,
        miniGuideOpen,
        audioPickerOpen,
        subtitlePickerOpen,
    ) {
        if (!hudVisible || hudLevel > 0 || snap.isPaused || hasPlaybackError ||
            scrubTargetMs != null || optionsOpen || miniGuideOpen || audioPickerOpen || subtitlePickerOpen
        ) {
            return@LaunchedEffect
        }
        delay(5_000L)
        hudVisible = false
    }

    LaunchedEffect(hudVisible, noOverlayOpen, hasPlaybackError, snap.playState) {
        delay(60L)
        val target = if (hudVisible && noOverlayOpen) seekFocus else rootFocus
        repeat(3) {
            if (runCatching { target.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(40L)
        }
    }

    BackHandler {
        when {
            scrubTargetMs != null -> {
                scrubTargetMs = null
                scrubStreak = 0
            }
            digitBuffer.isNotEmpty() -> digitBuffer = ""
            miniGuideOpen -> miniGuideOpen = false
            remoteGuideOpen -> remoteGuideOpen = false
            optionsOpen -> optionsOpen = false
            audioPickerOpen -> audioPickerOpen = false
            subtitlePickerOpen -> subtitlePickerOpen = false
            endCardNext != null -> endCardNext = null
            hasPlaybackError -> {
                bridge.exitPlayer()
                onExitPlayer()
            }
            hudLevel == 2 -> hudLevel = 1
            hudLevel == 1 -> {
                hudLevel = 0
                hudVisible = false
            }
            hudVisible -> {
                if (snap.isPaused && !isArchive) {
                    bridge.resumeIfPaused()
                }
                hudVisible = false
            }
            else -> {
                bridge.exitPlayer()
                onExitPlayer()
            }
        }
    }

    fun triggerLongDir(k: Key) {
        when (k) {
            Key.DirectionLeft -> {
                if (isArchive) bridge.seekToMs(0L)
                else if (channel.catchup && shownProgramme != null) onPlayArchive(channel, shownProgramme, 0L)
            }
            Key.DirectionRight -> {
                if (!isArchive) bridge.goToLive()
                else {
                    hudVisible = true
                    hudLevel = 1
                }
            }
            Key.DirectionUp -> miniGuideOpen = true
            Key.DirectionDown -> shownProgramme?.let { onOpenProgrammeDetail(channel, it) }
            else -> Unit
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                val native = ev.nativeKeyEvent
                val code = native.keyCode
                // W trybie Archiwum (gdy liveNoAskInArchive == false) blokada klawiszy zmiany kanalu.
                if (isArchive && !prefs.liveNoAskInArchive && code in ARCHIVE_BLOCKED_KEYS) {
                    return@onPreviewKeyEvent true
                }
                // Cyfry 0-9 w Live / przy wlaczonym przelaczaniu
                if (noOverlayOpen && allowZap && ev.type == KeyEventType.KeyUp && code in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9) {
                    val d = (code - android.view.KeyEvent.KEYCODE_0).toString()
                    if (digitBuffer.length < 4) digitBuffer += d
                    return@onPreviewKeyEvent true
                }
                // Okno AdSkip pod OK, gdy nakladka jest schowana i nie przewijamy.
                val offer = archiveOffer.currentOffer
                if (!hudVisible && scrubTargetMs == null && offer != null && ev.type == KeyEventType.KeyUp &&
                    (ev.key == Key.DirectionCenter || ev.key == Key.Enter)
                ) {
                    archiveOffer.clear()
                    onPlayArchive(offer.win.channel, offer.win.programme, 0L)
                    return@onPreviewKeyEvent true
                }
                // Klawisze multimedialne
                if (noOverlayOpen && ev.type == KeyEventType.KeyUp) {
                    when (ev.key) {
                        Key.MediaPlayPause -> {
                            bridge.togglePlayPause()
                            touchTick++
                            return@onPreviewKeyEvent true
                        }
                        Key.MediaPlay -> {
                            bridge.resumeIfPaused()
                            touchTick++
                            return@onPreviewKeyEvent true
                        }
                        Key.MediaPause -> {
                            if (!snap.isPaused) bridge.togglePlayPause()
                            touchTick++
                            return@onPreviewKeyEvent true
                        }
                        Key.MediaRewind -> {
                            stepScrub(-1)
                            return@onPreviewKeyEvent true
                        }
                        Key.MediaFastForward -> {
                            stepScrub(1)
                            return@onPreviewKeyEvent true
                        }
                        else -> Unit
                    }
                }
                if (code == android.view.KeyEvent.KEYCODE_INFO || code == android.view.KeyEvent.KEYCODE_GUIDE) {
                    if (ev.type == KeyEventType.KeyDown && native.repeatCount == 0) {
                        infoDownAtMs = System.currentTimeMillis()
                    } else if (ev.type == KeyEventType.KeyUp) {
                        val held = System.currentTimeMillis() - infoDownAtMs
                        if (held >= NuvioMotion.LongPress) {
                            remoteGuideOpen = true
                        } else {
                            hudVisible = true
                            hudLevel = if (hudLevel == 2) 0 else 2
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                // Natychmiastowy skok po OK w trakcie akcelerowanego przewijania lub skoku numerem
                if (noOverlayOpen && ev.type == KeyEventType.KeyUp && (ev.key == Key.DirectionCenter || ev.key == Key.Enter)) {
                    if (digitBuffer.isNotEmpty()) {
                        jumpToDigitBuffer()
                        return@onPreviewKeyEvent true
                    }
                    if (scrubTargetMs != null) {
                        commitScrub()
                        return@onPreviewKeyEvent true
                    }
                }
                // Obsluga ◄/► gdy pasek przewijania jest aktywny (zapewnia przyspieszanie krok po kroku)
                if (noOverlayOpen && (scrubTargetMs != null || !hudVisible) &&
                    (ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight)
                ) {
                    if (ev.type == KeyEventType.KeyDown) {
                        if (native.repeatCount == 0) {
                            heldDirKey = ev.key
                            heldDirDownAtMs = System.currentTimeMillis()
                            heldDirFired = false
                        } else if (!heldDirFired && !hudVisible && System.currentTimeMillis() - heldDirDownAtMs >= LONG_DIR_MS) {
                            heldDirFired = true
                            triggerLongDir(ev.key)
                        }
                        return@onPreviewKeyEvent true
                    } else if (ev.type == KeyEventType.KeyUp) {
                        val fired = heldDirFired || (!hudVisible && heldDirKey == ev.key && System.currentTimeMillis() - heldDirDownAtMs >= LONG_DIR_MS)
                        heldDirKey = null
                        heldDirFired = false
                        if (fired) {
                            triggerLongDir(ev.key)
                        } else {
                            stepScrub(if (ev.key == Key.DirectionLeft) -1 else 1)
                        }
                        return@onPreviewKeyEvent true
                    }
                }
                // Obsluga dlugiego ▲/▼ na ukrytym HUD
                if (noOverlayOpen && !hudVisible && (ev.key == Key.DirectionUp || ev.key == Key.DirectionDown)) {
                    if (ev.type == KeyEventType.KeyDown) {
                        if (native.repeatCount == 0) {
                            heldDirKey = ev.key
                            heldDirDownAtMs = System.currentTimeMillis()
                            heldDirFired = false
                        } else if (!heldDirFired && System.currentTimeMillis() - heldDirDownAtMs >= LONG_DIR_MS) {
                            heldDirFired = true
                            triggerLongDir(ev.key)
                        }
                        return@onPreviewKeyEvent true
                    } else if (ev.type == KeyEventType.KeyUp) {
                        val fired = heldDirFired || (heldDirKey == ev.key && System.currentTimeMillis() - heldDirDownAtMs >= LONG_DIR_MS)
                        heldDirKey = null
                        heldDirFired = false
                        if (fired) {
                            triggerLongDir(ev.key)
                        } else if (ev.key == Key.DirectionUp) {
                            if (allowZap) bridge.zap(-1)
                        } else {
                            if (allowZap) bridge.zap(1)
                            else {
                                hudVisible = true
                                hudLevel = 1
                            }
                        }
                        return@onPreviewKeyEvent true
                    }
                }
                if (ev.type == KeyEventType.KeyUp) {
                    touchTick++
                    when (code) {
                        android.view.KeyEvent.KEYCODE_PROG_RED -> {
                            if (subtitleTracks.isNotEmpty()) subtitlePickerOpen = true
                            return@onPreviewKeyEvent true
                        }
                        android.view.KeyEvent.KEYCODE_PROG_GREEN -> {
                            if (audioTracks.isNotEmpty()) audioPickerOpen = true
                            return@onPreviewKeyEvent true
                        }
                        android.view.KeyEvent.KEYCODE_PROG_YELLOW -> {
                            optionsOpen = true
                            return@onPreviewKeyEvent true
                        }
                        android.view.KeyEvent.KEYCODE_PROG_BLUE -> {
                            hudVisible = true
                            hudLevel = if (hudLevel == 1) 0 else 1
                            return@onPreviewKeyEvent true
                        }
                        android.view.KeyEvent.KEYCODE_LAST_CHANNEL -> {
                            if (allowZap) bridge.switchToPreviousChannel()
                            return@onPreviewKeyEvent true
                        }
                        android.view.KeyEvent.KEYCODE_CHANNEL_UP -> {
                            if (allowZap) bridge.zap(-1)
                            return@onPreviewKeyEvent true
                        }
                        android.view.KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                            if (allowZap) bridge.zap(1)
                            return@onPreviewKeyEvent true
                        }
                    }
                    if (noOverlayOpen && !hudVisible && (ev.key == Key.DirectionCenter || ev.key == Key.Enter)) {
                        hudVisible = true
                        hudLevel = 0
                        return@onPreviewKeyEvent true
                    }
                }
                if (noOverlayOpen && !hudVisible && ev.type == KeyEventType.KeyDown &&
                    (ev.key == Key.DirectionCenter || ev.key == Key.Enter)
                ) {
                    return@onPreviewKeyEvent true
                }
                false
            },
    ) {
        // Warstwa wideo (ExoPlayer Live / mpv Archive)
        bridge.PlayerSurface(Modifier.fillMaxSize())

        // PlayerLoading 1:1 (PlayerLoading.dc.html) podczas poczatkowego buforowania przed pierwsza klatka
        if (snap.isBuffering && !snap.isPlaying && !hasPlaybackError && scrubTargetMs == null && noOverlayOpen) {
            val loadTitle = shownProgramme?.title ?: channel.displayName
            val loadSub = if (isArchive && shownProgramme != null) channel.displayName else shownProgramme?.category
            NuvioPlayerLoadingOverlay(
                title = loadTitle,
                subtitle = loadSub,
                channelName = channel.displayName,
                logoUrl = channel.logoUrl,
            )
        }

        // Wskaznik wpisu numerycznego 0-9 w prawym gornym rogu
        if (digitBuffer.isNotEmpty()) {
            NuvioSurface(
                kind = NuvioSurfaceKind.Panel,
                shape = RoundedCornerShape(NuvioRadius.Radius16),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(NuvioSpacing.Space40),
            ) {
                NuvioText(
                    text = stringResource(R.string.nuvio_player_channel_jump, digitBuffer),
                    variant = NuvioTextVariant.TitleScreen,
                    modifier = Modifier.padding(horizontal = NuvioSpacing.Space20, vertical = NuvioSpacing.Space12),
                )
            }
        }

        // Oferta pomijania reklam (bez kradziezy fokusu)
        NuvioArchiveOfferCard(
            offer = archiveOffer.currentOffer,
            visible = !hudVisible && scrubTargetMs == null && noOverlayOpen,
        )

        // Karta konca odcinka (odliczanie 10 s)
        endCardNext?.let { nxt ->
            shownProgramme?.let { ended ->
                NuvioArchiveEndCard(
                    channel = channel,
                    endedProgramme = ended,
                    nextProgramme = nxt,
                    onPlayNext = { target ->
                        endCardNext = null
                        onPlayArchive(channel, target, 0L)
                    },
                    onDismiss = { endCardNext = null },
                )
            }
        }

        // Glowna nakladka odtwarzacza
        if (hudVisible && noOverlayOpen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(NuvioGradient.ScrimPlayer)
                    .padding(NuvioSpacing.Space40),
            ) {
                // Gorny pasek stanu (Na zywo / Delay / Archiwum) + parametry strumienia + zegar
                Row(
                    Modifier.fillMaxWidth().align(Alignment.TopStart),
                    horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    when {
                        isArchive -> {
                            NuvioStatusDot(NuvioCardStatus.Archive)
                            NuvioTag(stringResource(R.string.nuvio_status_archive), NuvioTagKind.Archive)
                        }
                        snap.playState == NuvioPlayState.LIVE -> {
                            NuvioStatusDot(NuvioCardStatus.Live)
                            NuvioTag(stringResource(R.string.nuvio_status_live), NuvioTagKind.Live)
                        }
                        snap.playState == NuvioPlayState.DELAY -> {
                            val mins = (snap.timeshiftOffsetSec ?: 0) / 60
                            val secs = (snap.timeshiftOffsetSec ?: 0) % 60
                            NuvioStatusDot(NuvioCardStatus.Delay)
                            NuvioTag(
                                "${stringResource(R.string.nuvio_status_delay)} -%02d:%02d".format(mins, secs),
                                NuvioTagKind.Delay,
                            )
                        }
                        else -> {
                            NuvioStatusDot(NuvioCardStatus.Archive)
                            NuvioTag(stringResource(R.string.nuvio_status_archive), NuvioTagKind.Archive)
                        }
                    }
                    val topTitle = if (isArchive && shownProgramme != null) {
                        shownProgramme.title
                    } else {
                        channel.displayName
                    }
                    NuvioText(topTitle, variant = NuvioTextVariant.TitleSection, lines = 1)
                    if (isArchive && shownProgramme != null) {
                        NuvioText(
                            text = channel.displayName,
                            variant = NuvioTextVariant.LabelSmall,
                            tone = NuvioTone.Secondary,
                            lines = 1,
                        )
                    }
                    val aCount = audioTracks.size
                    val sCount = subtitleTracks.size
                    if (aCount > 0 || sCount > 0) {
                        NuvioTag(
                            text = stringResource(R.string.nuvio_player_stream_info, "A:$aCount", "S:$sCount"),
                            kind = NuvioTagKind.Chip,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    NuvioClock()
                }

                // Dolny blok HUD
                Column(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomStart),
                    verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
                ) {
                    if (hasPlaybackError) {
                        val mappedMsg = when (snap.errorKind) {
                            NuvioErrorKind.CHANNEL -> stringResource(R.string.nuvio_err_channel)
                            NuvioErrorKind.LOST_CONNECTION -> stringResource(R.string.nuvio_err_lost_connection)
                            NuvioErrorKind.STREAM_LINK -> stringResource(R.string.nuvio_err_stream_link)
                            NuvioErrorKind.NOT_STREAMING -> stringResource(R.string.nuvio_err_not_streaming)
                            NuvioErrorKind.AUDIO_NO_VIDEO -> stringResource(R.string.nuvio_err_audio_no_video)
                            NuvioErrorKind.FILE_CORRUPT -> stringResource(R.string.nuvio_err_file_corrupt)
                            NuvioErrorKind.DECODER_BUSY -> stringResource(R.string.nuvio_err_decoder_busy)
                            NuvioErrorKind.UNKNOWN, NuvioErrorKind.NONE -> stringResource(R.string.nuvio_err_unknown)
                        }
                        NuvioSurface(kind = NuvioSurfaceKind.Panel, shape = RoundedCornerShape(NuvioRadius.Radius16)) {
                            Row(
                                Modifier.fillMaxWidth().padding(NuvioSpacing.Space16),
                                horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                NuvioText(
                                    text = "${stringResource(R.string.nuvio_player_error_title)}: $mappedMsg",
                                    variant = NuvioTextVariant.Label,
                                    modifier = Modifier.weight(1f),
                                )
                                NuvioButton(
                                    label = stringResource(R.string.nuvio_player_retry),
                                    icon = "restart",
                                    onClick = { onPlayLive(channel) },
                                )
                            }
                        }
                    }

                    // Karta podgladu akcelerowanego przewijania (krok, docelowy czas, tytul programu, podpowiedz OK/Wstecz)
                    val activeScrub = scrubTargetMs
                    if (activeScrub != null) {
                        val wallAtScrub = if (isArchive) {
                            (shownProgramme?.startMs ?: nowMs) + activeScrub
                        } else {
                            nowMs + activeScrub
                        }
                        val scrubProg = rowProgrammes.firstOrNull { wallAtScrub in it.startMs until it.stopMs } ?: shownProgramme
                        val curStepSec = NuvioScrubSteps.stepMs(scrubStreak) / 1000L
                        val deltaSec = if (isArchive) (activeScrub - snap.positionMs) / 1000L else activeScrub / 1000L
                        NuvioSurface(kind = NuvioSurfaceKind.Panel, shape = RoundedCornerShape(NuvioRadius.Radius16)) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = NuvioSpacing.Space16, vertical = NuvioSpacing.Space12),
                                horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space16),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                NuvioTag(timeFmt.format(Date(wallAtScrub)), NuvioTagKind.Delay)
                                NuvioText(
                                    text = "${scrubProg?.title ?: channel.displayName} (${if (deltaSec >= 0) "+" else ""}${deltaSec}s · krok ${curStepSec}s)",
                                    variant = NuvioTextVariant.Label,
                                    lines = 1,
                                    modifier = Modifier.weight(1f),
                                )
                                NuvioText(
                                    text = stringResource(R.string.nuvio_player_scrub_hint),
                                    variant = NuvioTextVariant.CaptionRegular,
                                    tone = NuvioTone.Secondary,
                                    lines = 1,
                                )
                            }
                        }
                    }

                    val shownPrIsMovie = shownProgramme != null &&
                        NuvioEpgCategories.isMovie(shownProgramme.title, shownProgramme.category, shownProgramme.description)
                    val playerMode = when {
                        leanbackMode -> NuvioPlayerMode.LEANBACK
                        isArchive -> NuvioPlayerMode.ARCHIVE
                        snap.playState == NuvioPlayState.DELAY -> NuvioPlayerMode.DELAY
                        else -> NuvioPlayerMode.LIVE
                    }
                    val seekColor = when {
                        scrubTargetMs != null -> p.delay
                        snap.playState == NuvioPlayState.LIVE -> p.live
                        snap.playState == NuvioPlayState.DELAY -> p.delay
                        else -> p.white
                    }
                    val seekFraction = if (scrubTargetMs != null) {
                        val t = scrubTargetMs!!
                        if (isArchive) {
                            val epgLen = (shownProgramme?.let { it.stopMs - it.startMs } ?: snap.durationMs).coerceAtLeast(1L)
                            (t.toFloat() / epgLen).coerceIn(0f, 1f)
                        } else {
                            (1f + (t.toFloat() / (FOUR_HOURS_SEC * 1000f))).coerceIn(0f, 1f)
                        }
                    } else {
                        when (snap.playState) {
                            NuvioPlayState.LIVE -> shownProgramme?.progressAt(nowMs) ?: 1f
                            NuvioPlayState.DELAY -> {
                                val off = (snap.timeshiftOffsetSec ?: 0).coerceIn(0, FOUR_HOURS_SEC)
                                1f - (off.toFloat() / FOUR_HOURS_SEC)
                            }
                            NuvioPlayState.ARCHIVE -> {
                                val epgLen = shownProgramme?.let { (it.stopMs - it.startMs).coerceAtLeast(1L) } ?: snap.durationMs.coerceAtLeast(1L)
                                (snap.positionMs.toFloat() / epgLen).coerceIn(0f, 1f)
                            }
                        }
                    }
                    val startTimeLabel = when {
                        isArchive -> formatPlayerTime(scrubTargetMs ?: snap.positionMs)
                        shownProgramme != null -> timeFmt.format(Date(shownProgramme.startMs))
                        else -> timeFmt.format(Date(nowMs))
                    }
                    val endTimeLabel = when {
                        isArchive -> formatPlayerTime(
                            shownProgramme?.let { (it.stopMs - it.startMs).coerceAtLeast(1L) } ?: snap.durationMs.coerceAtLeast(0L),
                        )
                        playerMode == NuvioPlayerMode.DELAY -> "-%02d:%02d".format(
                            (snap.timeshiftOffsetSec ?: 0) / 60,
                            (snap.timeshiftOffsetSec ?: 0) % 60,
                        )
                        shownProgramme != null -> timeFmt.format(Date(shownProgramme.stopMs))
                        else -> stringResource(R.string.nuvio_status_live)
                    }
                    val nextEpisodeTile = remember(liveRowTiles, shownProgramme?.startMs) {
                        liveRowTiles.firstOrNull { t ->
                            val pr = t.programme ?: return@firstOrNull false
                            t.mark == NuvioTileMark.ARCHIVE && pr.startMs != shownProgramme?.startMs
                        }
                    }

                    // Organizm NuvioPlayerControls (3 warianty: Live/Delay, Archive/Series, Leanback) —
                    // przyciski akcji ZAWSZE NAD paskiem postepu!
                    NuvioPlayerControls(
                        mode = playerMode,
                        seekFraction = seekFraction,
                        seekColor = seekColor,
                        seekFocused = seekFocused,
                        seekFocusRequester = seekFocus,
                        onSeekFocusChange = { seekFocused = it },
                        onSeekStep = { dir -> stepScrub(dir) },
                        onSeekOk = { if (scrubTargetMs != null) commitScrub() else bridge.togglePlayPause() },
                        startTimeText = startTimeLabel,
                        endTimeText = endTimeLabel,
                        bufferFraction = if (snap.playState == NuvioPlayState.DELAY) 1f else null,
                        headerContent = {
                            shownProgramme?.let { pr ->
                                Column(verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4)) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        NuvioText(
                                            pr.title,
                                            variant = if (leanbackMode) NuvioTextVariant.TitleSection else NuvioTextVariant.TitleScreen,
                                            lines = 1,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (!shownPrIsMovie) {
                                            pr.episodeLabel?.let { NuvioTag(it, NuvioTagKind.Chip) }
                                        }
                                        if (!leanbackMode) {
                                            if (pr.hasSubtitles) NuvioTag(stringResource(R.string.nuvio_a11y_subtitles), NuvioTagKind.Accessibility)
                                            if (pr.hasAudioDescription) NuvioTag(stringResource(R.string.nuvio_a11y_ad), NuvioTagKind.Accessibility)
                                            if (pr.hasSignLanguage) NuvioTag(stringResource(R.string.nuvio_a11y_sl), NuvioTagKind.Accessibility)
                                        }
                                        Spacer(Modifier.weight(1f))
                                        val airRange = if (isArchive) {
                                            "${dateTimeFmt.format(Date(pr.startMs))} – ${timeFmt.format(Date(pr.stopMs))}"
                                        } else {
                                            "${timeFmt.format(Date(pr.startMs))} – ${timeFmt.format(Date(pr.stopMs))}"
                                        }
                                        NuvioText(
                                            airRange,
                                            variant = NuvioTextVariant.LabelSmall,
                                            tone = NuvioTone.Secondary,
                                        )
                                    }
                                    if (!leanbackMode && archiveExpiryLabel != null) {
                                        NuvioText(
                                            text = archiveExpiryLabel,
                                            variant = NuvioTextVariant.LabelSmall,
                                            tone = NuvioTone.Secondary,
                                            lines = 1,
                                        )
                                    }
                                }
                            }
                        },
                        buttonsRow = {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                item {
                                    NuvioButton(
                                        label = stringResource(if (snap.isPaused) R.string.nuvio_player_play else R.string.nuvio_player_pause),
                                        icon = if (snap.isPaused) "play" else "pause",
                                        small = true,
                                        onClick = { bridge.togglePlayPause() },
                                    )
                                }
                                if (leanbackMode) {
                                    item {
                                        NuvioButton(
                                            label = stringResource(R.string.nuvio_player_leanback_exit),
                                            icon = "discover",
                                            kind = NuvioButtonKind.Chip,
                                            onClick = { leanbackMode = false },
                                        )
                                    }
                                    item {
                                        NuvioButton(
                                            label = stringResource(R.string.nuvio_player_info),
                                            icon = "info",
                                            kind = NuvioButtonKind.Chip,
                                            selected = hudLevel == 2,
                                            onClick = { hudLevel = if (hudLevel == 2) 0 else 2 },
                                        )
                                    }
                                } else {
                                    if (!isArchive && snap.playState == NuvioPlayState.DELAY) {
                                        item {
                                            NuvioButton(
                                                label = stringResource(R.string.nuvio_player_back_live),
                                                icon = "live",
                                                small = true,
                                                onClick = { bridge.goToLive() },
                                            )
                                        }
                                    }
                                    if (channel.catchup && shownProgramme != null) {
                                        item {
                                            NuvioButton(
                                                label = stringResource(R.string.nuvio_player_restart),
                                                icon = "restart",
                                                small = true,
                                                onClick = {
                                                    if (isArchive) bridge.seekToMs(0L)
                                                    else onPlayArchive(channel, shownProgramme, 0L)
                                                },
                                            )
                                        }
                                    }
                                    if (!isArchive && liveRowTiles.isNotEmpty()) {
                                        item {
                                            NuvioButton(
                                                label = stringResource(R.string.nuvio_player_other_airings),
                                                icon = "history",
                                                kind = NuvioButtonKind.Chip,
                                                selected = hudLevel == 1,
                                                onClick = { hudLevel = if (hudLevel == 1) 0 else 1 },
                                            )
                                        }
                                    }
                                    if (isArchive && nextEpisodeTile?.programme != null) {
                                        item {
                                            NuvioButton(
                                                label = stringResource(R.string.nuvio_player_next_ep),
                                                icon = "chevron-right",
                                                kind = NuvioButtonKind.Chip,
                                                onClick = {
                                                    onPlayArchive(nextEpisodeTile.channel, nextEpisodeTile.programme, 0L)
                                                },
                                            )
                                        }
                                    }
                                    if (allowZap && prevChannelObj != null) {
                                        item {
                                            NuvioButton(
                                                label = stringResource(R.string.nuvio_player_prev_ch, prevChannelObj!!.displayName),
                                                icon = "chevron-left",
                                                kind = NuvioButtonKind.Chip,
                                                onClick = { bridge.switchToPreviousChannel() },
                                            )
                                        }
                                    }
                                    item {
                                        val showKey = shownProgramme?.title?.let { NuvioShowIdentity.normalizeTitle(it) }.orEmpty()
                                        val isFav = if (isArchive && shownProgramme != null) {
                                            showKey.isNotEmpty() && followedShows.any { it.showKey == showKey }
                                        } else {
                                            channel.id in favIds
                                        }
                                        NuvioButton(
                                            label = stringResource(R.string.nuvio_player_fav),
                                            icon = "heart",
                                            kind = NuvioButtonKind.Chip,
                                            selected = isFav,
                                            onClick = {
                                                if (isArchive && shownProgramme != null) {
                                                    stateStore.toggleFollowShow(shownProgramme.title)
                                                } else {
                                                    bridge.toggleFavorite(channel.id)
                                                }
                                            },
                                        )
                                    }
                                    shownProgramme?.let { pr ->
                                        item {
                                            NuvioButton(
                                                label = stringResource(R.string.nuvio_prog_title),
                                                icon = "discover",
                                                kind = NuvioButtonKind.Chip,
                                                onClick = { onOpenProgrammeDetail(channel, pr) },
                                            )
                                        }
                                    }
                                    item {
                                        NuvioButton(
                                            label = stringResource(R.string.nuvio_player_info),
                                            icon = "info",
                                            kind = NuvioButtonKind.Chip,
                                            selected = hudLevel == 2,
                                            onClick = { hudLevel = if (hudLevel == 2) 1 else 2 },
                                        )
                                    }
                                    item {
                                        NuvioButton(
                                            label = stringResource(R.string.nuvio_player_leanback),
                                            icon = "tv",
                                            kind = NuvioButtonKind.Chip,
                                            onClick = { leanbackMode = true; hudLevel = 0 },
                                        )
                                    }
                                    if (subtitleTracks.isNotEmpty()) {
                                        item {
                                            NuvioButton(
                                                icon = "subtitles",
                                                kind = NuvioButtonKind.Icon,
                                                small = true,
                                                onClick = { subtitlePickerOpen = true },
                                            )
                                        }
                                    }
                                    item {
                                        NuvioButton(
                                            icon = "audio",
                                            kind = NuvioButtonKind.Icon,
                                            small = true,
                                            onClick = { audioPickerOpen = true },
                                        )
                                    }
                                    item {
                                        NuvioButton(
                                            label = stringResource(R.string.nuvio_player_more),
                                            icon = "more",
                                            kind = NuvioButtonKind.Chip,
                                            onClick = { optionsOpen = true },
                                        )
                                    }
                                }
                            }
                        },
                    )

                    // Poziom 1 (LiveRow): Nastepny program + inne odcinki tego samego programu (fallback: archiwum kategorii)
                    if (hudLevel == 1) {
                        NuvioDivider()
                        val rowTitle = if (shownProgramme?.episodeLabel != null || liveRowTiles.any { it.series }) {
                            stringResource(R.string.nuvio_player_row_episodes)
                        } else {
                            stringResource(
                                R.string.nuvio_player_row_category,
                                channel.categoryName ?: stringResource(R.string.nuvio_status_archive),
                            )
                        }
                        NuvioText(rowTitle, variant = NuvioTextVariant.TitleShelf, lines = 1)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
                            nextProgramme?.let { nxt ->
                                item(key = "on_next_${nxt.startMs}") {
                                    NuvioMediaCard(
                                        image = nxt.imageUrl,
                                        title = nxt.title,
                                        subtitle = "${stringResource(R.string.nuvio_player_on_next)} · ${timeFmt.format(Date(nxt.startMs))}",
                                        width = NuvioSize.NextW,
                                        height = NuvioSize.NextH,
                                        logoUrl = channel.logoUrl,
                                        channelFallbackLabel = channel.displayName,
                                        onClick = {
                                            if (nxt.stopMs <= System.currentTimeMillis() && channel.catchup) {
                                                onPlayArchive(channel, nxt, 0L)
                                            } else {
                                                onOpenProgrammeDetail(channel, nxt)
                                            }
                                        },
                                    )
                                }
                            }
                            itemsIndexed(liveRowTiles, key = { idx, it -> "${it.key}_$idx" }) { _, tile ->
                                val pr = tile.programme
                                NuvioMediaCard(
                                    image = tile.resolvedImageUrl ?: pr?.imageUrl,
                                    title = pr?.title ?: tile.channel.displayName,
                                    subtitle = if (pr != null) "${tile.channel.displayName} · ${timeFmt.format(Date(pr.startMs))}" else tile.channel.displayName,
                                    width = NuvioSize.NextW,
                                    height = NuvioSize.NextH,
                                    status = if (tile.mark == NuvioTileMark.LIVE) NuvioCardStatus.Live else NuvioCardStatus.Archive,
                                    logoUrl = tile.channel.logoUrl,
                                    channelFallbackLabel = tile.channel.displayName,
                                    onClick = {
                                        if (pr != null && tile.mark != NuvioTileMark.LIVE) onPlayArchive(tile.channel, pr, 0L)
                                        else onPlayLive(tile.channel)
                                    },
                                    onLongClick = {
                                        if (pr != null) onOpenProgrammeDetail(tile.channel, pr)
                                    },
                                )
                            }
                        }
                    }

                    // Poziom 2: Szczegoly EPG i informacje o programie / kanale
                    if (hudLevel >= 2 && shownProgramme != null) {
                        NuvioSurface(kind = NuvioSurfaceKind.Tray, shape = RoundedCornerShape(NuvioRadius.Radius16)) {
                            Column(
                                Modifier.fillMaxWidth().padding(NuvioSpacing.Space16),
                                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                            ) {
                                NuvioText(
                                    stringResource(R.string.nuvio_player_programme_info),
                                    variant = NuvioTextVariant.Caption,
                                    tone = NuvioTone.Tertiary,
                                    upper = true,
                                )
                                val metaLine = listOfNotNull(
                                    shownProgramme.title,
                                    shownProgramme.episodeLabel,
                                    shownProgramme.category?.takeIf { it.isNotBlank() },
                                    channel.displayName,
                                ).joinToString(" · ")
                                NuvioText(metaLine, variant = NuvioTextVariant.LabelSmall, lines = 1)
                                archiveExpiryLabel?.let {
                                    NuvioText(it, variant = NuvioTextVariant.BodySmall, tone = NuvioTone.Secondary, lines = 1)
                                }
                                shownProgramme.description?.let {
                                    NuvioText(it, variant = NuvioTextVariant.BodySmall, tone = NuvioTone.Secondary, lines = 5)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Panele nad odtwarzaczem
        if (miniGuideOpen) {
            NuvioMiniGuidePanel(
                channels = miniChannels,
                currentChannelId = channel.id,
                onSelect = { target ->
                    miniGuideOpen = false
                    onPlayLive(target)
                },
                onDismiss = { miniGuideOpen = false },
            )
        }
        if (optionsOpen) {
            NuvioChannelOptionsPanel(
                channel = channel,
                isFavorite = channel.id in favIds,
                hiddenCount = hiddenChannels.size,
                repo = repo,
                stateStore = stateStore,
                catchupDepth = catchupDepth,
                onToggleFavorite = { bridge.toggleFavorite(channel.id) },
                onPlayLive = { onPlayLive(channel) },
                onPlayArchive = { pr -> onPlayArchive(channel, pr, 0L) },
                onDismiss = { optionsOpen = false },
            )
        }
        if (audioPickerOpen) {
            NuvioTrackPickerPanel(
                title = stringResource(R.string.nuvio_player_audio),
                tracks = audioTracks,
                allowDisable = false,
                onSelect = { bridge.selectAudioTrack(it) },
                onDismiss = { audioPickerOpen = false },
            )
        }
        if (subtitlePickerOpen) {
            NuvioTrackPickerPanel(
                title = stringResource(R.string.nuvio_a11y_subtitles),
                tracks = subtitleTracks,
                allowDisable = true,
                onSelect = { bridge.selectSubtitleTrack(it) },
                onDisable = { bridge.selectSubtitleTrack(null) },
                onDismiss = { subtitlePickerOpen = false },
            )
        }
        if (remoteGuideOpen) {
            NuvioRemoteGuideOverlay(onDismiss = { remoteGuideOpen = false })
        }
    }
}

@Composable
private fun NuvioMiniGuidePanel(
    channels: List<NuvioChannel>,
    currentChannelId: Long,
    onSelect: (NuvioChannel) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = NuvioColor
    BackHandler(onBack = onDismiss)
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(50L)
        runCatching { firstFocus.requestFocus() }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(p.scrim)
            .nuvioPanelTrap(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        NuvioPanelOverlay(
            title = stringResource(R.string.nuvio_player_miniguide),
            modifier = Modifier.fillMaxHeight(),
            width = NuvioSize.PanelW,
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
            ) {
                itemsIndexed(channels, key = { idx, ch -> "${ch.id}_$idx" }) { idx, ch ->
                    val isCur = ch.id == currentChannelId
                    val hasCur = channels.any { it.id == currentChannelId }
                    NuvioListRow(
                        label = ch.displayName,
                        value = ch.number?.toString(),
                        supporting = ch.categoryName,
                        selected = isCur,
                        trailing = if (isCur) NuvioTrailing.Check else NuvioTrailing.None,
                        focusRequester = if (isCur || (!hasCur && idx == 0)) firstFocus else null,
                        onClick = { onSelect(ch) },
                    )
                }
            }
            Spacer(Modifier.height(NuvioSpacing.Space4))
        }
    }
}

@Composable
private fun NuvioRemoteGuideOverlay(onDismiss: () -> Unit) {
    val p = NuvioColor
    BackHandler(onBack = onDismiss)
    Box(
        Modifier
            .fillMaxSize()
            .background(p.scrim)
            .nuvioPanelTrap(),
        contentAlignment = Alignment.Center,
    ) {
        NuvioPanelOverlay(
            title = stringResource(R.string.nuvio_remote_title),
            width = NuvioSize.DialogW,
        ) {
            val rows = listOf(
                R.string.nuvio_remote_ok,
                R.string.nuvio_remote_long_ok,
                R.string.nuvio_remote_up_down,
                R.string.nuvio_remote_left_right,
                R.string.nuvio_remote_long_dirs,
                R.string.nuvio_remote_info,
                R.string.nuvio_remote_colors,
                R.string.nuvio_remote_back,
            )
            LazyColumn(verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8)) {
                items(rows) { resId ->
                    NuvioListRow(
                        label = stringResource(resId),
                        kind = NuvioRowKind.Setting,
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

private fun formatPlayerTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) "%d:%02d:%02d".format(Locale.ROOT, h, m, s)
    else "%02d:%02d".format(Locale.ROOT, m, s)
}

private val ARCHIVE_BLOCKED_KEYS = setOf(
    android.view.KeyEvent.KEYCODE_CHANNEL_UP,
    android.view.KeyEvent.KEYCODE_CHANNEL_DOWN,
    android.view.KeyEvent.KEYCODE_PAGE_UP,
    android.view.KeyEvent.KEYCODE_PAGE_DOWN,
    android.view.KeyEvent.KEYCODE_LAST_CHANNEL,
    android.view.KeyEvent.KEYCODE_0,
    android.view.KeyEvent.KEYCODE_1,
    android.view.KeyEvent.KEYCODE_2,
    android.view.KeyEvent.KEYCODE_3,
    android.view.KeyEvent.KEYCODE_4,
    android.view.KeyEvent.KEYCODE_5,
    android.view.KeyEvent.KEYCODE_6,
    android.view.KeyEvent.KEYCODE_7,
    android.view.KeyEvent.KEYCODE_8,
    android.view.KeyEvent.KEYCODE_9,
)
