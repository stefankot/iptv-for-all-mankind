package pl.iptv.owntv.uinuvio.ds

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import pl.iptv.owntv.uinuvio.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.pow

/**
 * Warstwa organizmów Design Systemu Nuvio / Niunia (`NScreen`, `NNavigation`, `NHero`,
 * `NCollection`, `NContentBlock`, `NOverlay`, `NRatings`, `NEpgGrid`).
 *
 * Wszystkie ekrany UI komponują swoje widoki przez te organizmy (zakaz luźnych atomów
 * poza organizmami). Reguły kolorowania ocen i gradientów OKLab przejęte z `NiuniaRatings`
 * / `NiuniaOrganisms`.
 */

@Composable
fun NuvioScreen(
    modifier: Modifier = Modifier,
    padded: Boolean = true,
    backdrop: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = NuvioColor
    Box(
        modifier
            .fillMaxSize()
            .background(p.bg),
    ) {
        if (backdrop != null) {
            backdrop()
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (padded) {
                        Modifier.padding(
                            horizontal = NuvioSpacing.Space40,
                            vertical = NuvioSpacing.Space20,
                        )
                    } else {
                        Modifier
                    },
                ),
            verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
            content = content,
        )
    }
}

enum class NuvioNavTab { SEARCH, TODAY, DISCOVER, SETTINGS }

/**
 * Górna nawigacja 1:1 z Niunią — wyłącznie 4 główne zakładki (`Szukaj`, `Dziś`, `Odkrywaj`,
 * `Ustawienia`) bez osobnej zakładki „Ostatnie” w górnym menu.
 */
@Composable
fun NuvioNavigation(
    activeTab: NuvioNavTab,
    onSearch: () -> Unit,
    onToday: () -> Unit,
    onDiscover: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    dayLabel: String? = null,
    daySelected: Boolean = false,
    onDayClick: (() -> Unit)? = null,
    searchFocusRequester: FocusRequester? = null,
    todayFocusRequester: FocusRequester? = null,
    discoverFocusRequester: FocusRequester? = null,
    settingsFocusRequester: FocusRequester? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NuvioButton(
            label = stringResource(R.string.nuvio_nav_search),
            icon = "search",
            kind = NuvioButtonKind.Chip,
            selected = activeTab == NuvioNavTab.SEARCH,
            focusRequester = searchFocusRequester,
            onClick = onSearch,
        )
        NuvioButton(
            label = dayLabel ?: stringResource(R.string.nuvio_day_today),
            icon = "calendar",
            kind = NuvioButtonKind.Chip,
            selected = activeTab == NuvioNavTab.TODAY && daySelected,
            focusRequester = todayFocusRequester,
            onClick = {
                if (activeTab == NuvioNavTab.TODAY && onDayClick != null) {
                    onDayClick()
                } else {
                    onToday()
                }
            },
        )
        NuvioButton(
            label = stringResource(R.string.nuvio_nav_discover),
            icon = "discover",
            kind = NuvioButtonKind.Chip,
            selected = activeTab == NuvioNavTab.DISCOVER,
            focusRequester = discoverFocusRequester,
            onClick = onDiscover,
        )
        NuvioButton(
            label = stringResource(R.string.nuvio_nav_settings),
            icon = "settings",
            kind = NuvioButtonKind.Chip,
            selected = activeTab == NuvioNavTab.SETTINGS,
            focusRequester = settingsFocusRequester,
            onClick = onSettings,
        )
        Spacer(Modifier.weight(1f))
        NuvioClock()
    }
}

/**
 * Organizm `NHero` w wariancie podglądu Live na Guide: stała wysokość `NuvioSize.TopBandH`
 * gwarantuje zero skakania layoutu między szyną kafelków a podglądem wideo + podwójny
 * gradient zanikania po lewej i u dołu 1:1 ze skórką Niunia.
 */
