package tv.own.owntv.features.nuvio

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.lang.ref.WeakReference
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pl.iptv.owntv.uinuvio.engine.KeFreeChannels
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioErrorKind
import pl.iptv.owntv.uinuvio.engine.NuvioPlaybackBridge
import pl.iptv.owntv.uinuvio.engine.NuvioPlayerSnapshot
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioRamGuard
import pl.iptv.owntv.uinuvio.engine.NuvioTrackOption
import tv.own.owntv.core.database.dao.ProfileDao
import tv.own.owntv.core.database.dao.resolveExistingProfileId
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.epg.EpgSourceStore
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.setup.SourceImporter
import tv.own.owntv.core.sync.work.EpgSyncScheduler
import tv.own.owntv.features.live.LiveViewModel
import tv.own.owntv.player.ExoPreviewSurface
import tv.own.owntv.player.MpvPlaybackEngine
import tv.own.owntv.player.MpvVideoSurface
import tv.own.owntv.player.PlaybackEngine
import tv.own.owntv.player.PlaybackFailure

/**
 * Mostek laczacy czysty interfejs `:ui-nuvio` z [LiveViewModel], [OwnTVPlayer] i [LivePreviewEngine].
 * Zapewnia scisla zasade 1 dekodera (zwalnia podglad Exo przed pelnym ekranem i na onStop).
 */
@Composable
fun rememberAppNuvioPlaybackBridge(
    liveVm: LiveViewModel,
    repo: NuvioEngineRepository,
    ramGuard: NuvioRamGuard,
    onOpenClassicSources: () -> Unit,
    onOpenClassicSettings: () -> Unit,
    onSwitchToClassicUi: () -> Unit,
): NuvioPlaybackBridge {
    val scope = rememberCoroutineScope()
    val appCtx = LocalContext.current.applicationContext
    val importer: SourceImporter = org.koin.compose.koinInject()
    val profileDao: ProfileDao = org.koin.compose.koinInject()
    val settingsRepo: SettingsRepository = org.koin.compose.koinInject()
    val epgSourceStore: EpgSourceStore = org.koin.compose.koinInject()
    val epgSyncScheduler: EpgSyncScheduler = org.koin.compose.koinInject()
    val bridge = remember(liveVm, repo, ramGuard) {
        AppNuvioPlaybackBridge(
            appContext = appCtx,
            liveVm = liveVm,
            repo = repo,
            ramGuard = ramGuard,
            importer = importer,
            profileDao = profileDao,
            settingsRepo = settingsRepo,
            epgSourceStore = epgSourceStore,
            epgSyncScheduler = epgSyncScheduler,
            scope = scope,
            onClassicSources = onOpenClassicSources,
            onClassicSettings = onOpenClassicSettings,
            onClassicUi = onSwitchToClassicUi,
        )
    }

    val liveOnExo by liveVm.liveOnExo.collectAsStateWithLifecycle()
    val previewCh by liveVm.previewChannel.collectAsStateWithLifecycle()
    val paneCh by liveVm.paneChannel.collectAsStateWithLifecycle()
    val catchupActive by liveVm.catchupActive.collectAsStateWithLifecycle()
    val timeshiftSec by liveVm.timeshiftOffsetSec.collectAsStateWithLifecycle()
    val canRewind by liveVm.canRewindLive.collectAsStateWithLifecycle()
    val prevTarget by liveVm.previousChannelTarget.collectAsStateWithLifecycle()

    val exoPlaying by liveVm.previewEngine.isPlaying.collectAsStateWithLifecycle()
    val exoBuffering by liveVm.previewEngine.buffering.collectAsStateWithLifecycle()
    val exoError by liveVm.previewEngine.error.collectAsStateWithLifecycle()

    val mpvPlaying by liveVm.player.isPlaying.collectAsStateWithLifecycle()
    val mpvBuffering by liveVm.player.buffering.collectAsStateWithLifecycle()
    val mpvError by liveVm.player.error.collectAsStateWithLifecycle()
    val mpvPos by liveVm.player.position.collectAsStateWithLifecycle()
    val mpvDur by liveVm.player.duration.collectAsStateWithLifecycle()

    var archiveTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(liveVm.player) {
        liveVm.player.archiveEnded.collect { archiveTick++ }
    }

    LaunchedEffect(
        liveOnExo,
        previewCh?.id,
        liveVm.playingChannel?.id,
        catchupActive,
        timeshiftSec,
        canRewind,
        prevTarget?.id,
        exoPlaying,
        exoBuffering,
        exoError,
        mpvPlaying,
        mpvBuffering,
        mpvError,
        mpvPos,
        mpvDur,
        archiveTick,
    ) {
        val activePlaying = if (liveOnExo) exoPlaying else mpvPlaying
        val activeBuffering = if (liveOnExo) exoBuffering else mpvBuffering
        val activeErr = if (liveOnExo) exoError else mpvError
        val curCh = liveVm.playingChannel?.id ?: paneCh?.id ?: previewCh?.id
        bridge.updateSnapshot(
            NuvioPlayerSnapshot(
                isPlaying = activePlaying,
                isPaused = !activePlaying && !activeBuffering && activeErr == null && curCh != null,
                isBuffering = activeBuffering,
                isLiveOnExo = liveOnExo,
                isCatchupActive = catchupActive,
                timeshiftOffsetSec = timeshiftSec,
                positionMs = mpvPos,
                durationMs = mpvDur,
                currentChannelId = curCh,
                previousChannelId = prevTarget?.id,
                currentProgrammeStartMs = liveVm.currentCatchupProgrammeStartMs(),
                errorKind = mapFailure(activeErr),
                errorText = null,
                archiveEndedTick = archiveTick,
                previewChannelId = paneCh?.id ?: previewCh?.id,
                canRewindLive = canRewind,
            ),
        )
    }

    return bridge
}

