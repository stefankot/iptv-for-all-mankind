package pl.iptv.owntv.uinuvio.ds

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class NuvioButtonKind { Standard, Icon, Bare, Chip, Tab, Key, KeyWide, Action }

@Composable
fun NuvioButton(
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    label: String? = null,
    icon: String? = null,
    kind: NuvioButtonKind = if (label == null) NuvioButtonKind.Icon else NuvioButtonKind.Standard,
    small: Boolean = false,
    compact: Boolean = false,
    active: Boolean = false,
    selected: Boolean = false,
    enabled: Boolean = true,
    dotColor: Color? = null,
    badgeCount: Int = 0,
    description: String? = label,
    focusRequester: FocusRequester? = null,
    onFocus: (Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
) {
    val p = NuvioColor
    var focused by remember { mutableStateOf(false) }
    val chipLike = kind == NuvioButtonKind.Chip || kind == NuvioButtonKind.Tab
    val keyLike = kind == NuvioButtonKind.Key || kind == NuvioButtonKind.KeyWide
    val shape = if (keyLike) RoundedCornerShape(NuvioRadius.Radius16) else CircleShape
    val height = when {
        chipLike || keyLike || small || kind == NuvioButtonKind.Action -> NuvioSize.H36
        kind == NuvioButtonKind.Bare -> NuvioSize.Icon28
        else -> NuvioSize.H44
    }
    val bg = when {
        focused -> p.focus
        active -> p.fill36
        selected && (chipLike || kind == NuvioButtonKind.Standard || kind == NuvioButtonKind.Icon) -> p.fill24
        chipLike || keyLike -> p.surface
        kind == NuvioButtonKind.Bare -> Color.Transparent
        else -> p.button
    }
    val fg = when {
        focused -> p.onFocus
        (chipLike && !selected) || keyLike -> p.text70
        else -> p.white
    }
    val textStyle = when {
        kind == NuvioButtonKind.Key -> NuvioType.TitleSection.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
        kind == NuvioButtonKind.KeyWide -> NuvioType.Caption
        chipLike || small || kind == NuvioButtonKind.Action -> NuvioType.LabelSmall
        else -> NuvioType.Label
    }
    val focusStyle = if (chipLike || keyLike || kind == NuvioButtonKind.Bare) NuvioFocusStyle.Fill else NuvioFocusStyle.Button
    val square = kind == NuvioButtonKind.Icon || kind == NuvioButtonKind.Bare || kind == NuvioButtonKind.Key

    Row(
        modifier
            .nuvioOk(focusRequester, enabled, onFocus = { focused = it; onFocus(it) }, onLongClick = onLongClick, onClick = onClick)
            .nuvioFocusLook(focusStyle, focused, shape)
            .then(if (!enabled) Modifier.alpha(NuvioOpacity.OpacityDisabled) else Modifier)
            .height(height)
            .then(
                when {
                    square -> Modifier.width(height)
                    kind == NuvioButtonKind.Standard && !compact && !small -> Modifier.widthIn(min = NuvioSize.ButtonMinW)
                    else -> Modifier
                },
            )
            .clip(shape)
            .background(bg)
            .then(
                if (!focused && !chipLike && !keyLike && kind != NuvioButtonKind.Bare && !active) {
                    Modifier.border(NuvioSize.Stroke1, p.fill12, shape)
                } else Modifier,
            )
            .padding(
                horizontal = when {
                    square -> 0.dp
                    kind == NuvioButtonKind.KeyWide -> NuvioSpacing.Space8
                    chipLike || small -> NuvioSpacing.Space16
                    else -> NuvioSpacing.Space24
                },
            )
            .semantics { if (description != null) contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dotColor != null) {
            Box(Modifier.size(NuvioSize.Dot).clip(CircleShape).background(dotColor))
        }
        if (icon != null) {
            NuvioIcon(
                name = icon,
                size = if (kind == NuvioButtonKind.Bare) NuvioSize.Icon16 else NuvioSize.Icon20,
                tint = fg,
            )
        }
        if (label != null && (!square || kind == NuvioButtonKind.Key)) {
            Text(label, style = textStyle, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (badgeCount > 0) {
            val badgeBg = if (focused) p.onFocus else p.live
            val badgeFg = if (focused) p.focus else p.white
            Box(
                modifier = Modifier
                    .height(18.dp)
                    .widthIn(min = 18.dp)
                    .clip(CircleShape)
                    .background(badgeBg)
                    .padding(horizontal = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                    style = NuvioType.Caption,
                    color = badgeFg,
                    maxLines = 1,
                )
            }
        }
    }
}

enum class NuvioTagKind { Quality, Live, Delay, Archive, Badge, BadgeStrong, Chip, Status, Accessibility }

@Composable
fun NuvioTag(
    text: String,
    kind: NuvioTagKind,
    modifier: Modifier = Modifier,
) {
    val p = NuvioColor
    val (bg, fg) = when (kind) {
        NuvioTagKind.Quality -> p.text70 to p.onFocus
        NuvioTagKind.Live -> p.liveBadge to p.white
        NuvioTagKind.Delay -> p.delay to p.onDelay
        NuvioTagKind.Archive -> p.focus to p.onFocus
        NuvioTagKind.Badge -> p.badgeOnImage to p.white
        NuvioTagKind.BadgeStrong -> p.focus to p.onFocus
        NuvioTagKind.Chip -> p.chipOnImage to p.text
        NuvioTagKind.Status -> Color.Transparent to p.archive
        NuvioTagKind.Accessibility -> p.fill24 to p.text
    }
    val pill = kind == NuvioTagKind.Badge || kind == NuvioTagKind.BadgeStrong
    val shape = if (pill) CircleShape else RoundedCornerShape(NuvioRadius.Radius6)
    val small = kind == NuvioTagKind.Quality || pill || kind == NuvioTagKind.Accessibility
    val bare = kind == NuvioTagKind.Status
    Box(
        modifier
            .then(if (bare) Modifier else Modifier.height(if (small) NuvioSize.Icon16 else NuvioSize.TagH))
            .clip(shape)
            .background(bg)
            .then(
                if (kind == NuvioTagKind.Chip) Modifier.border(NuvioSize.Stroke1, p.onImageRing, shape) else Modifier,
            )
            .padding(
                horizontal = when {
                    bare -> 0.dp
                    kind == NuvioTagKind.Quality || kind == NuvioTagKind.Accessibility -> NuvioSpacing.Space4
                    else -> NuvioSpacing.Space8
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val style = when (kind) {
            NuvioTagKind.Status -> NuvioType.LabelSmall
            NuvioTagKind.Live, NuvioTagKind.Delay, NuvioTagKind.Archive ->
                NuvioType.Caption.copy(letterSpacing = NuvioType.Caption.fontSize * 0.06f)
            else -> NuvioType.Caption
        }
        Text(text, style = style, color = fg, maxLines = 1)
    }
}

enum class NuvioRowKind { Setting, Track, Suggestion, Tree, Header }
enum class NuvioTrailing { None, Chevron, Check, SwitchOn, SwitchOff }

@Composable
fun NuvioListRow(
    label: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    kind: NuvioRowKind = NuvioRowKind.Track,
    value: String? = null,
    supporting: String? = null,
    icon: String? = null,
    trailing: NuvioTrailing = NuvioTrailing.None,
    count: String? = null,
    depth: Int = 0,
    selected: Boolean = false,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
    onFocus: (Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
) {
    val p = NuvioColor
    if (kind == NuvioRowKind.Header) {
        NuvioText(
            text = label,
            modifier = modifier.padding(start = NuvioSpacing.Space12, end = NuvioSpacing.Space12, top = NuvioSpacing.Space12),
            variant = NuvioTextVariant.Caption,
            tone = NuvioTone.Tertiary,
            upper = true,
            lines = 1,
        )
        return
    }
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(NuvioRadius.Radius16)
    val minH = when (kind) {
        NuvioRowKind.Setting, NuvioRowKind.Tree -> NuvioSize.H36
        NuvioRowKind.Suggestion -> NuvioSize.Icon28
        else -> if (supporting != null) NuvioSize.H56 else NuvioSize.H44
    }
    val bg = when {
        focused -> p.focus
        selected -> p.fill24
        kind == NuvioRowKind.Setting -> p.surface
        else -> Color.Transparent
    }
    val fg = when {
        focused -> p.onFocus
        kind == NuvioRowKind.Suggestion || (kind == NuvioRowKind.Tree && depth > 0) -> p.text70
        else -> p.white
    }
    val sub = if (focused) p.onFocus70 else p.text70
    val labelStyle = when (kind) {
        NuvioRowKind.Setting -> NuvioType.LabelSmall
        NuvioRowKind.Suggestion, NuvioRowKind.Tree -> NuvioType.BodySmall
        else -> NuvioType.Body
    }
    val startPad = when (kind) {
        NuvioRowKind.Suggestion -> NuvioSpacing.Space8
        NuvioRowKind.Tree -> when (depth) {
            0 -> NuvioSpacing.Space8
            1 -> NuvioSpacing.Space24
            else -> NuvioSpacing.Space40
        }
        else -> NuvioSpacing.Space16
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = minH)
            .nuvioOk(focusRequester, enabled, onFocus = { focused = it; onFocus(it) }, onLongClick = onLongClick, onClick = onClick)
            .then(if (!enabled) Modifier.alpha(NuvioOpacity.OpacityDisabled) else Modifier)
            .clip(shape)
            .background(bg)
            .padding(start = startPad, end = NuvioSpacing.Space16),
        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            NuvioIcon(
                name = icon,
                size = NuvioSize.Icon16,
                tint = if (focused) p.onFocus70 else if (kind == NuvioRowKind.Suggestion) p.text50 else fg,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                style = labelStyle,
                color = fg,
                maxLines = if (kind == NuvioRowKind.Track) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (kind == NuvioRowKind.Track) Modifier.padding(vertical = NuvioSpacing.Space4) else Modifier,
            )
            if (supporting != null) {
                Text(
                    text = supporting,
                    style = NuvioType.CaptionRegular,
                    color = if (focused) p.onFocus70 else p.text50,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (count != null) Text(count, style = NuvioType.CaptionRegular, color = sub, maxLines = 1)
        if (value != null) Text(value, style = NuvioType.BodySmall, color = sub, maxLines = 1)
        when (trailing) {
            NuvioTrailing.Chevron -> NuvioIcon("chevron-right", size = NuvioSize.Icon16, tint = if (focused) p.onFocus70 else p.text50)
            NuvioTrailing.Check -> NuvioIcon("check", size = NuvioSize.Icon16, tint = fg)
            NuvioTrailing.SwitchOn -> NuvioSwitch(true, onLight = focused)
            NuvioTrailing.SwitchOff -> NuvioSwitch(false, onLight = focused)
            NuvioTrailing.None -> Unit
        }
    }
}

/** 2-warstwowy stos pod kartami serii (`.stack` bez artefaktow obrazu na obydwu warstwach). */
@Composable
fun NuvioSeriesStack(
    series: Boolean,
    width: Dp,
    height: Dp,
    content: @Composable () -> Unit,
) {
    if (!series) {
        content()
        return
    }
    val p = NuvioColor
    val shape = RoundedCornerShape(NuvioRadius.Radius16)
    Box(Modifier.size(width, height)) {
        Box(
            Modifier
                .padding(start = NuvioSpacing.Space16)
                .offset(y = NuvioSize.StackOffset * 2)
                .size(width - NuvioSpacing.Space16 * 2, height)
                .graphicsLayer { alpha = NuvioOpacity.OpacityStack2 }
                .clip(shape)
                .background(p.surface)
                .background(p.stack2),
        )
        Box(
            Modifier
                .padding(start = NuvioSpacing.Space8)
                .offset(y = NuvioSize.StackOffset)
                .size(width - NuvioSpacing.Space8 * 2, height)
                .graphicsLayer { alpha = NuvioOpacity.OpacityStack1 }
                .clip(shape)
                .background(p.surface)
                .background(p.stack1),
        )
        content()
    }
}

@Composable
fun NuvioMediaCard(
    image: Any?,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = NuvioSize.LandscapeW,
    height: Dp = NuvioSize.LandscapeH,
    status: NuvioCardStatus? = null,
    badge: String? = null,
    badgeStrong: Boolean = false,
    progress: Float? = null,
    series: Boolean = false,
    logoUrl: String? = null,
    channelFallbackLabel: String? = null,
    focusRequester: FocusRequester? = null,
    onFocus: (Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
) {
    val p = NuvioColor
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(NuvioRadius.Radius16)

    NuvioSeriesStack(series = series, width = width, height = height) {
        Box(
            modifier
                .size(width, height)
                .nuvioOk(focusRequester, onFocus = { focused = it; onFocus(it) }, onLongClick = onLongClick, onClick = onClick)
                .nuvioFocusLook(NuvioFocusStyle.Card, focused, shape)
                .clip(shape)
                .background(NuvioGradient.fallbackTileBrush(channelFallbackLabel ?: title))
                .semantics { contentDescription = title },
        ) {
            NuvioMedia(
                src = image,
                alt = title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                decodeWidth = width,
                decodeHeight = height,
                fallback = {
                    if (!logoUrl.isNullOrBlank()) {
                        NuvioMedia(
                            src = logoUrl,
                            alt = channelFallbackLabel ?: title,
                            modifier = Modifier.size(width * 0.56f, height * 0.45f),
                            contentScale = ContentScale.Fit,
                            decodeWidth = width * 0.56f,
                            decodeHeight = height * 0.45f,
                            fallback = {
                                Text(
                                    text = channelFallbackLabel ?: title,
                                    style = NuvioType.LabelSmall,
                                    color = p.text70,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = NuvioSpacing.Space12),
                                )
                            },
                        )
                    } else {
                        Text(
                            text = channelFallbackLabel ?: title,
                            style = NuvioType.LabelSmall,
                            color = p.text70,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = NuvioSpacing.Space12),
                        )
                    }
                },
            )
            if (status != null || badge != null) {
                Row(
                    Modifier.padding(NuvioSpacing.Space8),
                    horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (status != null) NuvioStatusDot(status)
                    if (badge != null) {
                        NuvioTag(
                            text = badge,
                            kind = if (badgeStrong) NuvioTagKind.BadgeStrong else NuvioTagKind.Badge,
                        )
                    }
                }
            }
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(NuvioGradient.ScrimCaption)
                    .padding(
                        start = NuvioSpacing.Space8,
                        end = NuvioSpacing.Space8,
                        top = NuvioSpacing.Space20,
                        bottom = NuvioSpacing.Space8,
                    ),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4),
            ) {
                if (progress != null) NuvioProgress(progress)
                Text(
                    text = title,
                    style = NuvioType.Caption,
                    color = p.text,
                    maxLines = if (subtitle != null) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = NuvioType.CaptionRegular,
                        color = p.text70,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(Modifier.matchParentSize().background(NuvioGradient.Gloss))
        }
    }
}

@Composable
fun NuvioPanelOverlay(
    title: String?,
    modifier: Modifier = Modifier,
    width: Dp = NuvioSize.PanelW,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(
        topStart = NuvioRadius.Radius28,
        bottomStart = NuvioRadius.Radius28,
        topEnd = NuvioRadius.Radius28,
        bottomEnd = NuvioRadius.Radius28,
    )
    NuvioSurface(
        kind = NuvioSurfaceKind.Panel,
        shape = shape,
        modifier = modifier
            .padding(top = NuvioSpacing.Space40, end = NuvioSpacing.Space40, bottom = NuvioSpacing.Space40)
            .width(width),
    ) {
        Column(
            modifier = Modifier.padding(NuvioSpacing.Space20),
            verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
        ) {
            if (title != null) {
                NuvioText(
                    text = title,
                    variant = NuvioTextVariant.TitleSection,
                    lines = 1,
                    modifier = Modifier.padding(bottom = NuvioSpacing.Space8),
                )
            }
            content()
        }
    }
}

@Immutable
data class NuvioSeekMarker(
    val startFraction: Float,
    val endFraction: Float,
    val color: Color? = null,
)

@Composable
fun NuvioSeekBar(
    fraction: Float,
    color: Color,
    focused: Boolean,
    modifier: Modifier = Modifier,
    bufferFraction: Float? = null,
    knobFraction: Float = fraction,
    markers: List<NuvioSeekMarker> = emptyList(),
) {
    val p = NuvioColor
    val barH = if (focused) NuvioSize.TrackHFocus else NuvioSize.TrackH
    val clampedProgress = fraction.coerceIn(0f, 1f)
    Box(
        modifier = modifier.height(NuvioSize.Knob + 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(barH)
                .clip(CircleShape)
                .background(p.fill24),
        ) {
            if (bufferFraction != null && bufferFraction > 0f) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(bufferFraction.coerceIn(0f, 1f))
                        .clip(CircleShape)
                        .background(p.fill36),
                )
            }
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(clampedProgress)
                    .clip(CircleShape)
                    .background(color),
            )
            if (markers.isNotEmpty()) {
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    val minW = 3.dp.toPx()
                    val edgePad = 4.dp.toPx()
                    val sepW = 1.dp.toPx()
                    for (m in markers) {
                        val s = m.startFraction.coerceIn(0f, 1f)
                        val e = m.endFraction.coerceIn(s, 1f)
                        val x0 = size.width * s
                        val x1 = maxOf(size.width * e, x0 + minW).coerceAtMost(size.width)
                        val w = (x1 - x0).coerceAtLeast(0f)
                        if (w <= 0f) continue
                        val baseColor = m.color ?: p.delay
                        val fillAlpha = if (e <= clampedProgress) 0.72f else 0.95f
                        drawRect(
                            color = baseColor.copy(alpha = fillAlpha),
                            topLeft = androidx.compose.ui.geometry.Offset(x0, 0f),
                            size = androidx.compose.ui.geometry.Size(w, size.height),
                        )
                        if (w > edgePad) {
                            val sepColor = p.bg.copy(alpha = 0.65f)
                            drawRect(
                                color = sepColor,
                                topLeft = androidx.compose.ui.geometry.Offset(x0, 0f),
                                size = androidx.compose.ui.geometry.Size(sepW, size.height),
                            )
                            drawRect(
                                color = sepColor,
                                topLeft = androidx.compose.ui.geometry.Offset((x1 - sepW).coerceAtLeast(x0), 0f),
                                size = androidx.compose.ui.geometry.Size(sepW, size.height),
                            )
                        }
                    }
                }
            }
        }
        val k = knobFraction.coerceIn(0f, 1f)
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(NuvioSize.Knob + 8.dp)) {
            val radius = if (focused) 10.dp.toPx() else 8.dp.toPx()
            val x = (size.width * k).coerceIn(radius, (size.width - radius).coerceAtLeast(radius))
            val cy = size.height / 2f
            if (focused) {
                drawCircle(color = p.focus.copy(alpha = 0.28f), radius = radius + 4.dp.toPx(), center = androidx.compose.ui.geometry.Offset(x, cy))
            }
            drawCircle(color = color, radius = radius, center = androidx.compose.ui.geometry.Offset(x, cy))
        }
    }
}

@Composable
fun NuvioClock(modifier: Modifier = Modifier) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            val wait = 60_000L - (nowMs % 60_000L)
            delay(wait.coerceAtLeast(1_000L))
        }
    }
    val text = remember(nowMs / 60_000L) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nowMs))
    }
    NuvioSurface(
        kind = NuvioSurfaceKind.Tray,
        shape = CircleShape,
        modifier = modifier.height(NuvioSize.H36),
    ) {
        Row(
            Modifier.padding(horizontal = NuvioSpacing.Space16).fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NuvioText(text, variant = NuvioTextVariant.LabelSmall, lines = 1)
        }
    }
}

