package pl.iptv.owntv.uinuvio.screens

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import pl.iptv.owntv.ext.automation.ExtUiBenchBus
import pl.iptv.owntv.uinuvio.R
import pl.iptv.owntv.uinuvio.catchup.NuvioCatchupDepth
import pl.iptv.owntv.uinuvio.catchup.NuvioCoverResolver
import pl.iptv.owntv.uinuvio.ds.NuvioButton
import pl.iptv.owntv.uinuvio.ds.NuvioButtonKind
import pl.iptv.owntv.uinuvio.ds.NuvioCardStatus
import pl.iptv.owntv.uinuvio.ds.NuvioClock
import pl.iptv.owntv.uinuvio.ds.NuvioColor
import pl.iptv.owntv.uinuvio.ds.NuvioFocusStyle
import pl.iptv.owntv.uinuvio.ds.NuvioGradient
import pl.iptv.owntv.uinuvio.ds.NuvioIcon
import pl.iptv.owntv.uinuvio.ds.NuvioMedia
import pl.iptv.owntv.uinuvio.ds.NuvioMediaCard
import pl.iptv.owntv.uinuvio.ds.NuvioRadius
import pl.iptv.owntv.uinuvio.ds.NuvioRowStatus
import pl.iptv.owntv.uinuvio.ds.NuvioSize
import pl.iptv.owntv.uinuvio.ds.NuvioSpacing
import pl.iptv.owntv.uinuvio.ds.NuvioSurface
import pl.iptv.owntv.uinuvio.ds.NuvioSurfaceKind
import pl.iptv.owntv.uinuvio.ds.NuvioTag
import pl.iptv.owntv.uinuvio.ds.NuvioTagKind
import pl.iptv.owntv.uinuvio.ds.NuvioText
import pl.iptv.owntv.uinuvio.ds.NuvioTextVariant
import pl.iptv.owntv.uinuvio.ds.NuvioTone
import pl.iptv.owntv.uinuvio.ds.nuvioFocusLook
import pl.iptv.owntv.uinuvio.ds.nuvioOk
import pl.iptv.owntv.uinuvio.engine.NuvioCategory
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioPlaybackBridge
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import pl.iptv.owntv.uinuvio.engine.NuvioTile
import pl.iptv.owntv.uinuvio.engine.NuvioTileMark
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val FILTER_ALL = -1L
private const val FILTER_FAV = -2L
private const val FILTER_CONTINUE = -3L
private const val PAGE_CHANNELS = 80
private const val EPG_WINDOW_MINUTES = 105L
private const val EPG_SLOT_MINUTES = 30f

