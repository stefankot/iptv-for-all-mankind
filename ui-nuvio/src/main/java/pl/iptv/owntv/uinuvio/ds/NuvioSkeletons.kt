package pl.iptv.owntv.uinuvio.ds

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/** Lekki shimmer liniowy zgodny z `.n-ind--shimmer` (bez alokacji warstw GPU na TV 2 GB RAM). */
@Composable
fun rememberNuvioShimmerBrush(): Brush {
    val p = NuvioColor
    val transition = rememberInfiniteTransition(label = "nuvioShimmer")
    val shift by transition.animateFloat(
        initialValue = -320f,
        targetValue = 960f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "nuvioShimmerX",
    )
    return Brush.linearGradient(
        colors = listOf(p.surface, p.fill24, p.surface),
        start = Offset(shift - 220f, 0f),
        end = Offset(shift + 220f, 120f),
    )
}

@Composable
fun NuvioSkeletonBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(NuvioRadius.Radius16),
    brush: Brush = rememberNuvioShimmerBrush(),
) {
    Box(
        modifier
            .clip(shape)
            .background(brush),
    )
}

@Composable
fun NuvioGuideSkeleton(modifier: Modifier = Modifier) {
    val brush = rememberNuvioShimmerBrush()
    Column(
        modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
    ) {
        // Szyna kart w paśmie górnym (stała wysokość 216 dp)
        Column(
            Modifier.fillMaxWidth().height(NuvioSize.TopBandH),
            verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
        ) {
            NuvioSkeletonBox(Modifier.width(140.dp).height(24.dp), RoundedCornerShape(NuvioRadius.Radius6), brush)
            Row(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
                repeat(5) {
                    NuvioSkeletonBox(Modifier.size(NuvioSize.LandscapeW, NuvioSize.LandscapeH), brush = brush)
                }
            }
        }
        // Pasek chipów kategorii EPG
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8)) {
            repeat(6) { idx ->
                NuvioSkeletonBox(
                    Modifier.width(if (idx < 2) 96.dp else 112.dp).height(NuvioSize.H36),
                    CircleShape,
                    brush,
                )
            }
        }
        // Siatka EPG
        Column(verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8)) {
            NuvioSkeletonBox(Modifier.fillMaxWidth().height(20.dp), RoundedCornerShape(NuvioRadius.Radius6), brush)
            repeat(5) {
                Row(
                    Modifier.fillMaxWidth().height(NuvioSize.EpgRowH),
                    horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NuvioSkeletonBox(Modifier.width(NuvioSize.EpgChannelCol).height(NuvioSize.EpgCellH), brush = brush)
                    NuvioSkeletonBox(Modifier.weight(1.4f).height(NuvioSize.EpgCellH), brush = brush)
                    NuvioSkeletonBox(Modifier.weight(1.1f).height(NuvioSize.EpgCellH), brush = brush)
                    NuvioSkeletonBox(Modifier.weight(1f).height(NuvioSize.EpgCellH), brush = brush)
                }
            }
        }
    }
}

@Composable
fun NuvioDiscoverSkeleton(modifier: Modifier = Modifier) {
    val brush = rememberNuvioShimmerBrush()
    Column(
        modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space16),
    ) {
        // Warstwa Hero
        Column(
            Modifier.fillMaxWidth().height(176.dp).padding(vertical = NuvioSpacing.Space8),
            verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
        ) {
            NuvioSkeletonBox(Modifier.width(340.dp).height(34.dp), RoundedCornerShape(NuvioRadius.Radius6), brush)
            NuvioSkeletonBox(Modifier.width(240.dp).height(20.dp), RoundedCornerShape(NuvioRadius.Radius6), brush)
            NuvioSkeletonBox(Modifier.width(480.dp).height(44.dp), RoundedCornerShape(NuvioRadius.Radius6), brush)
        }
        // Pasek filtrów
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8)) {
            repeat(6) {
                NuvioSkeletonBox(Modifier.width(108.dp).height(NuvioSize.H36), CircleShape, brush)
            }
        }
        // Siatka plakatów 6-kolumnowa
        Column(verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
            NuvioSkeletonBox(Modifier.width(260.dp).height(22.dp), RoundedCornerShape(NuvioRadius.Radius6), brush)
            Row(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
                repeat(6) {
                    NuvioSkeletonBox(Modifier.size(NuvioSize.PosterW, NuvioSize.PosterH), brush = brush)
                }
            }
        }
    }
}

