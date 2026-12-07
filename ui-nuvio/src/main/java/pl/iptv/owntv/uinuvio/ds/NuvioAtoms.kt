package pl.iptv.owntv.uinuvio.ds

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import coil3.size.Scale

enum class NuvioFocusStyle { Card, Button, Fill }

/** Obsluga pilota OK i dlugiego OK (520 ms) bez wyscigu i falszywego klikniecia po puszczeniu. */
@Composable
fun Modifier.nuvioOk(
    focusRequester: FocusRequester? = null,
    enabled: Boolean = true,
    onFocus: (Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    onClick: (() -> Unit)?,
): Modifier {
    var downAt by remember { mutableLongStateOf(0L) }
    var longFired by remember { mutableStateOf(false) }

    return this
        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
        .onFocusChanged { onFocus(it.isFocused) }
        .onPreviewKeyEvent { ev ->
            if (!enabled) return@onPreviewKeyEvent false
            val isOk = ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter
            if (!isOk) return@onPreviewKeyEvent false
            when (ev.type) {
                KeyEventType.KeyDown -> {
                    val nativeRepeat = ev.nativeKeyEvent.repeatCount > 0
                    if (!nativeRepeat && downAt == 0L) {
                        downAt = SystemClock.uptimeMillis()
                        longFired = false
                    }
                    if (onLongClick != null && !longFired && (
                        ev.nativeKeyEvent.isLongPress ||
                            (downAt > 0L && SystemClock.uptimeMillis() - downAt >= NuvioMotion.LongPress)
                        )
                    ) {
                        longFired = true
                        onLongClick()
                    }
                    true
                }
                KeyEventType.KeyUp -> {
                    val elapsed = if (downAt > 0L) SystemClock.uptimeMillis() - downAt else 0L
                    val alreadyFired = longFired
                    val wasLong = alreadyFired || (onLongClick != null && elapsed >= NuvioMotion.LongPress)
                    downAt = 0L
                    longFired = false
                    if (wasLong) {
                        if (!alreadyFired) onLongClick?.invoke()
                    } else {
                        onClick?.invoke()
                    }
                    true
                }
                else -> false
            }
        }
        .focusable(enabled = enabled)
}

@Composable
fun Modifier.nuvioFocusLook(
    style: NuvioFocusStyle,
    focused: Boolean,
    shape: Shape,
): Modifier {
    val palette = NuvioColor
    return when {
        !focused -> this
        style == NuvioFocusStyle.Card -> this
            .graphicsLayer {
                scaleX = NuvioScale.ScaleFocus
                scaleY = NuvioScale.ScaleFocus
                translationY = NuvioScale.LiftFocus.toPx()
            }
            .border(NuvioSize.Stroke3, palette.focusRing, shape)
        style == NuvioFocusStyle.Button -> this.graphicsLayer {
            scaleX = NuvioScale.ScaleButton
            scaleY = NuvioScale.ScaleButton
        }
        else -> this
    }
}

/** Pulapka fokusu wewnatrz nakladanych paneli bocznych. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.nuvioPanelTrap(): Modifier = this.focusProperties {
    onExit = {
        if (requestedFocusDirection == FocusDirection.Left || requestedFocusDirection == FocusDirection.Right) {
            cancelFocusChange()
        }
    }
}

enum class NuvioSurfaceKind { Panel, Tray, Surface, Divider }

@Composable
fun NuvioSurface(
    kind: NuvioSurfaceKind,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(NuvioRadius.Radius28),
    content: @Composable BoxScope.() -> Unit = {},
) {
    val p = NuvioColor
    val bg = when (kind) {
        NuvioSurfaceKind.Panel -> p.glassFlat
        NuvioSurfaceKind.Tray -> p.trayFlat
        NuvioSurfaceKind.Surface -> p.surface
        NuvioSurfaceKind.Divider -> p.line
    }
    val appliedShape = if (kind == NuvioSurfaceKind.Divider) RoundedCornerShape(0.dp) else shape
    Box(
        modifier = modifier
            .clip(appliedShape)
            .background(bg)
            .then(
                if (kind == NuvioSurfaceKind.Panel) Modifier.border(NuvioSize.Stroke1, p.line, appliedShape)
                else Modifier,
            ),
        content = content,
    )
}

enum class NuvioTextVariant {
    Caption,
    CaptionRegular,
    BodySmall,
    LabelSmall,
    Body,
    Label,
    TitleShelf,
    TitleSection,
    TitleScreen,
    Display,
    Eyebrow,
}

enum class NuvioTone { Primary, Secondary, Tertiary, Live, Archive, Delay, OnFocus, OnFocus70 }

fun NuvioTextVariant.style(): TextStyle = when (this) {
    NuvioTextVariant.Caption -> NuvioType.Caption
    NuvioTextVariant.CaptionRegular -> NuvioType.CaptionRegular
    NuvioTextVariant.BodySmall -> NuvioType.BodySmall
    NuvioTextVariant.LabelSmall -> NuvioType.LabelSmall
    NuvioTextVariant.Body -> NuvioType.Body
    NuvioTextVariant.Label -> NuvioType.Label
    NuvioTextVariant.TitleShelf -> NuvioType.TitleShelf
    NuvioTextVariant.TitleSection -> NuvioType.TitleSection
    NuvioTextVariant.TitleScreen -> NuvioType.TitleScreen
    NuvioTextVariant.Display -> NuvioType.Display
    NuvioTextVariant.Eyebrow -> NuvioType.Eyebrow
}

@Composable
fun NuvioTone.color(): Color {
    val p = NuvioColor
    return when (this) {
        NuvioTone.Primary -> p.text
        NuvioTone.Secondary -> p.text70
        NuvioTone.Tertiary -> p.text50
        NuvioTone.Live -> p.live
        NuvioTone.Archive -> p.archive
        NuvioTone.Delay -> p.delay
        NuvioTone.OnFocus -> p.onFocus
        NuvioTone.OnFocus70 -> p.onFocus70
    }
}

@Composable
fun NuvioText(
    text: String,
    modifier: Modifier = Modifier,
    variant: NuvioTextVariant = NuvioTextVariant.Body,
    tone: NuvioTone = NuvioTone.Primary,
    lines: Int = Int.MAX_VALUE,
    upper: Boolean = false,
    align: TextAlign? = null,
) {
    Text(
        text = if (upper) text.uppercase() else text,
        modifier = modifier,
        style = variant.style(),
        color = tone.color(),
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
        textAlign = align,
    )
}

@Composable
fun NuvioIcon(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = NuvioSize.Icon20,
    tint: Color = NuvioColor.text,
    description: String? = null,
) {
    Icon(
        imageVector = NuvioIconPaths.vector(name),
        contentDescription = description,
        tint = tint,
        modifier = modifier.size(size),
    )
}

@Composable
fun NuvioMedia(
    src: Any?,
    modifier: Modifier = Modifier,
    alt: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
    decodeWidth: Dp = Dp.Unspecified,
    decodeHeight: Dp = Dp.Unspecified,
    fallback: @Composable BoxScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val wPx = remember(decodeWidth, density) {
        if (decodeWidth != Dp.Unspecified) with(density) { decodeWidth.roundToPx() }.coerceAtLeast(64) else 0
    }
    val hPx = remember(decodeHeight, density) {
        if (decodeHeight != Dp.Unspecified) with(density) { decodeHeight.roundToPx() }.coerceAtLeast(64) else 0
    }
    val model = remember(src, wPx, hPx, contentScale) {
        if (src is String) {
            ImageRequest.Builder(context)
                .data(src)
                .apply {
                    if (wPx > 0 && hPx > 0) size(wPx, hPx)
                    precision(Precision.INEXACT)
                    scale(if (contentScale == ContentScale.Fit) Scale.FIT else Scale.FILL)
                }
                .build()
        } else {
            src
        }
    }
    var failed by remember(src) { mutableStateOf(src == null) }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (!failed && model != null) {
            AsyncImage(
                model = model,
                contentDescription = alt,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
                onError = { failed = true },
            )
        } else {
            fallback()
        }
    }
}

@Composable
fun NuvioProgress(
    value: Float,
    modifier: Modifier = Modifier,
    onFocus: Boolean = false,
    fillColor: Color? = null,
) {
    val p = NuvioColor
    val clamped = value.coerceIn(0f, 1f)
    Box(
        modifier
            .width(NuvioSpacing.Space24)
            .height(NuvioSize.ProgressH)
            .clip(CircleShape)
            .background(if (onFocus) p.onFocus.copy(alpha = 0.25f) else p.fill24),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxSize(clamped)
                .clip(CircleShape)
                .background(fillColor ?: if (onFocus) p.onFocus else p.white),
        )
    }
}

enum class NuvioCardStatus { Live, Archive, Delay }

@Composable
fun NuvioStatusDot(
    status: NuvioCardStatus,
    modifier: Modifier = Modifier,
) {
    val p = NuvioColor
    val color = when (status) {
        NuvioCardStatus.Live -> p.live
        NuvioCardStatus.Archive -> p.archive
        NuvioCardStatus.Delay -> p.delay
    }
    Box(modifier.size(NuvioSize.Dot).clip(CircleShape).background(color))
}

@Composable
fun NuvioSwitch(
    on: Boolean,
    modifier: Modifier = Modifier,
    onLight: Boolean = false,
) {
    val p = NuvioColor
    val track = when {
        on -> p.switchOn
        onLight -> p.onFocus.copy(alpha = 0.25f)
        else -> p.fill24
    }
    val knob = if (onLight && !on) p.onFocus else p.white
    Box(
        modifier
            .size(NuvioSize.SwitchW, NuvioSize.SwitchH)
            .clip(CircleShape)
            .background(track)
            .padding(2.dp),
    ) {
        Box(
            Modifier
                .size(NuvioSize.SwitchKnob)
                .offset(x = if (on) (NuvioSize.SwitchW - NuvioSize.SwitchKnob - 4.dp) else 0.dp)
                .clip(CircleShape)
                .background(knob),
        )
    }
}

@Composable
fun NuvioDivider(modifier: Modifier = Modifier) {
    Box(modifier.height(NuvioSize.Stroke1).background(NuvioColor.line))
}

@Composable
fun NuvioRowStatus(
    text: String,
    status: NuvioCardStatus,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NuvioStatusDot(status)
        NuvioText(text, variant = NuvioTextVariant.LabelSmall, tone = NuvioTone.Secondary, lines = 1)
    }
}

@Composable
fun NuvioRowStatus(
    message: String,
    loading: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.padding(vertical = NuvioSpacing.Space8),
        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            NuvioStatusDot(NuvioCardStatus.Delay)
        }
        NuvioText(message, variant = NuvioTextVariant.BodySmall, tone = NuvioTone.Secondary, lines = 2)
    }
}
