package pl.iptv.owntv.uinuvio.engine

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.StateFlow

enum class NuvioErrorKind {
    NONE,
    CHANNEL,
    LOST_CONNECTION,
    STREAM_LINK,
    NOT_STREAMING,
    AUDIO_NO_VIDEO,
    FILE_CORRUPT,
    DECODER_BUSY,
    UNKNOWN,
}

@Immutable
data class NuvioPlayerSnapshot(
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val isBuffering: Boolean = false,
    val isLiveOnExo: Boolean = false,
    val isCatchupActive: Boolean = false,
    val timeshiftOffsetSec: Int? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val currentChannelId: Long? = null,
    val previousChannelId: Long? = null,
    val currentProgrammeStartMs: Long? = null,
    val errorKind: NuvioErrorKind = NuvioErrorKind.NONE,
    val errorText: String? = null,
    val archiveEndedTick: Int = 0,
    val previewChannelId: Long? = null,
    val canRewindLive: Boolean = false,
) {
    val playState: NuvioPlayState
        get() = when {
            isCatchupActive -> NuvioPlayState.ARCHIVE
            timeshiftOffsetSec != null && timeshiftOffsetSec > 0 -> NuvioPlayState.DELAY
            else -> NuvioPlayState.LIVE
        }
}

@Immutable
data class NuvioTrackOption(
    val id: Int,
    val label: String,
    val selected: Boolean = false,
)

/** Czysty kontrakt mostka VOD (zero zaleznosci od Stremio/NuvioFork). */
interface NuvioVodMatcher {
    suspend fun resolveVodMatch(programme: NuvioProgramme): VodMatch?
}

class NoOpVodMatcher : NuvioVodMatcher {
    override suspend fun resolveVodMatch(programme: NuvioProgramme): VodMatch? = null
}

/** Mostek sterujacy natywnym odtwarzaczem OwnTV (ExoPlayer Live + mpv VOD/Catch-up). */
interface NuvioPlaybackBridge {
    val snapshot: StateFlow<NuvioPlayerSnapshot>
    val favoriteChannelIds: StateFlow<Set<Long>>

    fun playLive(channelId: Long, zapChannelIds: List<Long> = emptyList())
    fun playCatchup(
        channelId: Long,
        programme: NuvioProgramme,
        resolvedArchiveUrl: String? = null,
        startOffsetMs: Long = 0L,
    )
    fun playTimeshiftAt(channelId: Long, offsetSec: Int)
    fun scrubLive(deltaSec: Int)
    fun goToLive()
    fun togglePlayPause()
    fun resumeIfPaused()
    fun seekToMs(positionMs: Long)
    fun seekBy(deltaMs: Long)
    fun stopAll()
    fun exitPlayer()
    fun startPreview(channelId: Long)
    fun stopPreview()
    fun zap(delta: Int)
    fun switchToPreviousChannel()
    fun toggleFavorite(channelId: Long)
    fun openAudioTrackDialog()
    fun openSubtitleTrackDialog()
    fun audioTracks(): List<NuvioTrackOption> = emptyList()
    fun subtitleTracks(): List<NuvioTrackOption> = emptyList()
    fun selectAudioTrack(id: Int) {}
    fun selectSubtitleTrack(id: Int?) {}
    fun openClassicSources()
    fun openClassicSettings()
    fun switchToClassicUi()
    suspend fun importFreeChannels(presetId: String): Boolean = false
    suspend fun importEpgOvhFeed(feedId: String): Boolean = false
    suspend fun captureLastFrame480x270(): android.graphics.Bitmap? = null

    @Composable
    fun PlayerSurface(modifier: Modifier)

    @Composable
    fun PreviewSurface(modifier: Modifier)
}