@Composable
fun NuvioProgrammeDetailSkeleton(modifier: Modifier = Modifier) {
    val brush = rememberNuvioShimmerBrush()
    Column(
        modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space16),
    ) {
        Spacer(Modifier.height(NuvioSpacing.Space20))
        NuvioSkeletonBox(Modifier.width(420.dp).height(40.dp), RoundedCornerShape(NuvioRadius.Radius6), brush)
        NuvioSkeletonBox(Modifier.width(280.dp).height(22.dp), RoundedCornerShape(NuvioRadius.Radius6), brush)
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
            repeat(4) {
                NuvioSkeletonBox(Modifier.width(148.dp).height(NuvioSize.H44), CircleShape, brush)
            }
        }
        NuvioSkeletonBox(Modifier.fillMaxWidth(0.75f).height(64.dp), RoundedCornerShape(NuvioRadius.Radius16), brush)
        NuvioSkeletonBox(Modifier.width(220.dp).height(22.dp), RoundedCornerShape(NuvioRadius.Radius6), brush)
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
            repeat(5) {
                NuvioSkeletonBox(Modifier.size(NuvioSize.LandscapeW, NuvioSize.LandscapeH), brush = brush)
            }
        }
    }
}

@Composable
fun NuvioSearchSkeleton(modifier: Modifier = Modifier) {
    val brush = rememberNuvioShimmerBrush()
    Column(
        modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space16),
    ) {
        NuvioSkeletonBox(Modifier.width(160.dp).height(22.dp), RoundedCornerShape(NuvioRadius.Radius6), brush)
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8)) {
            repeat(5) {
                NuvioSkeletonBox(Modifier.width(150.dp).height(NuvioSize.H44), RoundedCornerShape(NuvioRadius.Radius16), brush)
            }
        }
        NuvioSkeletonBox(Modifier.width(180.dp).height(22.dp), RoundedCornerShape(NuvioRadius.Radius6), brush)
        repeat(3) {
            Row(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
                repeat(2) {
                    NuvioSkeletonBox(Modifier.size(NuvioSize.ResultW, NuvioSize.ResultH), brush = brush)
                }
            }
        }
    }
}

@Composable
fun NuvioSettingsSkeleton(modifier: Modifier = Modifier) {
    val brush = rememberNuvioShimmerBrush()
    Column(
        modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
    ) {
        NuvioSkeletonBox(Modifier.width(180.dp).height(20.dp), RoundedCornerShape(NuvioRadius.Radius6), brush)
        repeat(6) {
            NuvioSkeletonBox(Modifier.fillMaxWidth().height(NuvioSize.H44), brush = brush)
        }
    }
}

@Composable
fun NuvioPlayerLoadingOverlay(
    title: String,
    subtitle: String?,
    channelName: String,
    logoUrl: String? = null,
    modifier: Modifier = Modifier,
) {
    val p = NuvioColor
    val brush = rememberNuvioShimmerBrush()
    Box(
        modifier
            .fillMaxSize()
            .background(Color(0xD8000000)),
        contentAlignment = Alignment.BottomStart,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(NuvioSpacing.Space40),
            verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
        ) {
            if (!logoUrl.isNullOrBlank()) {
                NuvioMedia(
                    src = logoUrl,
                    alt = channelName,
                    modifier = Modifier.size(120.dp, 40.dp),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    decodeWidth = 120.dp,
                    decodeHeight = 40.dp,
                )
            } else {
                NuvioTag(text = channelName, kind = NuvioTagKind.Chip)
            }
            NuvioText(text = title, variant = NuvioTextVariant.TitleScreen, lines = 2)
            if (!subtitle.isNullOrBlank()) {
                NuvioText(text = subtitle, variant = NuvioTextVariant.BodySmall, tone = NuvioTone.Secondary, lines = 1)
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(p.fill24),
            ) {
                Box(Modifier.fillMaxWidth(0.45f).fillMaxHeight().clip(CircleShape).background(brush))
            }
        }
    }
}