@Composable
fun NuvioHeroPreview(
    title: String,
    channelName: String,
    channelLogoUrl: String?,
    statusTag: String?,
    statusKind: NuvioTagKind,
    timeSpan: String?,
    description: String?,
    previewContent: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = NuvioColor
    val shape = RoundedCornerShape(NuvioRadius.Radius16)
    Box(
        modifier
            .fillMaxWidth()
            .height(NuvioSize.TopBandH),
    ) {
        // Po prawej okno wideo z podwójnym gradientem zanikającym w tło ekranu.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(width = 396.dp, height = NuvioSize.TopBandH)
                .clip(shape),
        ) {
            previewContent()
            Box(Modifier.matchParentSize().background(NuvioGradient.previewFadeLeft(p.bg)))
            Box(Modifier.matchParentSize().background(NuvioGradient.previewFadeBottom(p.bg)))
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(6.dp)
                    .background(p.bg),
            )
        }
        // Po lewej ustrukturyzowany blok opisu i metadanych bieżącego programu.
        NuvioContentBlock(
            title = title,
            subtitle = channelName,
            metaTag = statusTag,
            metaTagKind = statusKind,
            metaTrailing = timeSpan,
            description = description,
            logoUrl = channelLogoUrl,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(0.56f)
                .padding(end = NuvioSpacing.Space16),
        )
    }
}

/**
 * Organizm `NHero` w wariancie Odkrywaj / Historia (KE `DiscoverHeroLayer` na komponentach Niuni):
 * stała wysokość `148.dp` eliminuje skakanie layoutu podczas przeglądania siatki plakatów.
 */
@Composable
fun NuvioDiscoverHero(
    title: String,
    subtitle: String?,
    statusTag: String?,
    statusKind: NuvioTagKind,
    metaTrailing: String?,
    description: String?,
    backdropUrl: String?,
    logoUrl: String? = null,
    rating10: Double? = null,
    extraTags: List<String> = emptyList(),
    modifier: Modifier = Modifier,
) {
    val p = NuvioColor
    val shape = RoundedCornerShape(NuvioRadius.Radius16)
    val heroH = 148.dp
    Box(
        modifier
            .fillMaxWidth()
            .height(heroH),
    ) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(width = 340.dp, height = heroH)
                .clip(shape),
        ) {
            if (!backdropUrl.isNullOrBlank()) {
                NuvioMedia(
                    src = backdropUrl,
                    alt = title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    decodeWidth = 340.dp,
                    decodeHeight = heroH,
                )
            }
            Box(Modifier.matchParentSize().background(NuvioGradient.previewFadeLeft(p.bg)))
            Box(Modifier.matchParentSize().background(NuvioGradient.previewFadeBottom(p.bg)))
        }
        Column(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(0.64f)
                .padding(end = NuvioSpacing.Space16),
            verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4),
        ) {
            NuvioContentBlock(
                title = title,
                subtitle = subtitle,
                metaTag = statusTag,
                metaTagKind = statusKind,
                metaTrailing = metaTrailing,
                description = description,
                logoUrl = logoUrl,
            )
            if ((rating10 != null && rating10 > 0.0) || extraTags.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (rating10 != null && rating10 > 0.0) {
                        NuvioRatingAverage(
                            scores = listOf(
                                NuvioScore(
                                    source = "Ocena",
                                    value10 = rating10,
                                    label = String.format(Locale.US, "%.1f", rating10),
                                ),
                            ),
                        )
                    }
                    extraTags.take(3).forEach { tag ->
                        NuvioTag(text = tag, kind = NuvioTagKind.Chip)
                    }
                }
            }
        }
    }
}

