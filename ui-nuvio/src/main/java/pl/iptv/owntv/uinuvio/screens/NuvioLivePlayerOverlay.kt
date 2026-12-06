package pl.iptv.owntv.uinuvio.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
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
import pl.iptv.owntv.uinuvio.ds.NuvioRadius
import pl.iptv.owntv.uinuvio.ds.NuvioRowKind
import pl.iptv.owntv.uinuvio.ds.NuvioSeekBar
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
import pl.iptv.owntv.uinuvio.ds.nuvioOk
import pl.iptv.owntv.uinuvio.ds.nuvioPanelTrap
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioErrorKind
import pl.iptv.owntv.uinuvio.engine.NuvioMyListEntry
import pl.iptv.owntv.uinuvio.engine.NuvioPlayState
import pl.iptv.owntv.uinuvio.engine.NuvioPlaybackBridge
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioResumeEntry
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import pl.iptv.owntv.uinuvio.engine.NuvioTile
import pl.iptv.owntv.uinuvio.engine.NuvioTitleNormalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val FOUR_HOURS_SEC = 4 * 3600
private const val LIVE_RESUME_MIN_MS = 180_000L

@Composable
fun NuvioLivePlayerOverlay(
    initialChannel: NuvioChannel,
    initialArchiveProgramme: NuvioProgramme?,
    repo: NuvioEngineRepository,
    stateStore: NuvioStateStore,
    bridge: NuvioPlaybackBridge,
    catchupDepth: NuvioCatchupDepth,
    archiveOffer: NuvioArchiveOffer,
    onPlayLive: (NuvioChannel) -> Unit,
    onPlayArchive: (NuvioChannel, NuvioProgramme, Long) -> Unit,
    onExitPlayer: () -> Unit,
) {
    val p = NuvioColor
    val snap by bridge.snapshot.collectAsStateWithLifecycle()
    val favIds by bridge.favoriteChannelIds.collectAsStateWithLifecycle()
    val hiddenChannels by stateStore.hiddenChannelIds.collectAsStateWithLifecycle()

    var channel by remember(initialChannel.id, snap.currentChannelId) { mutableStateOf(initialChannel) }
    var archiveProgramme by remember(initialArchiveProgramme) { mutableStateOf(initialArchiveProgramme) }
    var rowProgrammes by remember { mutableStateOf<List<NuvioProgramme>>(emptyList()) }
    var liveRowTiles by remember { mutableStateOf<List<NuvioTile>>(emptyList()) }
    var hudVisible by remember { mutableStateOf(true) }
    var hudLevel by remember { mutableIntStateOf(0) } // 0=HUD, 1=LiveRow, 2=Details
    var optionsOpen by remember { mutableStateOf(false) }
    var remoteGuideOpen by remember { mutableStateOf(false) }
    var audioPickerOpen by remember { mutableStateOf(false) }
    var subtitlePickerOpen by remember { mutableStateOf(false) }
    var seekFocused by remember { mutableStateOf(false) }
    var infoDownAtMs by remember { mutableLongStateOf(0L) }
    var touchTick by remember { mutableIntStateOf(0) }
    var endCardNext by remember { mutableStateOf<NuvioProgramme?>(null) }

    val seekFocus = remember { FocusRequester() }
    val rootFocus = remember { FocusRequester() }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    val activeChannelId = snap.currentChannelId ?: channel.id
    LaunchedEffect(activeChannelId) {
        repo.getChannel(activeChannelId)?.let { channel = it }
        val now = System.currentTimeMillis()
        val startBound = if (snap.playState == NuvioPlayState.ARCHIVE && archiveProgramme != null) {
            (archiveProgramme!!.startMs - 24L * 3_600_000L)
        } else now - 6L * 3_600_000L
        val endBound = now + 8L * 3_600_000L
        val progs = repo.loadGuideRow(channel, startBound, endBound, withDescription = true)
        rowProgrammes = progs
        liveRowTiles = repo.loadSameCategoryArchiveTiles(channel, now, limit = 12)
        if (!snap.isCatchupActive) {
            archiveProgramme = null
        }
    }

    val nowMs = System.currentTimeMillis()
    val shownProgramme = remember(rowProgrammes, archiveProgramme, snap.playState, nowMs) {
        if (snap.playState == NuvioPlayState.ARCHIVE && archiveProgramme != null) {
            archiveProgramme
        } else {
            rowProgrammes.firstOrNull { it.isLiveAt(nowMs) } ?: rowProgrammes.firstOrNull()
        }
    }
    val nextProgramme = remember(rowProgrammes, shownProgramme, nowMs) {
        val ref = shownProgramme?.stopMs ?: nowMs
        rowProgrammes.firstOrNull { it.startMs >= ref - 60_000L && it.startMs != shownProgramme?.startMs }
    }

    val prevChannelObj by androidx.compose.runtime.produceState<NuvioChannel?>(null, snap.previousChannelId) {
        value = snap.previousChannelId?.let { repo.getChannel(it) }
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
            hudVisible = true
            return@LaunchedEffect
        }
        if (snap.isPlaying) {
            delay(3_000L)
            stateStore.markChannelAvailable(channel.id)
        }
    }

    // Zapis pozycji archiwum i postepu na zywo (po >= 3 minutach ogladania).
    LaunchedEffect(channel.id, snap.playState, snap.isPlaying) {
        if (!snap.isPlaying) return@LaunchedEffect
        if (snap.playState == NuvioPlayState.LIVE) {
            delay(LIVE_RESUME_MIN_MS)
            val pr = shownProgramme ?: return@LaunchedEffect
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
                val absPos = pr.startMs + bridge.snapshot.value.positionMs.coerceAtLeast(0L)
                stateStore.saveResume(
                    NuvioResumeEntry(
                        channelId = channel.id,
                        title = pr.title,
                        startMs = pr.startMs,
                        stopMs = pr.stopMs,
                        positionMs = absPos,
                        updatedMs = System.currentTimeMillis(),
                        episodeLabel = pr.episodeLabel,
                        imageUrl = pr.imageUrl,
                    ),
                )
            }
        }
    }

    // Auto-ukrywanie HUD po 5 s bezczynnosci (poza trybem pauzy, bledu i panelami).
    LaunchedEffect(hudVisible, hudLevel, touchTick, snap.isPaused, hasPlaybackError, optionsOpen, audioPickerOpen, subtitlePickerOpen) {
        if (!hudVisible || hudLevel > 0 || snap.isPaused || hasPlaybackError || optionsOpen || audioPickerOpen || subtitlePickerOpen) {
            return@LaunchedEffect
        }
        delay(5_000L)
        hudVisible = false
    }

    // Fokus poczatkowy w odtwarzaczu: w trybie Archiwum od razu na pasku postepu.
    LaunchedEffect(hudVisible, snap.playState) {
        delay(60L)
        if (hudVisible) {
            runCatching { seekFocus.requestFocus() }
        } else {
            runCatching { rootFocus.requestFocus() }
        }
    }

    BackHandler {
        when {
            remoteGuideOpen -> remoteGuideOpen = false
            optionsOpen -> optionsOpen = false
            audioPickerOpen -> audioPickerOpen = false
            subtitlePickerOpen -> subtitlePickerOpen = false
            endCardNext != null -> endCardNext = null
            hudLevel == 2 -> hudLevel = 1
            hudLevel == 1 -> {
                hudLevel = 0
                hudVisible = false
            }
            hudVisible -> {
                if (snap.isPaused && snap.playState != NuvioPlayState.ARCHIVE) {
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

    val isArchive = snap.playState == NuvioPlayState.ARCHIVE

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(rootFocus)
            .onPreviewKeyEvent { ev ->
                val native = ev.nativeKeyEvent
                val code = native.keyCode
                // W trybie Archiwum twarda blokada klawiszy zmiany kanalu (CH+/-, PAGE+/-, LAST_CHANNEL, 0-9).
                if (isArchive && code in ARCHIVE_BLOCKED_KEYS) {
                    return@onPreviewKeyEvent true
                }
                // Okno AdSkip pod OK, gdy nakladka jest schowana.
                val offer = archiveOffer.currentOffer
                if (!hudVisible && offer != null && ev.type == KeyEventType.KeyUp && (ev.key == Key.DirectionCenter || ev.key == Key.Enter)) {
                    archiveOffer.clear()
                    onPlayArchive(offer.win.channel, offer.win.programme, 0L)
                    return@onPreviewKeyEvent true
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
                if (ev.type == KeyEventType.KeyUp) {
                    touchTick++
                    when (code) {
                        android.view.KeyEvent.KEYCODE_PROG_RED -> {
                            subtitlePickerOpen = true
                            return@onPreviewKeyEvent true
                        }
                        android.view.KeyEvent.KEYCODE_PROG_GREEN -> {
                            audioPickerOpen = true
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
                            bridge.switchToPreviousChannel()
                            return@onPreviewKeyEvent true
                        }
                        android.view.KeyEvent.KEYCODE_CHANNEL_UP -> {
                            bridge.zap(-1)
                            return@onPreviewKeyEvent true
                        }
                        android.view.KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                            bridge.zap(1)
                            return@onPreviewKeyEvent true
                        }
                    }
                    if (!hudVisible) {
                        when (ev.key) {
                            Key.DirectionCenter, Key.Enter -> {
                                hudVisible = true
                                hudLevel = 0
                                return@onPreviewKeyEvent true
                            }
                            Key.DirectionUp -> {
                                if (!isArchive) bridge.zap(-1)
                                return@onPreviewKeyEvent true
                            }
                            Key.DirectionDown -> {
                                if (!isArchive) bridge.zap(1)
                                else {
                                    hudVisible = true
                                    hudLevel = 1
                                }
                                return@onPreviewKeyEvent true
                            }
                            Key.DirectionLeft -> {
                                hudVisible = true
                                if (isArchive) bridge.seekBy(-15_000L) else bridge.scrubLive(-30)
                                return@onPreviewKeyEvent true
                            }
                            Key.DirectionRight -> {
                                hudVisible = true
                                if (isArchive) bridge.seekBy(15_000L) else bridge.scrubLive(30)
                                return@onPreviewKeyEvent true
                            }
                            else -> Unit
                        }
                    }
                }
                false
            },
    ) {
        // Warstwa wideo (ExoPlayer Live / mpv Archive)
        bridge.PlayerSurface(Modifier.fillMaxSize())

        // Oferta pomijania reklam (bez kradziezy fokusu)
        NuvioArchiveOfferCard(
            offer = archiveOffer.currentOffer,
            visible = !hudVisible && !optionsOpen && !remoteGuideOpen,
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

        // Glowna nakladka odtwarzacza (gradienty i plaskie powierzchnie — zakaz rozmycia na zywo nad wideo)
        if (hudVisible && !optionsOpen && !remoteGuideOpen && !audioPickerOpen && !subtitlePickerOpen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(NuvioGradient.ScrimPlayer)
                    .padding(NuvioSpacing.Space40),
            ) {
                // Gorny pasek stanu (Na zywo / Delay / Archiwum) + zegar
                Row(
                    Modifier.fillMaxWidth().align(Alignment.TopStart),
                    horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    when (snap.playState) {
                        NuvioPlayState.LIVE -> {
                            NuvioStatusDot(NuvioCardStatus.Live)
                            NuvioTag(stringResource(R.string.nuvio_status_live), NuvioTagKind.Live)
                        }
                        NuvioPlayState.DELAY -> {
                            val mins = (snap.timeshiftOffsetSec ?: 0) / 60
                            val secs = (snap.timeshiftOffsetSec ?: 0) % 60
                            NuvioStatusDot(NuvioCardStatus.Delay)
                            NuvioTag(
                                "${stringResource(R.string.nuvio_status_delay)} -%02d:%02d".format(mins, secs),
                                NuvioTagKind.Delay,
                            )
                        }
                        NuvioPlayState.ARCHIVE -> {
                            NuvioStatusDot(NuvioCardStatus.Archive)
                            NuvioTag(stringResource(R.string.nuvio_status_archive), NuvioTagKind.Archive)
                        }
                    }
                    NuvioText(channel.displayName, variant = NuvioTextVariant.TitleSection, lines = 1)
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

                    shownProgramme?.let { pr ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            NuvioText(pr.title, variant = NuvioTextVariant.TitleScreen, lines = 1, modifier = Modifier.weight(1f, fill = false))
                            if (pr.hasSubtitles) NuvioTag(stringResource(R.string.nuvio_a11y_subtitles), NuvioTagKind.Accessibility)
                            if (pr.hasAudioDescription) NuvioTag(stringResource(R.string.nuvio_a11y_ad), NuvioTagKind.Accessibility)
                            if (pr.hasSignLanguage) NuvioTag(stringResource(R.string.nuvio_a11y_sl), NuvioTagKind.Accessibility)
                            Spacer(Modifier.weight(1f))
                            NuvioText(
                                "${timeFmt.format(Date(pr.startMs))} – ${timeFmt.format(Date(pr.stopMs))}",
                                variant = NuvioTextVariant.LabelSmall,
                                tone = NuvioTone.Secondary,
                            )
                        }
                    }

                    // Pasek postepu: w Archiwum dlugosc z EPG, w Delay/Live 4-godzinny bufor do LIVE
                    val seekColor = when (snap.playState) {
                        NuvioPlayState.LIVE -> p.live
                        NuvioPlayState.DELAY -> p.delay
                        NuvioPlayState.ARCHIVE -> p.white
                    }
                    val seekFraction = when (snap.playState) {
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

                    Box(
                        Modifier
                            .fillMaxWidth()
                            .focusRequester(seekFocus)
                            .onFocusChanged { seekFocused = it.isFocused }
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown) {
                                    when (ev.key) {
                                        Key.DirectionLeft -> {
                                            if (isArchive) bridge.seekBy(-15_000L) else bridge.scrubLive(-30)
                                            return@onPreviewKeyEvent true
                                        }
                                        Key.DirectionRight -> {
                                            if (isArchive) bridge.seekBy(15_000L) else bridge.scrubLive(30)
                                            return@onPreviewKeyEvent true
                                        }
                                        else -> Unit
                                    }
                                }
                                false
                            }
                            .nuvioOk(onFocus = { seekFocused = it }) {
                                bridge.togglePlayPause()
                            },
                    ) {
                        NuvioSeekBar(
                            fraction = seekFraction,
                            color = seekColor,
                            focused = seekFocused,
                            bufferFraction = if (snap.playState == NuvioPlayState.DELAY) 1f else null,
                        )
                    }

                    // Rzad przyciskow sterujacych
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
                        // Ukrycie przelacznika kanalow w trybie Archiwum
                        if (!isArchive && prevChannelObj != null) {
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
                            val isFav = channel.id in favIds
                            NuvioButton(
                                label = stringResource(R.string.nuvio_player_fav),
                                icon = "heart",
                                kind = NuvioButtonKind.Chip,
                                selected = isFav,
                                onClick = { bridge.toggleFavorite(channel.id) },
                            )
                        }
                        shownProgramme?.let { pr ->
                            item {
                                val myKey = "${channel.id}|${pr.startMs}|${pr.title}"
                                var inList by remember(myKey) { mutableStateOf(stateStore.isInMyList(myKey)) }
                                NuvioButton(
                                    label = stringResource(if (inList) R.string.nuvio_player_mylist_added else R.string.nuvio_player_mylist_add),
                                    icon = if (inList) "check" else "plus",
                                    kind = NuvioButtonKind.Chip,
                                    selected = inList,
                                    onClick = {
                                        inList = stateStore.toggleMyList(
                                            NuvioMyListEntry(
                                                key = myKey,
                                                title = pr.title,
                                                channelId = channel.id,
                                                channelName = channel.displayName,
                                                epgChannelId = channel.epgChannelId,
                                                startMs = pr.startMs,
                                                stopMs = pr.stopMs,
                                                addedAtMs = System.currentTimeMillis(),
                                                episodeLabel = pr.episodeLabel,
                                            ),
                                        )
                                    },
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
                                icon = "subtitles",
                                kind = NuvioButtonKind.Icon,
                                small = true,
                                onClick = { subtitlePickerOpen = true },
                            )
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

                    // Poziom 1 (LiveRow): Nastepny program + inne odcinki lub archiwum tej samej kategorii
                    if (hudLevel >= 1) {
                        NuvioDivider()
                        val rowTitle = if (shownProgramme?.episodeLabel != null) {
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
                                                hudLevel = 2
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
                                    subtitle = tile.channel.displayName,
                                    width = NuvioSize.NextW,
                                    height = NuvioSize.NextH,
                                    status = NuvioCardStatus.Archive,
                                    logoUrl = tile.channel.logoUrl,
                                    channelFallbackLabel = tile.channel.displayName,
                                    onClick = {
                                        if (pr != null) onPlayArchive(tile.channel, pr, 0L)
                                        else onPlayLive(tile.channel)
                                    },
                                )
                            }
                        }
                    }

                    // Poziom 2: Szczegoly EPG i informacje o kanale
                    if (hudLevel >= 2 && shownProgramme != null) {
                        NuvioSurface(kind = NuvioSurfaceKind.Tray, shape = RoundedCornerShape(NuvioRadius.Radius16)) {
                            Column(
                                Modifier.fillMaxWidth().padding(NuvioSpacing.Space16),
                                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                            ) {
                                NuvioText(
                                    stringResource(R.string.nuvio_player_details_info),
                                    variant = NuvioTextVariant.Caption,
                                    tone = NuvioTone.Tertiary,
                                    upper = true,
                                )
                                shownProgramme.description?.let {
                                    NuvioText(it, variant = NuvioTextVariant.BodySmall, tone = NuvioTone.Secondary, lines = 3)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Panele nad odtwarzaczem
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
                title = stringResource(R.string.nuvio_remote_colors),
                tracks = bridge.audioTracks(),
                allowDisable = false,
                onSelect = { bridge.selectAudioTrack(it) },
                onDismiss = { audioPickerOpen = false },
            )
        }
        if (subtitlePickerOpen) {
            NuvioTrackPickerPanel(
                title = stringResource(R.string.nuvio_a11y_subtitles),
                tracks = bridge.subtitleTracks(),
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