@Composable
fun NuvioPosterCard(
    image: Any?,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = NuvioSize.PosterW,
    height: Dp = NuvioSize.PosterH,
    topLabel: String? = null,
    status: NuvioCardStatus? = null,
    badge: String? = null,
    badgeStrong: Boolean = false,
    rating10: Double? = null,
    progress: Float? = null,
    series: Boolean = false,
    logoUrl: String? = null,
    channelFallbackLabel: String? = null,
    focusRequester: FocusRequester? = null,
    onFocus: (Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
) {
    val p = NuvioColor
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(NuvioRadius.Radius16)

    NuvioSeriesStack(series = series, width = width, height = height) {
        Box(
            modifier
                .size(width, height)
                .nuvioOk(focusRequester, onFocus = { focused = it; onFocus(it) }, onLongClick = onLongClick, onClick = onClick)
                .nuvioFocusLook(NuvioFocusStyle.Card, focused, shape)
                .clip(shape)
                .background(NuvioGradient.fallbackTileBrush(channelFallbackLabel ?: title))
                .semantics { contentDescription = title },
        ) {
            NuvioMedia(
                src = image,
                alt = title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                decodeWidth = width,
                decodeHeight = height,
                fallback = {
                    if (!logoUrl.isNullOrBlank()) {
                        NuvioMedia(
                            src = logoUrl,
                            alt = channelFallbackLabel ?: title,
                            modifier = Modifier.size(width * 0.6f, height * 0.35f),
                            contentScale = ContentScale.Fit,
                            decodeWidth = width * 0.6f,
                            decodeHeight = height * 0.35f,
                            fallback = {
                                Text(
                                    text = channelFallbackLabel ?: title,
                                    style = NuvioType.LabelSmall,
                                    color = p.text70,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = NuvioSpacing.Space12),
                                )
                            },
                        )
                    } else {
                        Text(
                            text = title,
                            style = NuvioType.LabelSmall,
                            color = p.text70,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = NuvioSpacing.Space12),
                        )
                    }
                },
            )
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(NuvioSpacing.Space8),
                horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (status != null) NuvioStatusDot(status)
                val topTag = badge ?: topLabel
                if (topTag != null) {
                    NuvioTag(
                        text = topTag,
                        kind = if (badgeStrong) NuvioTagKind.BadgeStrong else NuvioTagKind.Badge,
                    )
                }
                Spacer(Modifier.weight(1f))
                if (rating10 != null && rating10 > 0.0) {
                    NuvioRatingAverage(scores = listOf(NuvioScore("Ocena", rating10, "%.1f".format(Locale.US, rating10))))
                }
            }
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(NuvioGradient.ScrimCaption)
                    .padding(
                        start = NuvioSpacing.Space8,
                        end = NuvioSpacing.Space8,
                        top = NuvioSpacing.Space24,
                        bottom = NuvioSpacing.Space8,
                    ),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4),
            ) {
                if (progress != null) NuvioProgress(progress)
                Text(
                    text = title,
                    style = NuvioType.Caption,
                    color = p.text,
                    maxLines = if (subtitle != null) 2 else 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = NuvioType.CaptionRegular,
                        color = p.text70,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(Modifier.matchParentSize().background(NuvioGradient.Gloss))
        }
    }
}