@Composable
fun NuvioContentBlock(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    metaTag: String? = null,
    metaTagKind: NuvioTagKind = NuvioTagKind.Chip,
    metaTrailing: String? = null,
    description: String? = null,
    logoUrl: String? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!logoUrl.isNullOrBlank()) {
                NuvioMedia(
                    src = logoUrl,
                    alt = subtitle ?: title,
                    modifier = Modifier.size(width = 64.dp, height = 22.dp),
                    contentScale = ContentScale.Fit,
                    decodeWidth = 64.dp,
                    decodeHeight = 22.dp,
                )
            }
            if (!subtitle.isNullOrBlank()) {
                NuvioText(subtitle, variant = NuvioTextVariant.LabelSmall, tone = NuvioTone.Secondary, lines = 1)
            }
            if (!metaTag.isNullOrBlank()) {
                NuvioTag(text = metaTag, kind = metaTagKind)
            }
            if (!metaTrailing.isNullOrBlank()) {
                NuvioText(metaTrailing, variant = NuvioTextVariant.CaptionRegular, tone = NuvioTone.Secondary, lines = 1)
            }
        }
        NuvioText(text = title, variant = NuvioTextVariant.TitleSection, lines = 2)
        if (!description.isNullOrBlank()) {
            NuvioText(text = description, variant = NuvioTextVariant.BodySmall, tone = NuvioTone.Secondary, lines = 3)
        }
        if (actions != null) {
            Row(
                Modifier.padding(top = NuvioSpacing.Space4),
                horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
    }
}

@Composable
fun NuvioCollection(
    title: String?,
    modifier: Modifier = Modifier,
    headerAction: (@Composable RowScope.() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: LazyListScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
    ) {
        if (!title.isNullOrBlank() || headerAction != null) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!title.isNullOrBlank()) {
                    NuvioText(title, variant = NuvioTextVariant.TitleShelf, lines = 1)
                }
                if (headerAction != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8), content = headerAction)
                }
            }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
            contentPadding = contentPadding,
            content = content,
        )
    }
}

@Composable
fun NuvioChipRow(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(vertical = NuvioSpacing.Space4),
    content: LazyListScope.() -> Unit,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
        contentPadding = contentPadding,
        content = content,
    )
}

@Composable
fun NuvioOverlay(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    width: Dp = NuvioSize.PanelW,
    alignment: Alignment = Alignment.CenterEnd,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onDismiss)
    Box(
        modifier
            .fillMaxSize()
            .background(NuvioColor.scrim30)
            .nuvioPanelTrap(),
        contentAlignment = alignment,
    ) {
        NuvioPanelOverlay(
            title = title,
            width = width,
            content = content,
        )
    }
}

@Composable
fun NuvioDialogOverlay(
    title: String,
    body: String,
    onDismiss: () -> Unit,
    primaryLabel: String,
    onPrimary: () -> Unit,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    primaryFocusOnOpen: Boolean = true,
) {
    val p = NuvioColor
    val primaryFocus = remember { FocusRequester() }
    val secondaryFocus = remember { FocusRequester() }
    BackHandler(onBack = onDismiss)
    LaunchedEffect(Unit) {
        delay(40L)
        runCatching {
            if (primaryFocusOnOpen || secondaryLabel == null) primaryFocus.requestFocus()
            else secondaryFocus.requestFocus()
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(p.scrim)
            .nuvioPanelTrap(),
        contentAlignment = Alignment.Center,
    ) {
        val shape = RoundedCornerShape(NuvioRadius.Radius28)
        NuvioSurface(
            kind = NuvioSurfaceKind.Panel,
            shape = shape,
            modifier = Modifier.width(NuvioSize.DialogW),
        ) {
            Column(
                Modifier.padding(NuvioSpacing.Space24),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space16),
            ) {
                NuvioText(text = title, variant = NuvioTextVariant.TitleSection, lines = 2)
                NuvioText(text = body, variant = NuvioTextVariant.BodySmall, tone = NuvioTone.Secondary, lines = 4)
                Row(
                    Modifier.fillMaxWidth().focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12, Alignment.End),
                ) {
                    if (secondaryLabel != null && onSecondary != null) {
                        NuvioButton(
                            label = secondaryLabel,
                            kind = NuvioButtonKind.Standard,
                            compact = true,
                            focusRequester = secondaryFocus,
                            onClick = onSecondary,
                        )
                    }
                    NuvioButton(
                        label = primaryLabel,
                        kind = NuvioButtonKind.Standard,
                        compact = true,
                        focusRequester = primaryFocus,
                        onClick = onPrimary,
                    )
                }
            }
        }
    }
}