private class AppNuvioPlaybackBridge(
    private val appContext: android.content.Context,
    private val liveVm: LiveViewModel,
    private val repo: NuvioEngineRepository,
    private val ramGuard: NuvioRamGuard,
    private val importer: SourceImporter,
    private val profileDao: ProfileDao,
    private val settingsRepo: SettingsRepository,
    private val epgSourceStore: EpgSourceStore,
    private val epgSyncScheduler: EpgSyncScheduler,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val onClassicSources: () -> Unit,
    private val onClassicSettings: () -> Unit,
    private val onClassicUi: () -> Unit,
) : NuvioPlaybackBridge {

    private val _snapshot = MutableStateFlow(NuvioPlayerSnapshot())
    override val snapshot: StateFlow<NuvioPlayerSnapshot> = _snapshot.asStateFlow()
    override val favoriteChannelIds: StateFlow<Set<Long>> = liveVm.favoriteIds

    @Volatile
    private var fullscreenActive = false
    private var launchJob: Job? = null
    @Volatile
    private var surfaceHostRef: WeakReference<View>? = null

    init {
        ramGuard.onStopPreview = {
            if (!fullscreenActive) {
                liveVm.stopPreview()
            }
        }
    }

    fun updateSnapshot(next: NuvioPlayerSnapshot) {
        _snapshot.value = next
    }

    private fun activeEngine(): PlaybackEngine =
        if (liveVm.liveOnExo.value) liveVm.previewEngine else MpvPlaybackEngine(liveVm.player)

    override fun playLive(channelId: Long, zapChannelIds: List<Long>) {
        val alreadyPreviewing = !fullscreenActive &&
            liveVm.paneChannel.value?.id == channelId &&
            liveVm.previewEngine.state.value != tv.own.owntv.player.LivePreviewEngine.State.ERROR
        if (!fullscreenActive && !alreadyPreviewing) {
            liveVm.stopPreview()
        }
        fullscreenActive = true
        launchJob?.cancel()
        launchJob = scope.launch {
            val zapEntities = if (zapChannelIds.isEmpty()) {
                emptyList()
            } else {
                withContext(Dispatchers.IO) {
                    zapChannelIds.take(120).mapNotNull { repo.getChannelEntity(it) }
                }
            }
            liveVm.ensurePlayingByIdAsync(channelId, zapEntities)
        }
    }

    override fun playCatchup(
        channelId: Long,
        programme: NuvioProgramme,
        resolvedArchiveUrl: String?,
        startOffsetMs: Long,
    ) {
        if (!fullscreenActive) {
            liveVm.stopPreview()
        }
        fullscreenActive = true
        launchJob?.cancel()
        launchJob = scope.launch {
            val chEntity = withContext(Dispatchers.IO) { repo.getChannelEntity(channelId) } ?: return@launch
            val epgEntity = EpgProgrammeEntity(
                id = programme.id,
                sourceId = programme.sourceId,
                epgChannelId = programme.epgChannelId,
                startMs = programme.startMs,
                stopMs = programme.stopMs,
                title = programme.title,
                description = programme.description,
            )
            liveVm.playCatchupProgramme(chEntity, epgEntity, startOffsetMs)
        }
    }

    override fun playTimeshiftAt(channelId: Long, offsetSec: Int) {
        if (!fullscreenActive) {
            liveVm.stopPreview()
        }
        fullscreenActive = true
        launchJob?.cancel()
        launchJob = scope.launch {
            val chEntity = withContext(Dispatchers.IO) { repo.getChannelEntity(channelId) } ?: return@launch
            liveVm.playCatchupAt(chEntity, offsetSec)
        }
    }

    override fun scrubLive(deltaSec: Int) = liveVm.scrubLive(deltaSec)

    override fun goToLive() = liveVm.goToLive()

    override fun togglePlayPause() = activeEngine().togglePlayPause()

    override fun resumeIfPaused() {
        val engine = activeEngine()
        if (!engine.isPlaying.value && !engine.buffering.value) {
            engine.togglePlayPause()
        }
    }

    override fun seekToMs(positionMs: Long) {
        liveVm.player.seekTo(positionMs)
    }

    override fun seekBy(deltaMs: Long) {
        activeEngine().seekBy(deltaMs)
    }

    override fun stopAll() {
        launchJob?.cancel()
        launchJob = null
        fullscreenActive = false
        liveVm.stopPreview()
        liveVm.clearLiveOnExo()
        liveVm.player.stop()
    }

    override fun exitPlayer() {
        launchJob?.cancel()
        launchJob = null
        fullscreenActive = false
        liveVm.onFullscreenExited()
        liveVm.player.stop()
        liveVm.stopPreview()
    }

    override fun startPreview(channelId: Long) {
        if (fullscreenActive) return
        scope.launch {
            val entity = withContext(Dispatchers.IO) { repo.getChannelEntity(channelId) } ?: return@launch
            liveVm.playPreview(entity)
        }
    }

    override fun stopPreview() {
        // Nie zabijaj wideo po promocji do pelnego ekranu — LiveViewModel.stopPreview() wola live.stop() na obu silnikach.
        if (fullscreenActive) return
        liveVm.stopPreview()
    }

    override fun zap(delta: Int) = liveVm.zap(delta)

    override fun switchToPreviousChannel() = liveVm.previousChannel()

    override fun toggleFavorite(channelId: Long) {
        scope.launch {
            val entity = withContext(Dispatchers.IO) { repo.getChannelEntity(channelId) } ?: return@launch
            liveVm.toggleFavorite(entity)
        }
    }

    override fun openAudioTrackDialog() = Unit

    override fun openSubtitleTrackDialog() = Unit

    override fun audioTracks(): List<NuvioTrackOption> =
        activeEngine().audioTracks().map { NuvioTrackOption(it.mpvId, it.label, it.selected) }

    override fun subtitleTracks(): List<NuvioTrackOption> =
        activeEngine().textTracks().map { NuvioTrackOption(it.mpvId, it.label, it.selected) }

    override fun selectAudioTrack(id: Int) = activeEngine().selectAudio(id)

    override fun selectSubtitleTrack(id: Int?) {
        val engine = activeEngine()
        if (id == null) engine.disableSubtitles() else engine.selectSubtitle(id)
    }

    override fun openClassicSources() {
        fullscreenActive = false
        liveVm.stopPreview()
        liveVm.player.stop()
        onClassicSources()
    }

    override fun openClassicSettings() {
        fullscreenActive = false
        liveVm.stopPreview()
        liveVm.player.stop()
        onClassicSettings()
    }

    override fun switchToClassicUi() {
        fullscreenActive = false
        liveVm.stopPreview()
        liveVm.player.stop()
        onClassicUi()
    }

    override suspend fun importFreeChannels(presetId: String): Boolean = runCatching {
        val preset = KeFreeChannels.presets.firstOrNull { it.id == presetId } ?: return false
        val pid = withContext(Dispatchers.IO) {
            profileDao.resolveExistingProfileId(settingsRepo.activeProfileId.first())
        } ?: return false
        val sourceUrl = if (preset.id == KeFreeChannels.PRESET_KE_BROADCASTERS) {
            withContext(Dispatchers.IO) { KeFreeChannels.materializeBroadcastersPlaylist(appContext) }
        } else {
            preset.url
        }
        importer.useProfile(pid)
        importer.m3u(
            name = preset.defaultName,
            url = sourceUrl,
            epgUrl = preset.pairedEpgUrl,
        )
        val ok = importer.state.value is SourceImporter.ImportState.Success
        if (ok && preset.pairedEpgUrl.isNotBlank()) {
            val epg = epgSourceStore.ensure(preset.pairedEpgName, preset.pairedEpgUrl)
            settingsRepo.setEpgUseLogos(epg.id, true)
            epgSyncScheduler.enqueueSync(epg.id, KeFreeChannels.SYNC_REASON_FREE)
        }
        ok
    }.getOrDefault(false)

    override suspend fun importEpgOvhFeed(feedId: String): Boolean = runCatching {
        val preset = KeFreeChannels.epgPresets.firstOrNull { it.id == feedId } ?: return false
        val epg = epgSourceStore.ensure(preset.defaultName, preset.url)
        settingsRepo.setEpgUseLogos(epg.id, true)
        epgSyncScheduler.enqueueSync(epg.id, KeFreeChannels.SYNC_REASON_EPG_OVH)
        true
    }.getOrDefault(false)

    override suspend fun captureLastFrame480x270(): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return null
        val host = surfaceHostRef?.get() ?: return null
        val tex = findViewOfType(host, TextureView::class.java)
        if (tex != null && tex.isAvailable) {
            return withContext(Dispatchers.Main) {
                runCatching { tex.getBitmap(480, 270) }.getOrNull()
            }
        }
        val sv = findViewOfType(host, SurfaceView::class.java) ?: return null
        if (!sv.holder.surface.isValid || sv.width <= 0 || sv.height <= 0) return null
        return withTimeoutOrNull(250L) {
            withContext(Dispatchers.Main) {
                val bmp = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        PixelCopy.request(
                            sv,
                            bmp,
                            { res ->
                                if (cont.isActive) {
                                    if (res == PixelCopy.SUCCESS) cont.resume(bmp)
                                    else {
                                        bmp.recycle()
                                        cont.resume(null)
                                    }
                                }
                            },
                            Handler(Looper.getMainLooper()),
                        )
                    }.onFailure {
                        bmp.recycle()
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        }
    }

    private fun <T : View> findViewOfType(root: View, cls: Class<T>): T? {
        if (cls.isInstance(root)) return cls.cast(root)
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findViewOfType(root.getChildAt(i), cls)?.let { return it }
            }
        }
        return null
    }

    @Composable
    override fun PlayerSurface(modifier: Modifier) {
        val view = LocalView.current
        DisposableEffect(view) {
            surfaceHostRef = WeakReference(view)
            onDispose {
                if (surfaceHostRef?.get() === view) surfaceHostRef = null
            }
        }
        val liveOnExo by liveVm.liveOnExo.collectAsStateWithLifecycle()
        if (liveOnExo) {
            ExoPreviewSurface(
                engine = liveVm.previewEngine,
                modifier = modifier,
                keepAwake = true,
                autoFrameRate = true,
                useTextureView = false,
            )
        } else {
            MpvVideoSurface(
                player = liveVm.player,
                modifier = modifier,
            )
        }
    }

    @Composable
    override fun PreviewSurface(modifier: Modifier) {
        ExoPreviewSurface(
            engine = liveVm.previewEngine,
            modifier = modifier,
            keepAwake = false,
            autoFrameRate = false,
            useTextureView = true,
        )
    }
}

private fun mapFailure(failure: PlaybackFailure?): NuvioErrorKind = when (failure) {
    null -> NuvioErrorKind.NONE
    is PlaybackFailure.Channel -> NuvioErrorKind.CHANNEL
    is PlaybackFailure.LostConnection, is PlaybackFailure.NoInternet -> NuvioErrorKind.LOST_CONNECTION
    is PlaybackFailure.StreamLink, is PlaybackFailure.StreamUnavailable -> NuvioErrorKind.STREAM_LINK
    is PlaybackFailure.NotStreaming -> NuvioErrorKind.NOT_STREAMING
    is PlaybackFailure.AudioNoVideo -> NuvioErrorKind.AUDIO_NO_VIDEO
    is PlaybackFailure.FileCorrupt, is PlaybackFailure.BothEnginesExoFirst, is PlaybackFailure.BothEnginesMpvFirst -> NuvioErrorKind.FILE_CORRUPT
    is PlaybackFailure.DecoderBusy, is PlaybackFailure.DecoderExhausted -> NuvioErrorKind.DECODER_BUSY
    else -> NuvioErrorKind.UNKNOWN
}
