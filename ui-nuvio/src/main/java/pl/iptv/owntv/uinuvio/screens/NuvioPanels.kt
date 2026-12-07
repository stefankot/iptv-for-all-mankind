package pl.iptv.owntv.uinuvio.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay
import pl.iptv.owntv.uinuvio.R
import pl.iptv.owntv.uinuvio.catchup.NuvioCatchupDepth
import pl.iptv.owntv.uinuvio.ds.NuvioButton
import pl.iptv.owntv.uinuvio.ds.NuvioButtonKind
import pl.iptv.owntv.uinuvio.ds.NuvioColor
import pl.iptv.owntv.uinuvio.ds.NuvioDivider
import pl.iptv.owntv.uinuvio.ds.NuvioListRow
import pl.iptv.owntv.uinuvio.ds.NuvioPanelOverlay
import pl.iptv.owntv.uinuvio.ds.NuvioRowKind
import pl.iptv.owntv.uinuvio.ds.NuvioSize
import pl.iptv.owntv.uinuvio.ds.NuvioSpacing
import pl.iptv.owntv.uinuvio.ds.NuvioTag
import pl.iptv.owntv.uinuvio.ds.NuvioTagKind
import pl.iptv.owntv.uinuvio.ds.NuvioText
import pl.iptv.owntv.uinuvio.ds.NuvioTextVariant
import pl.iptv.owntv.uinuvio.ds.NuvioTone
import pl.iptv.owntv.uinuvio.ds.NuvioTrailing
import pl.iptv.owntv.uinuvio.ds.nuvioPanelTrap
import pl.iptv.owntv.uinuvio.engine.NuvioAiring
import pl.iptv.owntv.uinuvio.engine.NuvioCategory
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioCountryDetector
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioMyListEntry
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import pl.iptv.owntv.uinuvio.engine.NuvioTrackOption
import pl.iptv.owntv.uinuvio.engine.VodMatch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun NuvioChannelOptionsPanel(
    channel: NuvioChannel,
    isFavorite: Boolean,
    hiddenCount: Int,
    repo: NuvioEngineRepository,
    stateStore: NuvioStateStore,
    catchupDepth: NuvioCatchupDepth,
    onToggleFavorite: () -> Unit,
    onPlayLive: () -> Unit,
    onPlayArchive: (NuvioProgramme) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = NuvioColor
    BackHandler(onBack = onDismiss)
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(channel.id) {
        delay(60L)
        runCatching { firstFocus.requestFocus() }
    }

    var scheduleOpen by remember(channel.id) { mutableStateOf(false) }
    var selectedDayOffset by remember(channel.id) { mutableIntStateOf(0) }
    var epgOpen by remember(channel.id) { mutableStateOf(false) }

    val realDays = remember(channel.id) {
        if (channel.catchup) catchupDepth.realDaysFor(channel).coerceIn(1, 21) else 0
    }
    val dayFmt = remember { SimpleDateFormat("EEE dd.MM", Locale("pl")) }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    val dayProgrammes by produceState<List<NuvioProgramme>>(
        emptyList(),
        channel.id,
        scheduleOpen,
        selectedDayOffset,
    ) {
        if (!scheduleOpen) {
            value = emptyList()
            return@produceState
        }
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, selectedDayOffset)
        }
        val start = cal.timeInMillis
        val end = start + 86_400_000L
        value = repo.loadGuideRow(channel, start, end, withDescription = false)
    }

    val epgCandidates by produceState<List<Triple<String, String, String?>>>(emptyList(), channel.id, epgOpen) {
        if (!epgOpen) {
            value = emptyList()
            return@produceState
        }
        val nowMs = System.currentTimeMillis()
        value = repo.findEpgCandidatesForChannel(channel.name).map { (epgId, candName) ->
            val preview = repo.loadGuideRow(
                channel = channel.copy(id = -100_000L - (epgId.hashCode().toLong() and 0x7FFFFFFFL), name = candName, epgChannelId = epgId),
                fromMs = nowMs - 14_400_000L,
                toMs = nowMs + 14_400_000L,
                withDescription = false,
            ).firstOrNull { it.isLiveAt(nowMs) }?.title
            Triple(epgId, candName, preview)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(p.scrim)
            .nuvioPanelTrap(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        NuvioPanelOverlay(
            title = stringResource(R.string.nuvio_options_title, channel.displayName),
            modifier = Modifier.fillMaxHeight(),
            width = NuvioSize.DialogW,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (channel.catchup && realDays > 0) {
                    NuvioTag(stringResource(R.string.nuvio_catchup_archive_days, realDays), NuvioTagKind.Archive)
                }
                channel.categoryName?.let { NuvioTag(it, NuvioTagKind.Chip) }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
            ) {
                item {
                    NuvioListRow(
                        label = stringResource(
                            if (isFavorite) R.string.nuvio_options_fav_remove else R.string.nuvio_options_fav_add,
                        ),
                        icon = "heart",
                        trailing = if (isFavorite) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                        focusRequester = firstFocus,
                        onClick = onToggleFavorite,
                    )
                }
                item {
                    NuvioListRow(
                        label = stringResource(R.string.nuvio_options_schedule),
                        supporting = stringResource(R.string.nuvio_options_schedule_sub),
                        icon = "history",
                        trailing = NuvioTrailing.Chevron,
                        selected = scheduleOpen,
                        onClick = { scheduleOpen = !scheduleOpen },
                    )
                }
                if (scheduleOpen) {
                    item {
                        val dayOffsets = remember(realDays) { (2 downTo -realDays).toList() }
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                            contentPadding = PaddingValues(vertical = NuvioSpacing.Space4),
                        ) {
                            items(dayOffsets) { off ->
                                val lbl = when (off) {
                                    1 -> stringResource(R.string.nuvio_day_tomorrow)
                                    0 -> stringResource(R.string.nuvio_day_today)
                                    -1 -> stringResource(R.string.nuvio_day_yesterday)
                                    else -> remember(off) {
                                        val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, off) }
                                        dayFmt.format(c.time)
                                    }
                                }
                                NuvioButton(
                                    label = lbl,
                                    kind = NuvioButtonKind.Chip,
                                    selected = off == selectedDayOffset,
                                    onClick = { selectedDayOffset = off },
                                )
                            }
                        }
                    }
                    if (dayProgrammes.isEmpty()) {
                        item {
                            NuvioText(
                                text = stringResource(R.string.nuvio_guide_empty),
                                variant = NuvioTextVariant.BodySmall,
                                tone = NuvioTone.Secondary,
                                modifier = Modifier.padding(NuvioSpacing.Space8),
                            )
                        }
                    } else {
                        val nowMs = System.currentTimeMillis()
                        itemsIndexed(dayProgrammes, key = { idx, it -> "${it.startMs}_${idx}" }) { _, prog ->
                            val live = prog.isLiveAt(nowMs)
                            val arch = prog.isPastAt(nowMs) && channel.catchup
                            val timeText = "${timeFmt.format(Date(prog.startMs))}–${timeFmt.format(Date(prog.stopMs))}"
                            NuvioListRow(
                                label = prog.title,
                                supporting = listOfNotNull(timeText, prog.episodeLabel).joinToString(" · "),
                                value = when {
                                    live -> stringResource(R.string.nuvio_status_live)
                                    arch -> stringResource(R.string.nuvio_status_archive)
                                    else -> null
                                },
                                enabled = live || arch,
                                kind = NuvioRowKind.Setting,
                                onClick = {
                                    when {
                                        live -> {
                                            onDismiss()
                                            onPlayLive()
                                        }
                                        arch -> {
                                            onDismiss()
                                            onPlayArchive(prog)
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
                item {
                    NuvioListRow(
                        label = stringResource(R.string.nuvio_options_epg_pick),
                        value = stateStore.effectiveEpgId(channel),
                        icon = "calendar",
                        trailing = NuvioTrailing.Chevron,
                        selected = epgOpen,
                        onClick = { epgOpen = !epgOpen },
                    )
                }
                if (epgOpen) {
                    val effective = stateStore.effectiveEpgId(channel)
                    val guideDisabled = stateStore.isGuideDisabled(channel.id)
                    item {
                        NuvioListRow(
                            label = stringResource(R.string.nuvio_options_epg_auto),
                            kind = NuvioRowKind.Tree,
                            depth = 1,
                            trailing = if (!guideDisabled && effective == channel.epgChannelId) NuvioTrailing.Check else NuvioTrailing.None,
                            onClick = {
                                stateStore.setManualEpg(channel.id, null)
                                epgOpen = false
                            },
                        )
                    }
                    item {
                        NuvioListRow(
                            label = stringResource(R.string.nuvio_options_epg_none),
                            kind = NuvioRowKind.Tree,
                            depth = 1,
                            trailing = if (guideDisabled) NuvioTrailing.Check else NuvioTrailing.None,
                            onClick = {
                                stateStore.setManualEpg(channel.id, NuvioStateStore.MANUAL_EPG_NONE)
                                epgOpen = false
                            },
                        )
                    }
                    itemsIndexed(epgCandidates, key = { idx, it -> "${it.first}_$idx" }) { _, (epgId, candName, nowTitle) ->
                        NuvioListRow(
                            label = candName,
                            supporting = nowTitle?.let { stringResource(R.string.nuvio_options_epg_now, it) },
                            value = epgId,
                            kind = NuvioRowKind.Tree,
                            depth = 1,
                            trailing = if (!guideDisabled && effective == epgId) NuvioTrailing.Check else NuvioTrailing.None,
                            onClick = {
                                stateStore.setManualEpg(channel.id, epgId)
                                epgOpen = false
                            },
                        )
                    }
                }
                item { NuvioDivider() }
                item {
                    NuvioListRow(
                        label = stringResource(R.string.nuvio_options_hide_ch),
                        icon = "eye-off",
                        onClick = {
                            stateStore.setChannelHidden(channel.id, true)
                            onDismiss()
                        },
                    )
                }
                if (hiddenCount > 0) {
                    item {
                        NuvioListRow(
                            label = stringResource(R.string.nuvio_options_unhide_all, hiddenCount),
                            icon = "check",
                            onClick = {
                                stateStore.unhideAllChannels()
                                onDismiss()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun NuvioChannelFiltersPanel(
    categories: List<NuvioCategory>,
    disabledIds: Set<Long>,
    onToggleCategory: (Long) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = NuvioColor
    BackHandler(onBack = onDismiss)
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60L)
        runCatching { firstFocus.requestFocus() }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(p.scrim)
            .nuvioPanelTrap(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        NuvioPanelOverlay(
            title = stringResource(R.string.nuvio_filters_title),
            modifier = Modifier.fillMaxHeight(),
            width = NuvioSize.DialogW,
        ) {
            NuvioText(
                text = stringResource(R.string.nuvio_filters_sub),
                variant = NuvioTextVariant.BodySmall,
                tone = NuvioTone.Secondary,
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
            ) {
                item {
                    NuvioListRow(
                        label = stringResource(R.string.nuvio_filters_reset),
                        icon = "restart",
                        focusRequester = firstFocus,
                        onClick = onReset,
                    )
                }
                items(categories, key = { it.id }) { cat ->
                    val enabled = cat.id !in disabledIds
                    NuvioListRow(
                        label = cat.name,
                        count = if (cat.channelCount > 0) cat.channelCount.toString() else "",
                        kind = NuvioRowKind.Setting,
                        trailing = if (enabled) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                        onClick = { onToggleCategory(cat.id) },
                    )
                }
            }
        }
    }
}

@Composable
fun NuvioProgrammePanel(
    channel: NuvioChannel,
    programme: NuvioProgramme,
    repo: NuvioEngineRepository,
    stateStore: NuvioStateStore,
    catchupDepth: NuvioCatchupDepth,
    inMyListInitial: Boolean,
    onPlayLive: (NuvioChannel) -> Unit,
    onPlayArchive: (NuvioChannel, NuvioProgramme) -> Unit,
    onOpenVod: ((VodMatch) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val p = NuvioColor
    BackHandler(onBack = onDismiss)
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(programme.startMs) {
        delay(60L)
        runCatching { firstFocus.requestFocus() }
    }

    var inFavorites by remember(programme.title) { mutableStateOf(stateStore.isFollowingShow(programme.title)) }
    val nowMs = System.currentTimeMillis()
    val timeFmt = remember { SimpleDateFormat("EEE HH:mm", Locale("pl")) }
    val hoursLeft = remember(channel.id, programme.startMs) { catchupDepth.hoursLeft(channel, programme, nowMs) }

    val airings by produceState<List<NuvioAiring>>(emptyList(), programme.title, channel.id) {
        value = repo.findAiringsForTitle(
            title = programme.title,
            fromMs = nowMs - 7L * 86_400_000L,
            toMs = nowMs + 3L * 86_400_000L,
            limit = 20,
        )
    }

    val vodMatch by produceState<VodMatch?>(null, programme.title) {
        value = repo.resolveVodMatch(programme)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(p.scrim)
            .nuvioPanelTrap(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        NuvioPanelOverlay(
            title = programme.title,
            modifier = Modifier.fillMaxHeight(),
            width = NuvioSize.DialogW,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NuvioText(channel.displayName, variant = NuvioTextVariant.LabelSmall, tone = NuvioTone.Secondary, lines = 1)
                if (programme.hasSubtitles) NuvioTag(stringResource(R.string.nuvio_a11y_subtitles), NuvioTagKind.Accessibility)
                if (programme.hasAudioDescription) NuvioTag(stringResource(R.string.nuvio_a11y_ad), NuvioTagKind.Accessibility)
                if (programme.hasSignLanguage) NuvioTag(stringResource(R.string.nuvio_a11y_sl), NuvioTagKind.Accessibility)
                if (hoursLeft != null && hoursLeft < 25) {
                    NuvioTag(stringResource(R.string.nuvio_catchup_left_hours, hoursLeft), NuvioTagKind.BadgeStrong)
                }
            }
            programme.description?.takeIf { it.isNotBlank() }?.let { desc ->
                NuvioText(desc, variant = NuvioTextVariant.BodySmall, tone = NuvioTone.Secondary, lines = 4)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8)) {
                val liveNow = programme.isLiveAt(nowMs)
                val pastArch = programme.isPastAt(nowMs) && channel.catchup
                if (liveNow || pastArch) {
                    NuvioButton(
                        label = stringResource(R.string.nuvio_endcard_play),
                        icon = "play",
                        focusRequester = firstFocus,
                        onClick = {
                            onDismiss()
                            if (liveNow) onPlayLive(channel) else onPlayArchive(channel, programme)
                        },
                    )
                }
                NuvioButton(
                    label = stringResource(if (inFavorites) R.string.nuvio_detail_fav_added else R.string.nuvio_detail_fav_add),
                    icon = if (inFavorites) "check" else "heart",
                    kind = NuvioButtonKind.Chip,
                    selected = inFavorites,
                    focusRequester = if (!liveNow && !pastArch) firstFocus else null,
                    onClick = {
                        inFavorites = stateStore.toggleFollowShow(programme.title)
                    },
                )
            }
            if (vodMatch != null && onOpenVod != null) {
                NuvioButton(
                    label = stringResource(R.string.nuvio_player_watch_vod),
                    icon = "play-small",
                    kind = NuvioButtonKind.Action,
                    onClick = { vodMatch?.let(onOpenVod) },
                )
            }
            NuvioDivider()
            NuvioListRow(label = stringResource(R.string.nuvio_prog_airings), kind = NuvioRowKind.Header, onClick = null)
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
            ) {
                if (airings.isEmpty()) {
                    item {
                        NuvioText(
                            text = stringResource(R.string.nuvio_prog_no_airings),
                            variant = NuvioTextVariant.BodySmall,
                            tone = NuvioTone.Secondary,
                            modifier = Modifier.padding(NuvioSpacing.Space8),
                        )
                    }
                } else {
                    itemsIndexed(airings, key = { idx, it -> "${it.channel.id}_${it.programme.startMs}_$idx" }) { _, airing ->
                        val statusStr = when {
                            airing.isLive -> stringResource(R.string.nuvio_status_live)
                            airing.isArchive -> stringResource(R.string.nuvio_status_archive)
                            else -> stringResource(R.string.nuvio_status_soon)
                        }
                        NuvioListRow(
                            label = "${airing.channel.displayName} · ${airing.programme.title}",
                            supporting = timeFmt.format(Date(airing.programme.startMs)),
                            value = statusStr,
                            kind = NuvioRowKind.Setting,
                            enabled = airing.isLive || airing.isArchive,
                            onClick = {
                                if (airing.isLive) {
                                    onDismiss()
                                    onPlayLive(airing.channel)
                                } else if (airing.isArchive) {
                                    onDismiss()
                                    onPlayArchive(airing.channel, airing.programme)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun NuvioTrackPickerPanel(
    title: String,
    tracks: List<NuvioTrackOption>,
    allowDisable: Boolean,
    onSelect: (Int) -> Unit,
    onDisable: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val p = NuvioColor
    BackHandler(onBack = onDismiss)
    val firstFocus = remember { FocusRequester() }
    val selectedTrackIdx = remember(tracks) { tracks.indexOfFirst { it.selected } }
    val focusDisableRow = allowDisable && onDisable != null && selectedTrackIdx < 0
    val focusTrackIdx = if (!focusDisableRow && tracks.isNotEmpty()) selectedTrackIdx.coerceAtLeast(0) else -1
    val focusCloseFallback = !focusDisableRow && focusTrackIdx < 0

    LaunchedEffect(tracks, allowDisable) {
        delay(60L)
        repeat(3) {
            if (runCatching { firstFocus.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(50L)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(p.scrim)
            .nuvioPanelTrap(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        NuvioPanelOverlay(
            title = title,
            modifier = Modifier.fillMaxHeight(),
            width = NuvioSize.PlayerPanelW,
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
            ) {
                if (allowDisable && onDisable != null) {
                    item {
                        NuvioListRow(
                            label = stringResource(R.string.nuvio_subtitles_off),
                            selected = tracks.none { it.selected },
                            trailing = if (tracks.none { it.selected }) NuvioTrailing.Check else NuvioTrailing.None,
                            focusRequester = if (focusDisableRow) firstFocus else null,
                            onClick = {
                                onDisable()
                                onDismiss()
                            },
                        )
                    }
                }
                itemsIndexed(tracks, key = { idx, t -> "${t.id}_$idx" }) { idx, t ->
                    NuvioListRow(
                        label = t.label,
                        selected = t.selected,
                        trailing = if (t.selected) NuvioTrailing.Check else NuvioTrailing.None,
                        focusRequester = if (idx == focusTrackIdx) firstFocus else null,
                        onClick = {
                            onSelect(t.id)
                            onDismiss()
                        },
                    )
                }
            }
            Spacer(Modifier.height(NuvioSpacing.Space4))
            NuvioListRow(
                label = stringResource(R.string.nuvio_action_close),
                icon = "close",
                focusRequester = if (focusCloseFallback) firstFocus else null,
                onClick = onDismiss,
            )
        }
    }
}

@Composable
fun NuvioCountryPanel(
    preferredCountry: String,
    onlyPreferred: Boolean,
    channelCounts: Map<String, Int> = emptyMap(),
    recentCountries: List<String> = emptyList(),
    onSelectCountry: (String) -> Unit,
    onToggleOnly: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = NuvioColor
    BackHandler(onBack = onDismiss)
    val firstFocus = remember { FocusRequester() }
    var showAllWorld by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(50L)
        runCatching { firstFocus.requestFocus() }
    }
    val plLocale = remember { Locale("pl") }
    fun countryDisplayName(code: String): String {
        val canon = NuvioCountryDetector.canonicalCode(code)
        val raw = Locale("", canon).getDisplayCountry(plLocale).takeIf { it.isNotBlank() && !it.equals(canon, true) }
        return raw ?: canon
    }

    val starterList = remember(recentCountries, channelCounts) {
        val defaults = listOf("PL", "GB", "US", "DE", "FR")
        val popularWithChannels = channelCounts.entries
            .filter { it.key != "ALL" && it.value > 0 }
            .sortedByDescending { it.value }
            .map { it.key }
        val orderedCodes = LinkedHashSet<String>()
        recentCountries.forEach { orderedCodes.add(NuvioCountryDetector.canonicalCode(it)) }
        val activeCanon = NuvioCountryDetector.canonicalCode(preferredCountry)
        if (!activeCanon.equals("ALL", true) && activeCanon.length == 2) orderedCodes.add(activeCanon)
        popularWithChannels.take(5).forEach { orderedCodes.add(it) }
        defaults.forEach { orderedCodes.add(it) }
        listOf("ALL") + orderedCodes.toList()
    }

    val fullWorldList = remember(starterList, channelCounts) {
        val allIso = Locale.getISOCountries().map { it.uppercase(Locale.ROOT) }
        val rest = allIso
            .filter { it !in starterList }
            .sortedWith(
                compareByDescending<String> { channelCounts[it] ?: 0 }
                    .thenBy { countryDisplayName(it).lowercase(plLocale) },
            )
        starterList + rest
    }

    val displayedCodes = if (showAllWorld) fullWorldList else starterList
    val canonicalSelected = if (preferredCountry.equals("ALL", true)) "ALL" else NuvioCountryDetector.canonicalCode(preferredCountry)
    val recentSet = remember(recentCountries) { recentCountries.map { NuvioCountryDetector.canonicalCode(it) }.toSet() }

    Box(
        Modifier
            .fillMaxSize()
            .background(p.scrim)
            .nuvioPanelTrap(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        NuvioPanelOverlay(
            title = stringResource(R.string.nuvio_country_title),
            modifier = Modifier.fillMaxHeight(),
            width = NuvioSize.PanelW,
        ) {
            NuvioText(
                text = stringResource(R.string.nuvio_country_sub),
                variant = NuvioTextVariant.BodySmall,
                tone = NuvioTone.Secondary,
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
            ) {
                itemsIndexed(displayedCodes, key = { _, code -> code }) { idx, code ->
                    val isAll = code == "ALL"
                    val selected = canonicalSelected.equals(code, ignoreCase = true)
                    val label = if (isAll) stringResource(R.string.nuvio_country_all) else countryDisplayName(code)
                    val cnt = channelCounts[code] ?: 0
                    val countText = stringResource(R.string.nuvio_country_channels_count, cnt)
                    val sup = if (!isAll && code in recentSet) stringResource(R.string.nuvio_country_recent) else null
                    NuvioListRow(
                        label = label,
                        supporting = sup,
                        count = countText,
                        selected = selected,
                        trailing = if (selected) NuvioTrailing.Check else NuvioTrailing.None,
                        focusRequester = if (selected || (idx == 0 && displayedCodes.none { it.equals(canonicalSelected, true) })) firstFocus else null,
                        onClick = {
                            onSelectCountry(code)
                            if (isAll) onDismiss()
                        },
                    )
                }
                if (!showAllWorld) {
                    val extraCount = (fullWorldList.size - starterList.size).coerceAtLeast(1)
                    item {
                        NuvioListRow(
                            label = stringResource(R.string.nuvio_country_more, extraCount),
                            icon = "globe",
                            trailing = NuvioTrailing.Chevron,
                            onClick = { showAllWorld = true },
                        )
                    }
                }
                if (!preferredCountry.equals("ALL", ignoreCase = true)) {
                    item { NuvioDivider() }
                    item {
                        NuvioListRow(
                            label = stringResource(R.string.nuvio_country_only),
                            icon = "filter",
                            trailing = if (onlyPreferred) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                            onClick = onToggleOnly,
                        )
                    }
                }
            }
            Spacer(Modifier.height(NuvioSpacing.Space4))
        }
    }
}

@Composable
fun NuvioTileActionPanel(
    tile: pl.iptv.owntv.uinuvio.engine.NuvioTile,
    isFollowed: Boolean,
    onPlay: () -> Unit,
    onOpenDetail: (() -> Unit)?,
    onToggleFollow: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val p = NuvioColor
    BackHandler(onBack = onDismiss)
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(50L)
        runCatching { firstFocus.requestFocus() }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(p.scrim)
            .nuvioPanelTrap(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        NuvioPanelOverlay(
            title = tile.programme?.title ?: tile.channel.displayName,
            modifier = Modifier.fillMaxHeight(),
            width = NuvioSize.PanelW,
        ) {
            NuvioText(
                text = tile.channel.displayName,
                variant = NuvioTextVariant.BodySmall,
                tone = NuvioTone.Secondary,
            )
            NuvioListRow(
                label = stringResource(
                    if (tile.mark == pl.iptv.owntv.uinuvio.engine.NuvioTileMark.ARCHIVE ||
                        tile.mark == pl.iptv.owntv.uinuvio.engine.NuvioTileMark.RESUME
                    ) R.string.nuvio_detail_watch_archive else R.string.nuvio_detail_watch_live,
                ),
                icon = "play",
                focusRequester = firstFocus,
                onClick = { onDismiss(); onPlay() },
            )
            if (onOpenDetail != null) {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_detail_info),
                    icon = "info",
                    onClick = { onDismiss(); onOpenDetail() },
                )
            }
            if (onToggleFollow != null) {
                NuvioListRow(
                    label = stringResource(
                        if (isFollowed) R.string.nuvio_detail_following else R.string.nuvio_detail_follow,
                    ),
                    icon = "heart",
                    onClick = onToggleFollow,
                )
            }
            Spacer(Modifier.weight(1f))
            NuvioListRow(
                label = stringResource(R.string.nuvio_action_close),
                icon = "close",
                onClick = onDismiss,
            )
        }
    }
}