@Composable
fun NuvioEpgGridHeader(
    winStartMs: Long,
    spanMinutes: Long,
    stepMinutes: Long,
    nowMs: Long,
    timeFmt: SimpleDateFormat,
    dayFmt: SimpleDateFormat,
    snapHalfHour: (Long) -> Long,
    modifier: Modifier = Modifier,
) {
    val p = NuvioColor
    val totalMs = spanMinutes * 60_000L
    val isDifferentDay = abs(winStartMs - nowMs) > 6 * 3_600_000L
    Row(
        modifier.fillMaxWidth().height(22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(NuvioSize.EpgChannelCol), contentAlignment = Alignment.CenterStart) {
            NuvioText(
                text = if (isDifferentDay) dayFmt.format(Date(winStartMs)) else stringResource(R.string.nuvio_epg_now),
                variant = NuvioTextVariant.CaptionRegular,
                tone = if (isDifferentDay) NuvioTone.Archive else NuvioTone.Secondary,
                lines = 1,
                modifier = Modifier.padding(start = NuvioSpacing.Space8),
            )
        }
        Spacer(Modifier.width(NuvioSpacing.Space8))
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            val dpPerMs = maxWidth.value / totalMs.toFloat()
            val ticks = remember(winStartMs, spanMinutes, stepMinutes) {
                val firstTick = snapHalfHour(winStartMs)
                val out = ArrayList<Long>(6)
                var t = firstTick
                val end = winStartMs + totalMs
                while (t < end - 10 * 60_000L) {
                    if (t >= winStartMs - 60_000L) out.add(t)
                    t += stepMinutes * 60_000L
                }
                out
            }
            for (tick in ticks) {
                val offsetDp = ((tick - winStartMs).coerceAtLeast(0L) * dpPerMs).dp
                NuvioText(
                    text = timeFmt.format(Date(tick)),
                    variant = NuvioTextVariant.CaptionRegular,
                    tone = NuvioTone.Secondary,
                    lines = 1,
                    modifier = Modifier.offset(x = offsetDp),
                )
            }
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(NuvioSize.Stroke1)
                    .background(p.line),
            )
            if (nowMs in winStartMs..(winStartMs + totalMs)) {
                val nowDp = ((nowMs - winStartMs) * dpPerMs).dp
                Box(
                    Modifier
                        .offset(x = nowDp - 3.dp)
                        .size(6.dp)
                        .align(Alignment.BottomStart)
                        .clip(CircleShape)
                        .background(p.live),
                )
                Box(
                    Modifier
                        .offset(x = nowDp)
                        .width(NuvioSize.Stroke2)
                        .height(10.dp)
                        .align(Alignment.BottomStart)
                        .background(p.live),
                )
            }
        }
    }
}

enum class NuvioPlayerMode { LIVE, DELAY, ARCHIVE, LEANBACK }

/**
 * Pionowy przełącznik kanałów po lewej stronie `.n-pc--switch` 1:1 z `NiuniaLivePlayer.kt`:
 * `▲ (26dp)` + `logo / nazwa (56dp)` + `▼ (26dp)`, `width = 110.dp`.
 * `Góra`/`Dół` natychmiast przełącza kanał, `OK` otwiera szybką listę kanałów.
 */
