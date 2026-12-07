package pl.iptv.owntv.uinuvio.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import pl.iptv.owntv.uinuvio.R
import pl.iptv.owntv.uinuvio.ds.NuvioCardStatus
import pl.iptv.owntv.uinuvio.ds.NuvioColor
import pl.iptv.owntv.uinuvio.ds.NuvioGradient
import pl.iptv.owntv.uinuvio.ds.NuvioMedia
import pl.iptv.owntv.uinuvio.ds.NuvioProgress
import pl.iptv.owntv.uinuvio.ds.NuvioRadius
import pl.iptv.owntv.uinuvio.ds.NuvioSize
import pl.iptv.owntv.uinuvio.ds.NuvioSpacing
import pl.iptv.owntv.uinuvio.ds.NuvioStatusDot
import pl.iptv.owntv.uinuvio.ds.NuvioTag
import pl.iptv.owntv.uinuvio.ds.NuvioTagKind
import pl.iptv.owntv.uinuvio.ds.NuvioText
import pl.iptv.owntv.uinuvio.ds.NuvioTextVariant
import pl.iptv.owntv.uinuvio.ds.NuvioTone
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioPlaybackBridge
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Podgląd wideo w przewodniku 1:1 ze skórką Niunia (`NiuniaLivePreview.kt`):
 * w trybie głównego ekranu (TopEnd) rozlewa się do prawej górnej krawędzi ekranu
 * z podwójnym zanikaniem w lewo i w dół oraz z limitem 1 dekodera na Androidzie 11.
 */
@Composable
fun NuvioLivePreviewBox(
    channel: NuvioChannel?,
    programme: NuvioProgramme?,
    previewEnabled: Boolean,
    reducedMotion: Boolean,
    activePreviewChannelId: Long?,
    isUnavailable: Boolean,
    bridge: NuvioPlaybackBridge,
    modifier: Modifier = Modifier,
    showOverlayChrome: Boolean = false,
) {
    val shouldStream = previewEnabled && !reducedMotion && channel != null && !isUnavailable

    LaunchedEffect(channel?.id, shouldStream) {
        if (!shouldStream || channel == null) {
            bridge.stopPreview()
            return@LaunchedEffect
        }
        delay(PREVIEW_DEBOUNCE_MS)
        bridge.startPreview(channel.id)
    }

    DisposableEffect(Unit) {
        onDispose { bridge.stopPreview() }
    }

    val p = NuvioColor
    val nowMs = System.currentTimeMillis()
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    val baseModifier = if (showOverlayChrome) {
        modifier
            .size(NuvioSize.PreviewW, NuvioSize.PreviewH)
            .clip(RoundedCornerShape(NuvioRadius.Radius16))
    } else {
        modifier
    }

    Box(
        modifier = baseModifier
            .background(NuvioGradient.fallbackTileBrush(channel?.displayName ?: "Nuvio")),
    ) {
        if (shouldStream && channel != null && activePreviewChannelId == channel.id) {
            bridge.PreviewSurface(Modifier.fillMaxSize())
        } else {
            val cover = programme?.imageUrl ?: channel?.logoUrl
            val hasProgCover = !programme?.imageUrl.isNullOrBlank()
            Box(
                Modifier.fillMaxSize(),
                contentAlignment = if (hasProgCover) Alignment.Center else Alignment.Center,
            ) {
                if (!cover.isNullOrBlank()) {
                    NuvioMedia(
                        src = cover,
                        alt = channel?.displayName ?: "",
                        modifier = if (hasProgCover) Modifier.fillMaxSize()
                        else Modifier.size(144.dp, 64.dp),
                        contentScale = if (hasProgCover) ContentScale.Crop else ContentScale.Fit,
                    )
                } else {
                    NuvioText(
                        text = channel?.displayName ?: "",
                        variant = NuvioTextVariant.TitleScreen,
                        tone = NuvioTone.Secondary,
                        lines = 2,
                        modifier = Modifier.padding(NuvioSpacing.Space20),
                    )
                }
            }
        }

        if (!showOverlayChrome) {
            // Zanikanie w lewo i w dół 1:1 z NiuniaLivePreview + dolny pas maskujący subpiksele TextureView.
            Box(Modifier.matchParentSize().background(NuvioGradient.previewFadeLeft(p.bg)))
            Box(Modifier.matchParentSize().background(NuvioGradient.previewFadeBottom(p.bg)))
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(10.dp)
                    .offset(y = 4.dp)
                    .background(p.bg),
            )
            if (channel != null) {
                val (tagLabel, tagKind) = when {
                    isUnavailable -> stringResource(R.string.nuvio_status_unavailable) to NuvioTagKind.Status
                    programme != null && programme.isPastAt(nowMs) && channel.catchup ->
                        stringResource(R.string.nuvio_preview_archive_tag, channel.displayName) to NuvioTagKind.Archive
                    else ->
                        stringResource(R.string.nuvio_preview_live_tag, channel.displayName) to NuvioTagKind.Live
                }
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = NuvioSpacing.Space40, bottom = 72.dp),
                ) {
                    NuvioTag(text = tagLabel, kind = tagKind)
                }
            }
        } else {
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(NuvioGradient.ScrimPlayer)
                    .padding(NuvioSpacing.Space20),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isUnavailable) {
                        NuvioTag(stringResource(R.string.nuvio_status_unavailable), NuvioTagKind.Status)
                    } else if (programme != null && programme.isLiveAt(nowMs)) {
                        NuvioStatusDot(NuvioCardStatus.Live)
                        NuvioTag(stringResource(R.string.nuvio_status_live), NuvioTagKind.Live)
                    } else if (programme != null && programme.isPastAt(nowMs) && channel?.catchup == true) {
                        NuvioStatusDot(NuvioCardStatus.Archive)
                        NuvioTag(stringResource(R.string.nuvio_status_archive), NuvioTagKind.Archive)
                    }
                    channel?.let { ch ->
                        NuvioText(ch.displayName, variant = NuvioTextVariant.LabelSmall, tone = NuvioTone.Secondary, lines = 1)
                    }
                    if (programme != null) {
                        if (programme.hasSubtitles) NuvioTag(stringResource(R.string.nuvio_a11y_subtitles), NuvioTagKind.Accessibility)
                        if (programme.hasAudioDescription) NuvioTag(stringResource(R.string.nuvio_a11y_ad), NuvioTagKind.Accessibility)
                        if (programme.hasSignLanguage) NuvioTag(stringResource(R.string.nuvio_a11y_sl), NuvioTagKind.Accessibility)
                    }
                    Spacer(Modifier.weight(1f))
                    if (programme != null) {
                        NuvioText(
                            text = "${timeFmt.format(Date(programme.startMs))} – ${timeFmt.format(Date(programme.stopMs))}",
                            variant = NuvioTextVariant.CaptionRegular,
                            tone = NuvioTone.Secondary,
                        )
                    }
                }
                NuvioText(
                    text = programme?.title ?: channel?.displayName ?: stringResource(R.string.nuvio_guide_empty),
                    variant = NuvioTextVariant.TitleSection,
                    lines = 1,
                )
                if (programme != null && programme.isLiveAt(nowMs)) {
                    NuvioProgress(programme.progressAt(nowMs))
                }
                programme?.description?.takeIf { it.isNotBlank() }?.let { desc ->
                    NuvioText(
                        text = desc,
                        variant = NuvioTextVariant.BodySmall,
                        tone = NuvioTone.Secondary,
                        lines = 2,
                    )
                }
            }
        }
    }
}

private const val PREVIEW_DEBOUNCE_MS = 400L