@Composable
fun NuvioLiveTvScreen(
    repo: NuvioEngineRepository,
    stateStore: NuvioStateStore,
    bridge: NuvioPlaybackBridge,
    catchupDepth: NuvioCatchupDepth,
    coverResolver: NuvioCoverResolver,
    onFirstContentReady: () -> Unit,
    onOpenDiscover: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenRecents: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSources: () -> Unit,
    onPlayLive: (NuvioChannel, List<NuvioChannel>) -> Unit,
    onPlayArchive: (NuvioChannel, NuvioProgramme, Long) -> Unit,
    onBack: () -> Unit,
) {
    val p = NuvioColor
    val screenStartMs = remember { SystemClock.elapsedRealtime() }
    val prefs by stateStore.prefs.collectAsStateWithLifecycle()
    val snap by bridge.snapshot.collectAsStateWithLifecycle()
    val favIds by bridge.favoriteChannelIds.collectAsStateWithLifecycle()
    val disabledCats by stateStore.disabledCategoryIds.collectAsStateWithLifecycle()
    val hiddenChannels by stateStore.hiddenChannelIds.collectAsStateWithLifecycle()
    val unavailableUntil by stateStore.unavailableUntil.collectAsStateWithLifecycle()

    var sourceIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var categories by remember { mutableStateOf<List<NuvioCategory>>(emptyList()) }
    var pendingFilterId by remember { mutableLongStateOf(FILTER_ALL) }
    var activeFilterId by remember { mutableLongStateOf(FILTER_ALL) }
    var dayOffset by remember { mutableIntStateOf(0) }
    var dayPickerOpen by remember { mutableStateOf(false) }
    var filtersOpen by remember { mutableStateOf(false) }
    var optionsChannel by remember { mutableStateOf<NuvioChannel?>(null) }
    var programmeSheet by remember { mutableStateOf<Pair<NuvioChannel, NuvioProgramme>?>(null) }

    var loadingChannels by remember { mutableStateOf(true) }
    var hasMoreChannels by remember { mutableStateOf(true) }
    var channels by remember { mutableStateOf<List<NuvioChannel>>(emptyList()) }
    var railTiles by remember { mutableStateOf<List<NuvioTile>>(emptyList()) }
    val rowGuides = remember { mutableStateMapOf<Long, List<NuvioProgramme>>() }
    var selectedChannel by remember { mutableStateOf<NuvioChannel?>(null) }
    var selectedProgramme by remember { mutableStateOf<NuvioProgramme?>(null) }
    var reportedReady by remember { mutableStateOf(false) }

    val gridListState = rememberLazyListState()
    val initialChannelFocus = remember { FocusRequester() }
    var initialFocused by remember { mutableStateOf(false) }
    var nowMsTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var guidesWindowStartMs by remember { mutableLongStateOf(0L) }
    val dayFmt = remember { SimpleDateFormat("EEE d", Locale("pl")) }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMsTick = System.currentTimeMillis()
        }
    }

    BackHandler {
        when {
            programmeSheet != null -> programmeSheet = null
            optionsChannel != null -> optionsChannel = null
            filtersOpen -> filtersOpen = false
            dayPickerOpen -> dayPickerOpen = false
            else -> onBack()
        }
    }

    // 300 ms debounce przy szybkim przewijaniu kategorii pilotem.
    LaunchedEffect(pendingFilterId) {
        if (pendingFilterId == activeFilterId) return@LaunchedEffect
        delay(300L)
        activeFilterId = pendingFilterId
    }

    // Natychmiastowe wczytanie zapisanego paska kafelkow z dysku + startowe kanaly.
    LaunchedEffect(Unit) {
        stateStore.ensureLoaded()
        val nowMs = System.currentTimeMillis()
        val cached = stateStore.loadRailCache(0L, "all", nowMs)
        if (cached.isNotEmpty()) {
            railTiles = cached
        }
        val srcs = repo.activeSources().map { it.id }
        sourceIds = srcs
        categories = repo.loadCategories(srcs)
    }

    // Ladowanie okna kanalow dla aktualnego filtra.
    LaunchedEffect(sourceIds, activeFilterId, disabledCats, hiddenChannels, favIds) {
        if (sourceIds.isEmpty()) {
            channels = emptyList()
            loadingChannels = false
            if (!reportedReady) {
                reportedReady = true
                onFirstContentReady()
            }
            return@LaunchedEffect
        }
        loadingChannels = true
        val catArg = if (activeFilterId > 0L) activeFilterId else null
        val onlyIds = when (activeFilterId) {
            FILTER_FAV -> favIds.take(160)
            FILTER_CONTINUE -> stateStore.resumes.value.filter { it.started }.map { it.channelId }.distinct().take(60)
            else -> null
        }
        if (activeFilterId == FILTER_FAV && onlyIds.isNullOrEmpty() || activeFilterId == FILTER_CONTINUE && onlyIds.isNullOrEmpty()) {
            channels = emptyList()
            hasMoreChannels = false
            loadingChannels = false
            return@LaunchedEffect
        }
        val firstBatch = repo.loadChannelsWindow(
            sourceIds = sourceIds,
            categoryId = catArg,
            onlyChannelIds = onlyIds,
            offset = 0,
            limit = PAGE_CHANNELS,
        )
        channels = firstBatch
        hasMoreChannels = firstBatch.size == PAGE_CHANNELS && onlyIds == null
        loadingChannels = false

        if (selectedChannel == null || firstBatch.none { it.id == selectedChannel?.id }) {
            selectedChannel = firstBatch.firstOrNull()
        }

        if (!reportedReady) {
            reportedReady = true
            val dt = SystemClock.elapsedRealtime() - screenStartMs
            ExtUiBenchBus.recordMetric("guide_first_render_ms", dt, "channels=${firstBatch.size}")
            onFirstContentReady()
        }
        if (!initialFocused && firstBatch.isNotEmpty()) {
            initialFocused = true
            delay(80L)
            runCatching { initialChannelFocus.requestFocus() }
        }

        // Odswiez gorny pasek kafelkow "Teraz" dla biezacego filtra (zakaz cachowania pustego wyniku).
        val nowMs = System.currentTimeMillis()
        val sampleForRail = firstBatch.take(18)
        val builtTiles = ArrayList<NuvioTile>(sampleForRail.size)
        for (ch in sampleForRail) {
            val progs = repo.loadGuideRow(ch, nowMs - 300_000L, nowMs + 600_000L, withDescription = true)
            val live = progs.firstOrNull { it.isLiveAt(nowMs) }
            if (live != null) {
                val cover = coverResolver.cachedCoverOrNull(live)
                builtTiles.add(
                    NuvioTile(
                        channel = ch,
                        programme = live,
                        mark = NuvioTileMark.LIVE,
                        progress = live.progressAt(nowMs),
                        resolvedImageUrl = cover,
                    ),
                )
            }
        }
        if (builtTiles.isNotEmpty()) {
            railTiles = builtTiles
            val filterKey = if (activeFilterId > 0L) "cat_$activeFilterId" else "all"
            stateStore.saveRailCache(0L, filterKey, builtTiles)

            // Kaskadowe dociagniecie okladek TMDB/AIO dla kafelkow bez obrazu EPG (Semaphore(3) w NuvioCoverResolver).
            val updated = builtTiles.toMutableList()
            var anyChanged = false
            for (idx in updated.indices) {
                val tile = updated[idx]
                val pr = tile.programme ?: continue
                if (tile.resolvedImageUrl.isNullOrBlank()) {
                    val resolved = coverResolver.resolveCover(tile.channel, pr)
                    if (!resolved.isNullOrBlank()) {
                        updated[idx] = tile.copy(resolvedImageUrl = resolved)
                        anyChanged = true
                    }
                }
            }
            if (anyChanged) {
                val snapshotUpdated = updated.toList()
                railTiles = snapshotUpdated
                stateStore.saveRailCache(0L, filterKey, snapshotUpdated)
            }
        }
    }

    // Dociaganie kolejnych stron kanalow przy zblizeniu sie do konca listy.
    val nearEnd by remember {
        derivedStateOf {
            val last = gridListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            hasMoreChannels && !loadingChannels && channels.isNotEmpty() && last >= channels.size - 14
        }
    }
    LaunchedEffect(nearEnd, channels.size) {
        if (!nearEnd) return@LaunchedEffect
        val catArg = if (activeFilterId > 0L) activeFilterId else null
        val more = repo.loadChannelsWindow(
            sourceIds = sourceIds,
            categoryId = catArg,
            offset = channels.size,
            limit = PAGE_CHANNELS,
        )
        if (more.isEmpty()) {
            hasMoreChannels = false
        } else {
            channels = (channels + more).distinctBy { it.id }
            hasMoreChannels = more.size == PAGE_CHANNELS
        }
    }

    val windowStartMs = remember(dayOffset) {
        val now = System.currentTimeMillis()
        if (dayOffset == 0) {
            val cal = Calendar.getInstance().apply {
                timeInMillis = now
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                val min = get(Calendar.MINUTE)
                set(Calendar.MINUTE, if (min < 30) 0 else 30)
            }
            cal.timeInMillis - 15 * 60_000L
        } else {
            val cal = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, dayOffset)
                set(Calendar.HOUR_OF_DAY, 19)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            cal.timeInMillis
        }
    }
    val windowEndMs = windowStartMs + EPG_WINDOW_MINUTES * 60_000L

    // Dogrywanie wierszy EPG widocznych w oknie przewijania z debounce i jednym zapisem zbiorczym.
    val firstVisibleIdx by remember { derivedStateOf { gridListState.firstVisibleItemIndex } }
    LaunchedEffect(firstVisibleIdx, channels, windowStartMs) {
        if (guidesWindowStartMs != windowStartMs) {
            rowGuides.clear()
            guidesWindowStartMs = windowStartMs
        }
        if (rowGuides.isNotEmpty()) {
            delay(90L)
        }
        val slice = channels.drop((firstVisibleIdx - 2).coerceAtLeast(0)).take(16)
        val missing = slice.filter { it.id !in rowGuides }
        if (missing.isEmpty()) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            HashMap<Long, List<NuvioProgramme>>(missing.size).apply {
                for (ch in missing) {
                    put(ch.id, repo.loadGuideRow(ch, windowStartMs, windowEndMs, withDescription = true))
                }
            }
        }
        rowGuides.putAll(loaded)
        val cur = selectedChannel
        if (cur != null && selectedProgramme == null) {
            val progs = rowGuides[cur.id].orEmpty()
            val now = nowMsTick
            selectedProgramme = progs.firstOrNull { it.isLiveAt(now) } ?: progs.firstOrNull()
        }
    }

    val maxCatchupDays = remember(channels) { catchupDepth.maxDaysAcross(channels) }

    Box(Modifier.fillMaxSize().background(p.bg)) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = NuvioSpacing.Space40, vertical = NuvioSpacing.Space20),
            verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
        ) {
            // 1. Gorny pasek nawigacyjny
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val dayLabel = when (dayOffset) {
                    0 -> stringResource(R.string.nuvio_day_today)
                    -1 -> stringResource(R.string.nuvio_day_yesterday)
                    1 -> stringResource(R.string.nuvio_day_tomorrow)
                    else -> remember(dayOffset) {
                        val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, dayOffset) }
                        dayFmt.format(c.time)
                    }
                }
                NuvioButton(label = stringResource(R.string.nuvio_nav_search), icon = "search", kind = NuvioButtonKind.Chip, onClick = {
                    bridge.stopPreview()
                    onOpenSearch()
                })
                NuvioButton(
                    label = dayLabel,
                    icon = "calendar",
                    kind = NuvioButtonKind.Chip,
                    selected = dayOffset != 0 || dayPickerOpen,
                    onClick = { dayPickerOpen = !dayPickerOpen },
                )
                NuvioButton(label = stringResource(R.string.nuvio_nav_discover), icon = "discover", kind = NuvioButtonKind.Chip, onClick = {
                    bridge.stopPreview()
                    onOpenDiscover()
                })
                NuvioButton(label = stringResource(R.string.nuvio_nav_recents), icon = "history", kind = NuvioButtonKind.Chip, onClick = {
                    bridge.stopPreview()
                    onOpenRecents()
                })
                NuvioButton(label = stringResource(R.string.nuvio_nav_settings), icon = "settings", kind = NuvioButtonKind.Chip, onClick = {
                    bridge.stopPreview()
                    onOpenSettings()
                })
                Spacer(Modifier.weight(1f))
                NuvioClock()
            }

            if (dayPickerOpen) {
                val dayOffsets = remember(maxCatchupDays) { ((-maxCatchupDays)..1).toList().reversed() }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                    contentPadding = PaddingValues(vertical = NuvioSpacing.Space4),
                ) {
                    items(dayOffsets) { off ->
                        val lbl = when (off) {
                            0 -> stringResource(R.string.nuvio_day_today)
                            -1 -> stringResource(R.string.nuvio_day_yesterday)
                            1 -> stringResource(R.string.nuvio_day_tomorrow)
                            else -> {
                                val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, off) }
                                dayFmt.format(c.time)
                            }
                        }
                        NuvioButton(
                            label = lbl,
                            kind = NuvioButtonKind.Chip,
                            selected = off == dayOffset,
                            onClick = {
                                dayOffset = off
                                dayPickerOpen = false
                            },
                        )
                    }
                }
            }

            // 2. Podglad 640x360 + Pasek kafelkow "Teraz"
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space20),
                verticalAlignment = Alignment.Top,
            ) {
                val selCh = selectedChannel
                val isUnavailable = selCh != null && (unavailableUntil[selCh.id] ?: 0L) > System.currentTimeMillis()
                NuvioLivePreviewBox(
                    channel = selCh,
                    programme = selectedProgramme,
                    previewEnabled = prefs.previewEnabled,
                    reducedMotion = prefs.reducedMotion,
                    activePreviewChannelId = snap.previewChannelId,
                    isUnavailable = isUnavailable,
                    bridge = bridge,
                    modifier = Modifier.width(420.dp).height(236.dp),
                )

                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                ) {
                    NuvioText(stringResource(R.string.nuvio_discover_live), variant = NuvioTextVariant.TitleShelf, lines = 1)
                    if (railTiles.isEmpty()) {
                        NuvioRowStatus(message = stringResource(if (loadingChannels) R.string.nuvio_rail_loading else R.string.nuvio_rail_no_guide), loading = loadingChannels)
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
                            itemsIndexed(railTiles, key = { idx, it -> "${it.key}_$idx" }) { _, tile ->
                                NuvioMediaCard(
                                    image = tile.resolvedImageUrl ?: tile.programme?.imageUrl,
                                    title = tile.programme?.title ?: tile.channel.displayName,
                                    subtitle = tile.channel.displayName,
                                    width = NuvioSize.LandscapeW,
                                    height = NuvioSize.LandscapeH,
                                    status = if (tile.mark == NuvioTileMark.ARCHIVE) NuvioCardStatus.Archive else NuvioCardStatus.Live,
                                    progress = tile.progress,
                                    logoUrl = tile.channel.logoUrl,
                                    channelFallbackLabel = tile.channel.displayName,
                                    onClick = {
                                        bridge.stopPreview()
                                        onPlayLive(tile.channel, channels)
                                    },
                                    onLongClick = { optionsChannel = tile.channel },
                                )
                            }
                        }
                    }

                    // Pasek szybkich filtrow kategorii + Filtry grup
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                        contentPadding = PaddingValues(top = NuvioSpacing.Space4),
                    ) {
                        item {
                            NuvioButton(
                                label = stringResource(R.string.nuvio_filter_all),
                                kind = NuvioButtonKind.Chip,
                                selected = activeFilterId == FILTER_ALL,
                                onClick = { pendingFilterId = FILTER_ALL; activeFilterId = FILTER_ALL },
                                onFocus = { if (it) pendingFilterId = FILTER_ALL },
                            )
                        }
                        item {
                            NuvioButton(
                                label = stringResource(R.string.nuvio_filter_fav),
                                kind = NuvioButtonKind.Chip,
                                selected = activeFilterId == FILTER_FAV,
                                onClick = { pendingFilterId = FILTER_FAV; activeFilterId = FILTER_FAV },
                                onFocus = { if (it) pendingFilterId = FILTER_FAV },
                            )
                        }
                        item {
                            NuvioButton(
                                label = stringResource(R.string.nuvio_filter_continue),
                                kind = NuvioButtonKind.Chip,
                                selected = activeFilterId == FILTER_CONTINUE,
                                onClick = { pendingFilterId = FILTER_CONTINUE; activeFilterId = FILTER_CONTINUE },
                                onFocus = { if (it) pendingFilterId = FILTER_CONTINUE },
                            )
                        }
                        items(categories.take(25), key = { it.id }) { cat ->
                            if (cat.id !in disabledCats) {
                                NuvioButton(
                                    label = cat.name,
                                    kind = NuvioButtonKind.Chip,
                                    selected = activeFilterId == cat.id,
                                    onClick = { pendingFilterId = cat.id; activeFilterId = cat.id },
                                    onFocus = { if (it) pendingFilterId = cat.id },
                                )
                            }
                        }
                        item {
                            val hiddenCatCount = disabledCats.size
                            NuvioButton(
                                label = if (hiddenCatCount > 0) stringResource(R.string.nuvio_filter_groups_count, hiddenCatCount)
                                else stringResource(R.string.nuvio_filter_groups),
                                icon = "filter",
                                kind = NuvioButtonKind.Chip,
                                onClick = { filtersOpen = true },
                            )
                        }
                    }
                }
            }

            // 3. Siatka EPG (166 dp kolumna kanalow, 220 dp / 30 min, 105 min okno, czerwona linia teraz 2 dp)
            if (!loadingChannels && channels.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = NuvioSpacing.Space20),
                    verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
                ) {
                    NuvioRowStatus(message = stringResource(R.string.nuvio_channels_empty))
                    NuvioButton(label = stringResource(R.string.nuvio_add_source), icon = "plus", onClick = onOpenSources)
                }
            } else {
                val nowMs = nowMsTick
                val slotDpPerMin = NuvioSize.EpgSlotW / EPG_SLOT_MINUTES
                val timelineWidth = slotDpPerMin * EPG_WINDOW_MINUTES.toFloat()
                val fadeLeftBrush = remember(p.bg) { NuvioGradient.epgFadeLeft(p.bg) }
                val fadeRightBrush = remember(p.bg) { NuvioGradient.epgFadeRight(p.bg) }

                LazyColumn(
                    state = gridListState,
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                    contentPadding = PaddingValues(bottom = NuvioSpacing.Space16),
                ) {
                    itemsIndexed(channels, key = { _, ch -> ch.id }) { rowIndex, ch ->
                        val rowProgs = rowGuides[ch.id].orEmpty()
                        val isActiveRow = selectedChannel?.id == ch.id
                        val unavail = (unavailableUntil[ch.id] ?: 0L) > nowMs
                        Row(
                            Modifier.fillMaxWidth().height(NuvioSize.EpgRowH),
                            horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EpgChannelCell(
                                channel = ch,
                                unavailable = unavail,
                                focusRequester = if (rowIndex == 0) initialChannelFocus else null,
                                onFocus = {
                                    selectedChannel = ch
                                    selectedProgramme = rowProgs.firstOrNull { it.isLiveAt(nowMs) } ?: rowProgs.firstOrNull()
                                },
                                onClick = {
                                    bridge.stopPreview()
                                    onPlayLive(ch, channels)
                                },
                                onLongClick = { optionsChannel = ch },
                            )

                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(NuvioSize.EpgCellH)
                                    .clip(RoundedCornerShape(NuvioRadius.Radius16)),
                            ) {
                                if (rowProgs.isEmpty()) {
                                    EpgProgramCell(
                                        channel = ch,
                                        programme = null,
                                        width = timelineWidth,
                                        nowMs = nowMs,
                                        timeFmt = timeFmt,
                                        onFocus = {
                                            selectedChannel = ch
                                            selectedProgramme = null
                                        },
                                        onClick = {
                                            bridge.stopPreview()
                                            onPlayLive(ch, channels)
                                        },
                                        onLongClick = { optionsChannel = ch },
                                    )
                                } else {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4)) {
                                        itemsIndexed(rowProgs, key = { idx, it -> "${it.id}_${it.startMs}_$idx" }) { _, pr ->
                                            val clipStart = maxOf(pr.startMs, windowStartMs)
                                            val clipStop = minOf(pr.stopMs, windowEndMs)
                                            val mins = ((clipStop - clipStart) / 60_000f).coerceAtLeast(12f)
                                            val cellW = (slotDpPerMin * mins).coerceIn(110.dp, timelineWidth)
                                            EpgProgramCell(
                                                channel = ch,
                                                programme = pr,
                                                width = cellW,
                                                nowMs = nowMs,
                                                timeFmt = timeFmt,
                                                onFocus = {
                                                    selectedChannel = ch
                                                    selectedProgramme = pr
                                                },
                                                onClick = {
                                                    when {
                                                        pr.isLiveAt(nowMs) -> {
                                                            bridge.stopPreview()
                                                            onPlayLive(ch, channels)
                                                        }
                                                        pr.isPastAt(nowMs) && ch.catchup -> {
                                                            bridge.stopPreview()
                                                            onPlayArchive(ch, pr, 0L)
                                                        }
                                                        else -> programmeSheet = ch to pr
                                                    }
                                                },
                                                onLongClick = { programmeSheet = ch to pr },
                                            )
                                        }
                                    }
                                }

                                // Czerwona linia bieżącego czasu 2 dp
                                if (nowMs in windowStartMs..windowEndMs) {
                                    val nowMins = (nowMs - windowStartMs) / 60_000f
                                    Box(
                                        Modifier
                                            .offset(x = slotDpPerMin * nowMins)
                                            .width(NuvioSize.Stroke2)
                                            .fillMaxHeight()
                                            .background(p.live),
                                    )
                                }

                                // Krawędziowe gradienty 64 dp + szewrony tylko dla aktywnego wiersza.
                                if (isActiveRow) {
                                    Box(
                                        Modifier
                                            .align(Alignment.CenterStart)
                                            .width(64.dp)
                                            .fillMaxHeight()
                                            .background(fadeLeftBrush),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        NuvioIcon("chevron-left", size = NuvioSize.Icon16, tint = p.text70)
                                    }
                                    Box(
                                        Modifier
                                            .align(Alignment.CenterEnd)
                                            .width(64.dp)
                                            .fillMaxHeight()
                                            .background(fadeRightBrush),
                                        contentAlignment = Alignment.CenterEnd,
                                    ) {
                                        NuvioIcon("chevron-right", size = NuvioSize.Icon16, tint = p.text70)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Panele nalozone na przewodnik
        optionsChannel?.let { ch ->
            NuvioChannelOptionsPanel(
                channel = ch,
                isFavorite = ch.id in favIds,
                hiddenCount = hiddenChannels.size,
                repo = repo,
                stateStore = stateStore,
                catchupDepth = catchupDepth,
                onToggleFavorite = { bridge.toggleFavorite(ch.id) },
                onPlayLive = {
                    bridge.stopPreview()
                    onPlayLive(ch, channels)
                },
                onPlayArchive = { prog ->
                    bridge.stopPreview()
                    onPlayArchive(ch, prog, 0L)
                },
                onDismiss = { optionsChannel = null },
            )
        }
        if (filtersOpen) {
            NuvioChannelFiltersPanel(
                categories = categories,
                disabledIds = disabledCats,
                onToggleCategory = { stateStore.toggleDisabledCategory(it) },
                onReset = { stateStore.resetDisabledCategories() },
                onDismiss = { filtersOpen = false },
            )
        }
        programmeSheet?.let { (ch, pr) ->
            val key = "${ch.id}|${pr.startMs}|${pr.title}"
            NuvioProgrammePanel(
                channel = ch,
                programme = pr,
                repo = repo,
                stateStore = stateStore,
                catchupDepth = catchupDepth,
                inMyListInitial = stateStore.isInMyList(key),
                onPlayLive = { target ->
                    bridge.stopPreview()
                    onPlayLive(target, channels)
                },
                onPlayArchive = { targetCh, targetProg ->
                    bridge.stopPreview()
                    onPlayArchive(targetCh, targetProg, 0L)
                },
                onDismiss = { programmeSheet = null },
            )
        }
    }
}

@Composable
private fun EpgChannelCell(
    channel: NuvioChannel,
    unavailable: Boolean,
    focusRequester: FocusRequester? = null,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val p = NuvioColor
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(NuvioRadius.Radius16)
    Row(
        Modifier
            .width(NuvioSize.EpgChannelCol)
            .height(NuvioSize.EpgCellH)
            .nuvioOk(focusRequester = focusRequester, onFocus = { focused = it; if (it) onFocus() }, onLongClick = onLongClick, onClick = onClick)
            .nuvioFocusLook(NuvioFocusStyle.Fill, focused, shape)
            .clip(shape)
            .background(if (focused) p.focus else p.surface)
            .padding(horizontal = NuvioSpacing.Space12),
        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!channel.logoUrl.isNullOrBlank()) {
            NuvioMedia(
                src = channel.logoUrl,
                alt = channel.displayName,
                modifier = Modifier.size(NuvioSize.Icon24),
                contentScale = ContentScale.Fit,
            )
        }
        Column(Modifier.weight(1f)) {
            NuvioText(
                text = channel.displayName,
                variant = NuvioTextVariant.LabelSmall,
                tone = if (focused) NuvioTone.OnFocus else NuvioTone.Primary,
                lines = 1,
            )
            if (unavailable) {
                NuvioText(
                    text = stringResource(R.string.nuvio_status_unavailable),
                    variant = NuvioTextVariant.CaptionRegular,
                    tone = if (focused) NuvioTone.OnFocus70 else NuvioTone.Live,
                    lines = 1,
                )
            }
        }
    }
}

@Composable
private fun EpgProgramCell(
    channel: NuvioChannel,
    programme: NuvioProgramme?,
    width: androidx.compose.ui.unit.Dp,
    nowMs: Long,
    timeFmt: SimpleDateFormat,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val p = NuvioColor
    var focused by remember { mutableStateOf(false) }
    val live = programme?.isLiveAt(nowMs) == true
    val arch = programme != null && programme.isPastAt(nowMs) && channel.catchup
    val shape = RoundedCornerShape(NuvioRadius.Radius16)
    val bg = when {
        focused -> p.focus
        live -> p.fill24
        else -> p.surface
    }
    NuvioSurface(
        kind = NuvioSurfaceKind.Surface,
        shape = shape,
        modifier = Modifier
            .width(width)
            .height(NuvioSize.EpgCellH)
            .nuvioOk(onFocus = { focused = it; if (it) onFocus() }, onLongClick = onLongClick, onClick = onClick)
            .nuvioFocusLook(NuvioFocusStyle.Fill, focused, shape)
            .border(if (live && !focused) NuvioSize.Stroke1 else 0.dp, if (live && !focused) p.lineStrong else p.bg.copy(alpha = 0f), shape)
            .background(bg, shape)
            .alpha(if (programme != null && programme.isPastAt(nowMs) && !arch) 0.55f else 1f),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = NuvioSpacing.Space12),
            horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NuvioText(
                text = programme?.title ?: stringResource(R.string.nuvio_guide_empty),
                variant = NuvioTextVariant.BodySmall,
                tone = if (focused) NuvioTone.OnFocus else NuvioTone.Primary,
                lines = 1,
                modifier = Modifier.weight(1f),
            )
            if (programme != null) {
                NuvioText(
                    text = timeFmt.format(Date(programme.startMs)),
                    variant = NuvioTextVariant.CaptionRegular,
                    tone = if (focused) NuvioTone.OnFocus70 else NuvioTone.Secondary,
                    lines = 1,
                )
            }
        }
    }
}