@Composable
fun NuvioChannelSwitch(
    channelName: String,
    channelLogoUrl: String?,
    onPrevChannel: () -> Unit,
    onNextChannel: () -> Unit,
    onOpenMiniGuide: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    val p = NuvioColor
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(NuvioRadius.Radius16)
    val bg = if (focused) p.fill24 else Color.Transparent
    val stroke = if (focused) p.lineStrong else p.line
    val iconColor = if (focused) p.white else p.text70

    Column(
        modifier
            .width(110.dp)
            .clip(shape)
            .background(bg)
            .border(NuvioSize.Stroke1, stroke, shape)
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    when (ev.key) {
                        Key.DirectionUp -> {
                            onPrevChannel()
                            return@onPreviewKeyEvent true
                        }
                        Key.DirectionDown -> {
                            onNextChannel()
                            return@onPreviewKeyEvent true
                        }
                        else -> Unit
                    }
                }
                false
            }
            .nuvioOk(focusRequester = focusRequester, onFocus = { focused = it }) { onOpenMiniGuide() }
            .padding(horizontal = NuvioSpacing.Space8, vertical = NuvioSpacing.Space4),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.height(26.dp), contentAlignment = Alignment.Center) {
            NuvioIcon("chevron-up", tint = iconColor, size = NuvioSize.Icon20)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(56.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (!channelLogoUrl.isNullOrBlank()) {
                NuvioMedia(
                    src = channelLogoUrl,
                    alt = channelName,
                    modifier = Modifier.size(width = 88.dp, height = 44.dp),
                    contentScale = ContentScale.Fit,
                )
            } else {
                NuvioText(
                    text = channelName,
                    variant = NuvioTextVariant.LabelSmall,
                    tone = NuvioTone.Primary,
                    lines = 2,
                )
            }
        }
        Box(Modifier.height(26.dp), contentAlignment = Alignment.Center) {
            NuvioIcon("chevron-down", tint = iconColor, size = NuvioSize.Icon20)
        }
    }
}

/**
 * Organizm `NPlayerControls` 1:1 z Niunia (`NiuniaLivePlayer.kt`, `PlayerLive.dc.html`,
 * `PlayerLiveDelay.dc.html`, `PlayerLiveArchive.dc.html`, `PlayerLeanback.dc.html`):
 * układ `.n-pc` / `.n-pc--switch` — opcjonalny [NuvioChannelSwitch] po lewej (wyłącznie w LIVE/DELAY),
 * po prawej informacja programu + pasek przycisków akcji nad pełnoszerokościowym [NuvioSeekBar].
 */
@Composable
fun NuvioPlayerControls(
    mode: NuvioPlayerMode,
    seekFraction: Float,
    seekColor: Color,
    seekFocused: Boolean,
    seekFocusRequester: FocusRequester,
    onSeekFocusChange: (Boolean) -> Unit,
    onSeekStep: (Int) -> Unit,
    onSeekOk: () -> Unit,
    startTimeText: String,
    endTimeText: String,
    bufferFraction: Float? = null,
    seekMarkers: List<NuvioSeekMarker> = emptyList(),
    switchContent: (@Composable () -> Unit)? = null,
    infoContent: @Composable ColumnScope.() -> Unit,
    actionsContent: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
    belowSeekContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val showSwitch = switchContent != null && (mode == NuvioPlayerMode.LIVE || mode == NuvioPlayerMode.DELAY)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(if (mode == NuvioPlayerMode.LEANBACK) NuvioSpacing.Space8 else NuvioSpacing.Space16),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (showSwitch) {
                switchContent!!.invoke()
            }
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space16),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space16),
                ) {
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4),
                        content = infoContent,
                    )
                    Row(
                        Modifier.widthIn(max = 520.dp),
                        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                        verticalAlignment = Alignment.CenterVertically,
                        content = actionsContent,
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NuvioText(
                        text = startTimeText,
                        variant = NuvioTextVariant.Caption,
                        tone = NuvioTone.Secondary,
                        lines = 1,
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .focusRequester(seekFocusRequester)
                            .onFocusChanged { onSeekFocusChange(it.isFocused) }
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown) {
                                    when (ev.key) {
                                        Key.DirectionLeft -> {
                                            onSeekStep(-1)
                                            return@onPreviewKeyEvent true
                                        }
                                        Key.DirectionRight -> {
                                            onSeekStep(1)
                                            return@onPreviewKeyEvent true
                                        }
                                        else -> Unit
                                    }
                                }
                                false
                            }
                            .nuvioOk(onFocus = onSeekFocusChange) { onSeekOk() },
                    ) {
                        NuvioSeekBar(
                            fraction = seekFraction,
                            color = seekColor,
                            focused = seekFocused,
                            bufferFraction = bufferFraction,
                            markers = seekMarkers,
                        )
                    }
                    NuvioText(
                        text = endTimeText,
                        variant = NuvioTextVariant.Caption,
                        tone = if (mode == NuvioPlayerMode.LIVE) NuvioTone.Live else NuvioTone.Primary,
                        lines = 1,
                    )
                }
            }
        }
        if (belowSeekContent != null) {
            belowSeekContent()
        }
    }
}