@Composable
fun NuvioMoreCard(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: String = "history",
    width: Dp = NuvioSize.LandscapeW,
    height: Dp = NuvioSize.LandscapeH,
    focusRequester: FocusRequester? = null,
    onFocus: (Boolean) -> Unit = {},
) {
    val p = NuvioColor
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(NuvioRadius.Radius16)
    val bg = if (focused) p.focus else p.surface
    val fg = if (focused) p.onFocus else p.white
    val sub = if (focused) p.onFocus70 else p.text70
    Box(
        modifier
            .size(width, height)
            .nuvioOk(focusRequester, onFocus = { focused = it; onFocus(it) }, onClick = onClick)
            .nuvioFocusLook(NuvioFocusStyle.Card, focused, shape)
            .clip(shape)
            .background(bg)
            .border(NuvioSize.Stroke1, if (focused) Color.Transparent else p.fill12, shape)
            .padding(NuvioSpacing.Space12)
            .semantics { contentDescription = label },
    ) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.Start,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(NuvioSize.Icon28)
                        .clip(CircleShape)
                        .background(if (focused) p.onFocus.copy(alpha = 0.12f) else p.fill12),
                    contentAlignment = Alignment.Center,
                ) {
                    NuvioIcon(icon, size = NuvioSize.Icon16, tint = fg)
                }
                NuvioIcon("chevron-right", size = NuvioSize.Icon16, tint = sub)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = NuvioType.LabelSmall, color = fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = NuvioType.CaptionRegular, color = sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun NuvioResultCard(
    image: Any?,
    title: String,
    meta: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = NuvioSize.ResultW,
    height: Dp = NuvioSize.ResultH,
    status: NuvioCardStatus? = null,
    badge: String? = null,
    badgeStrong: Boolean = false,
    rating10: Double? = null,
    logoUrl: String? = null,
    channelFallbackLabel: String? = null,
    focusRequester: FocusRequester? = null,
    onFocus: (Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
) {
    val p = NuvioColor
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(NuvioRadius.Radius16)
    val bg = if (focused) p.focus else p.surface
    val fg = if (focused) p.onFocus else p.white
    val sub = if (focused) p.onFocus70 else p.text70
    val thumbW = 112.dp
    val thumbH = height - NuvioSpacing.Space12
    Row(
        modifier
            .then(if (width != null) Modifier.width(width) else Modifier)
            .height(height)
            .nuvioOk(focusRequester, onFocus = { focused = it; onFocus(it) }, onLongClick = onLongClick, onClick = onClick)
            .nuvioFocusLook(NuvioFocusStyle.Card, focused, shape)
            .clip(shape)
            .background(bg)
            .border(NuvioSize.Stroke1, if (focused) Color.Transparent else p.fill12, shape)
            .padding(NuvioSpacing.Space4 + 2.dp)
            .semantics { contentDescription = title },
        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val thumbShape = RoundedCornerShape(NuvioRadius.Radius16 - 4.dp)
        Box(
            Modifier
                .size(thumbW, thumbH)
                .clip(thumbShape)
                .background(NuvioGradient.fallbackTileBrush(channelFallbackLabel ?: title)),
        ) {
            NuvioMedia(
                src = image,
                alt = title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                decodeWidth = thumbW,
                decodeHeight = thumbH,
                fallback = {
                    if (!logoUrl.isNullOrBlank()) {
                        NuvioMedia(
                            src = logoUrl,
                            alt = channelFallbackLabel ?: title,
                            modifier = Modifier.size(thumbW * 0.6f, thumbH * 0.6f),
                            contentScale = ContentScale.Fit,
                            decodeWidth = thumbW * 0.6f,
                            decodeHeight = thumbH * 0.6f,
                        )
                    }
                },
            )
            if (status != null) {
                Box(Modifier.padding(NuvioSpacing.Space4).align(Alignment.TopStart)) {
                    NuvioStatusDot(status)
                }
            }
        }
        Column(
            Modifier.weight(1f).fillMaxHeight(),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                style = NuvioType.LabelSmall,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = NuvioType.CaptionRegular,
                    color = sub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (badge != null || (rating10 != null && rating10 > 0.0)) {
                Row(
                    Modifier.padding(top = NuvioSpacing.Space4),
                    horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (badge != null) {
                        NuvioTag(
                            text = badge,
                            kind = when {
                                status == NuvioCardStatus.Live -> NuvioTagKind.Live
                                badgeStrong -> NuvioTagKind.Archive
                                else -> NuvioTagKind.Badge
                            },
                        )
                    }
                    if (rating10 != null && rating10 > 0.0) {
                        NuvioRatingAverage(scores = listOf(NuvioScore("Ocena", rating10, "%.1f".format(Locale.US, rating10))))
                    }
                }
            }
        }
    }
}
