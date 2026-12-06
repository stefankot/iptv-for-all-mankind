package pl.iptv.owntv.uinuvio.catchup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import pl.iptv.owntv.uinuvio.R
import pl.iptv.owntv.uinuvio.ds.NuvioButton
import pl.iptv.owntv.uinuvio.ds.NuvioColor
import pl.iptv.owntv.uinuvio.ds.NuvioGradient
import pl.iptv.owntv.uinuvio.ds.NuvioIcon
import pl.iptv.owntv.uinuvio.ds.NuvioMedia
import pl.iptv.owntv.uinuvio.ds.NuvioRadius
import pl.iptv.owntv.uinuvio.ds.NuvioSize
import pl.iptv.owntv.uinuvio.ds.NuvioSpacing
import pl.iptv.owntv.uinuvio.ds.NuvioSurface
import pl.iptv.owntv.uinuvio.ds.NuvioSurfaceKind
import pl.iptv.owntv.uinuvio.ds.NuvioText
import pl.iptv.owntv.uinuvio.ds.NuvioTextVariant
import pl.iptv.owntv.uinuvio.ds.NuvioTone
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioTitleNormalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Karta konca programu z archiwum (`ForgeArchiveEndCard`):
 * odlicza 10 s do kolejnego odcinka / nastepnego programu z EPG kanalu.
 */
@Composable
fun NuvioArchiveEndCard(
    channel: NuvioChannel,
    endedProgramme: NuvioProgramme,
    nextProgramme: NuvioProgramme,
    onPlayNext: (NuvioProgramme) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = NuvioColor
    val sameShow = remember(endedProgramme.title, nextProgramme.title) {
        NuvioTitleNormalizer.baseSeriesTitle(endedProgramme.title)
            .equals(NuvioTitleNormalizer.baseSeriesTitle(nextProgramme.title), ignoreCase = true)
    }
    var secondsLeft by remember(endedProgramme.startMs) { mutableIntStateOf(10) }
    val playFocus = remember { FocusRequester() }

    LaunchedEffect(endedProgramme.startMs, nextProgramme.startMs) {
        runCatching { playFocus.requestFocus() }
        while (secondsLeft > 0) {
            delay(1_000L)
            secondsLeft--
        }
        onPlayNext(nextProgramme)
    }
    BackHandler(onBack = onDismiss)

    val timeLabel = remember(nextProgramme.startMs) {
        SimpleDateFormat("EEE HH:mm", Locale("pl")).format(Date(nextProgramme.startMs))
    }
    val subLine = listOfNotNull(nextProgramme.episodeLabel, timeLabel).joinToString(" · ")

    Box(
        Modifier
            .fillMaxSize()
            .padding(NuvioSpacing.Space40),
        contentAlignment = Alignment.BottomEnd,
    ) {
        NuvioSurface(
            kind = NuvioSurfaceKind.Panel,
            shape = RoundedCornerShape(NuvioRadius.Radius16),
        ) {
            Row(
                Modifier.padding(NuvioSpacing.Space16),
                horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space16),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(NuvioSize.ChannelW, NuvioSize.ChannelH)
                        .clip(RoundedCornerShape(NuvioRadius.Radius6))
                        .background(NuvioGradient.fallbackTileBrush(nextProgramme.title)),
                    contentAlignment = Alignment.Center,
                ) {
                    NuvioMedia(
                        src = nextProgramme.imageUrl ?: channel.logoUrl,
                        alt = nextProgramme.title,
                        modifier = Modifier.fillMaxSize(),
                        fallback = {
                            NuvioText(
                                text = channel.displayName,
                                variant = NuvioTextVariant.LabelSmall,
                                tone = NuvioTone.Secondary,
                                lines = 2,
                            )
                        },
                    )
                }
                Column(
                    Modifier.width(300.dp),
                    verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                    ) {
                        NuvioIcon("play-small", size = NuvioSize.Icon20, tint = p.text70)
                        val headerText = if (sameShow) {
                            stringResource(R.string.nuvio_endcard_next_ep, secondsLeft)
                        } else {
                            stringResource(R.string.nuvio_endcard_next_prog, channel.displayName, secondsLeft)
                        }
                        NuvioText(headerText, variant = NuvioTextVariant.LabelSmall, tone = NuvioTone.Secondary, lines = 1)
                    }
                    NuvioText(nextProgramme.title, variant = NuvioTextVariant.TitleSection, lines = 2)
                    NuvioText(subLine, variant = NuvioTextVariant.BodySmall, tone = NuvioTone.Secondary, lines = 1)
                    NuvioButton(
                        onClick = { onPlayNext(nextProgramme) },
                        label = stringResource(R.string.nuvio_endcard_play),
                        icon = "play",
                        focusRequester = playFocus,
                    )
                }
            }
        }
    }
}
