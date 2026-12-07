package pl.iptv.owntv.uinuvio.adskip

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import pl.iptv.owntv.uinuvio.R
import pl.iptv.owntv.uinuvio.ds.NuvioColor
import pl.iptv.owntv.uinuvio.ds.NuvioIcon
import pl.iptv.owntv.uinuvio.ds.NuvioRadius
import pl.iptv.owntv.uinuvio.ds.NuvioSize
import pl.iptv.owntv.uinuvio.ds.NuvioSpacing
import pl.iptv.owntv.uinuvio.ds.NuvioSurface
import pl.iptv.owntv.uinuvio.ds.NuvioSurfaceKind
import pl.iptv.owntv.uinuvio.ds.NuvioTag
import pl.iptv.owntv.uinuvio.ds.NuvioTagKind
import pl.iptv.owntv.uinuvio.ds.NuvioText
import pl.iptv.owntv.uinuvio.ds.NuvioTextVariant
import pl.iptv.owntv.uinuvio.ds.NuvioTone
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Nakładka AdSkip w dolnym lewym rogu odtwarzacza (bez kradzieży fokusu — wywołanie krótkim OK).
 * Wzorzec zgodny z `SkipIntroButton` oraz `NuvioArchiveOfferCard`.
 */
@Composable
fun NuvioAdSkipOverlay(
    state: AdSkipUiState,
    visible: Boolean,
) {
    if (!visible) return
    val p = NuvioColor
    when (state) {
        is AdSkipUiState.OfferSkip -> {
            val title = if (state.isBeforeEpg) {
                stringResource(R.string.live_tv_adskip_from_start)
            } else {
                stringResource(R.string.live_tv_adskip_skip)
            }
            val sec = abs(state.targetMs / 1000.0).roundToInt()
            val sub = if (state.isBeforeEpg) {
                stringResource(R.string.live_tv_adskip_offset_before, sec)
            } else {
                stringResource(R.string.live_tv_adskip_offset_after, sec)
            }
            val iconName = if (state.isBeforeEpg) "chevron-left" else "chevron-right"
            AdSkipPill(
                icon = iconName,
                title = title,
                subtitle = sub,
                actionBadge = stringResource(R.string.nuvio_adskip_ok),
                p = p,
            )
        }
        is AdSkipUiState.UndoBanner -> {
            AdSkipPill(
                icon = "restart",
                title = stringResource(R.string.live_tv_adskip_skipped),
                subtitle = stringResource(R.string.live_tv_adskip_undo),
                actionBadge = "${stringResource(R.string.live_tv_adskip_undo)} · ${stringResource(R.string.nuvio_adskip_ok)}",
                p = p,
            )
        }
        AdSkipUiState.Idle, AdSkipUiState.Detecting -> Unit
    }
}

@Composable
private fun AdSkipPill(
    icon: String,
    title: String,
    subtitle: String,
    actionBadge: String,
    p: pl.iptv.owntv.uinuvio.ds.NuvioPalette,
) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(start = NuvioSpacing.Space40, bottom = NuvioSpacing.Space40),
        contentAlignment = Alignment.BottomStart,
    ) {
        NuvioSurface(
            kind = NuvioSurfaceKind.Panel,
            shape = RoundedCornerShape(NuvioRadius.Radius16),
        ) {
            Row(
                Modifier.padding(horizontal = NuvioSpacing.Space16, vertical = NuvioSpacing.Space12),
                horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(p.fill24)
                        .padding(NuvioSpacing.Space8),
                ) {
                    NuvioIcon(icon, size = NuvioSize.Icon20, tint = p.text)
                }
                Column(verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4)) {
                    NuvioText(title, variant = NuvioTextVariant.Label, lines = 1)
                    NuvioText(
                        subtitle,
                        variant = NuvioTextVariant.CaptionRegular,
                        tone = NuvioTone.Secondary,
                        lines = 1,
                    )
                }
                NuvioTag(actionBadge, NuvioTagKind.BadgeStrong)
            }
        }
    }
}