// ================================================================ NRatings (OKLab, NiuniaRatings.kt)

data class NuvioScore(val source: String, val value10: Double, val label: String)

fun nuvioAverageScore(scores: List<NuvioScore>): Double? =
    if (scores.isEmpty()) null else Math.round(scores.sumOf { it.value10 } / scores.size * 10.0) / 10.0

fun nuvioScoreText(v: Double): String = String.format(Locale("pl", "PL"), "%.1f", v)

@Composable
fun nuvioRatingColor(v: Double): Color {
    val p = NuvioColor
    val stops = listOf(4.0 to p.rating1, 5.5 to p.rating2, 7.0 to p.rating3, 8.5 to p.rating4)
    if (v <= stops.first().first) return stops.first().second
    if (v >= stops.last().first) return stops.last().second
    val i = stops.indexOfLast { it.first <= v }
    val (a, ca) = stops[i]
    val (b, cb) = stops[i + 1]
    return oklabMix(ca, cb, ((v - a) / (b - a)).toFloat())
}

private fun srgbLin(c: Float) = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
private fun srgbGam(c: Float) = if (c <= 0.0031308f) 12.92f * c else 1.055f * c.pow(1f / 2.4f) - 0.055f
private fun toOklab(c: Color): FloatArray {
    val r = srgbLin(c.red)
    val g = srgbLin(c.green)
    val b = srgbLin(c.blue)
    val l = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
    val m = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
    val s = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
    return floatArrayOf(
        0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s,
        1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s,
        0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s,
    )
}

private fun oklabMix(a: Color, b: Color, t: Float): Color {
    val x = toOklab(a)
    val y = toOklab(b)
    val lCap = x[0] + (y[0] - x[0]) * t
    val aCap = x[1] + (y[1] - x[1]) * t
    val bCap = x[2] + (y[2] - x[2]) * t
    val l = (lCap + 0.3963377774f * aCap + 0.2158037573f * bCap).pow(3)
    val m = (lCap - 0.1055613458f * aCap - 0.0638541728f * bCap).pow(3)
    val s = (lCap - 0.0894841775f * aCap - 1.2914855480f * bCap).pow(3)
    fun clamp(v: Float) = srgbGam(v).coerceIn(0f, 1f)
    return Color(
        clamp(4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s),
        clamp(-1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s),
        clamp(-0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s),
    )
}

@Composable
fun NuvioRatingAverage(scores: List<NuvioScore>, modifier: Modifier = Modifier) {
    val p = NuvioColor
    val avg = nuvioAverageScore(scores) ?: return
    val text = nuvioScoreText(avg)
    val bg = nuvioRatingColor(avg)
    val desc = scores.joinToString(", ") { "${it.source} ${it.label}" }
    Row(
        modifier
            .height(NuvioSize.TagH)
            .clip(RoundedCornerShape(NuvioRadius.Radius6))
            .background(bg)
            .padding(horizontal = 6.dp)
            .semantics { contentDescription = "$text ($desc)" },
        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NuvioIcon("star", tint = p.onFocus, size = 12.dp)
        Text(text, style = NuvioType.Caption, color = p.onFocus, maxLines = 1)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun NuvioRatingsRow(scores: List<NuvioScore>, modifier: Modifier = Modifier) {
    if (scores.isEmpty()) return
    val p = NuvioColor
    androidx.compose.foundation.layout.FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
        verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
    ) {
        scores.forEach { s ->
            val bg = nuvioRatingColor(s.value10)
            Row(
                horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(s.source, style = NuvioType.CaptionRegular, color = p.text70, maxLines = 1)
                Row(
                    Modifier
                        .height(NuvioSize.TagH)
                        .clip(RoundedCornerShape(NuvioRadius.Radius6))
                        .background(bg)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(s.label.replace('.', ','), style = NuvioType.Caption, color = p.onFocus, maxLines = 1)
                }
            }
        }
    }
}
