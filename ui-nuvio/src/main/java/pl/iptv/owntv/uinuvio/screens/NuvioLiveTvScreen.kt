package pl.iptv.owntv.uinuvio.screens

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
import pl.iptv.owntv.uinuvio.engine.NuvioAiringKind
import pl.iptv.owntv.uinuvio.engine.NuvioCategory
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioPlaybackBridge
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioShowIdentity
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import pl.iptv.owntv.uinuvio.engine.NuvioTile
import pl.iptv.owntv.uinuvio.engine.NuvioTileMark
import pl.iptv.owntv.uinuvio.engine.NuvioWatchStatus
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private const val FILTER_FAV = -2L
private const val FILTER_CONTINUE = -3L
private const val PAGE_CHANNELS = 80
private const val EPG_WINDOW_MINUTES = 120L
private const val EPG_STEP_MINUTES = 30L
private const val EPG_BUFFER_BEFORE_MS = 12 * 3_600_000L
private const val EPG_BUFFER_AFTER_MS = 24 * 3_600_000L
private const val EPG_EDGE_REFETCH_MS = 3 * 3_600_000L
private const val MAX_FUTURE_DAYS = 3

private fun snapHalfHour(ms: Long): Long {
    val cal = Calendar.getInstance().apply {
        timeInMillis = ms
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        val m = get(Calendar.MINUTE)
        set(Calendar.MINUTE, if (m < 30) 0 else 30)
    }
    return cal.timeInMillis
}

private fun defaultNowWinStart(nowMs: Long): Long = snapHalfHour(nowMs) - 30 * 60_000L

private fun formatResumeOffset(offsetMs: Long): String {
    val totalSec = (offsetMs / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60L
    val s = totalSec % 60L
    return "%d:%02d".format(Locale.ROOT, m, s)
}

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
    onOpenProgramme: (NuvioChannel, NuvioProgramme) -> Unit,
    onPlayLive: (NuvioChannel, List<NuvioChannel>) -> Unit,
    onPlayArchive: (NuvioChannel, NuvioProgramme, Long) -> Unit,
    onBack: () -> Unit,
) {
    val p = NuvioColor
    val scope = rememberCoroutineScope()
    val screenStartMs = remember { SystemClock.elapsedRealtime() }
    val prefs by stateStore.prefs.collectAsStateWithLifecycle()
    val snap by bridge.snapshot.collectAsStateWithLifecycle()
    val favIds by bridge.favoriteChannelIds.collectAsStateWithLifecycle()
    val disabledCats by stateStore.disabledCategoryIds.collectAsStateWithLifecycle()
    val hiddenChannels by stateStore.hiddenChannelIds.collectAsStateWithLifecycle()
    val unavailableUntil by stateStore.unavailableUntil.collectAsStateWithLifecycle()
    val reminders by stateStore.reminders.collectAsStateWithLifecycle()
    val watchRecords by stateStore.watchRecords.collectAsStateWithLifecycle()
    val followedShows by stateStore.followedShows.collectAsStateWithLifecycle()
    val resumes by stateStore.resumes.collectAsStateWithLifecycle()
    val recents by stateStore.recents.collectAsStateWithLifecycle()

    var sourceIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var categories by remember { mutableStateOf<List<NuvioCategory>>(emptyList()) }
    var pendingFilterId by remember { mutableLongStateOf(stateStore.selectedGuideFilterId) }
    var activeFilterId by remember { mutableLongStateOf(stateStore.selectedGuideFilterId) }
    var dayOffset by remember { mutableIntStateOf(0) }
    var dayPickerOpen by remember { mutableStateOf(false) }
    var filtersOpen by remember { mutableStateOf(false) }
    var countryOpen by remember { mutableStateOf(false) }
    var optionsChannel by remember { mutableStateOf<NuvioChannel?>(null) }

    var loadingChannels by remember { mutableStateOf(true) }
    var hasMoreChannels by remember { mutableStateOf(true) }
    var channels by remember { mutableStateOf<List<NuvioChannel>>(emptyList()) }
    var categoryRailTiles by remember { mutableStateOf<List<NuvioTile>>(emptyList()) }
    var continueRailTiles by remember { mutableStateOf<List<NuvioTile>>(emptyList()) }
    var favRailTiles by remember { mutableStateOf<List<NuvioTile>>(emptyList()) }
    var favNewCount by remember { mutableIntStateOf(0) }
    var loadingContinue by remember { mutableStateOf(false) }
    var loadingFav by remember { mutableStateOf(false) }
    val rowGuides = remember { mutableStateMapOf<Long, List<NuvioProgramme>>() }
    var selectedChannel by remember { mutableStateOf<NuvioChannel?>(null) }
    var selectedProgramme by remember { mutableStateOf<NuvioProgramme?>(null) }
    var gridFocused by remember { mutableStateOf(false) }
    var reportedReady by remember { mutableStateOf(false) }

    val gridListState = rememberLazyListState()
    val continueTabFocus = remember { FocusRequester() }
    val favTabFocus = remember { FocusRequester() }
    val dayButtonFocus = remember { FocusRequester() }
    val filtersButtonFocus = remember { FocusRequester() }
    val countryButtonFocus = remember { FocusRequester() }
    val initialChannelFocus = remember { FocusRequester() }
    val rowGuideRequesters = remember { HashMap<Long, FocusRequester>() }
    val channelCellRequesters = remember { HashMap<Long, FocusRequester>() }
    val railRequesters = remember { HashMap<String, FocusRequester>() }
    var wasDayPickerOpen by remember { mutableStateOf(false) }
    var wasFiltersOpen by remember { mutableStateOf(false) }
    var wasCountryOpen by remember { mutableStateOf(false) }
    var lastOptionsChannelId by remember { mutableStateOf<Long?>(null) }
    var pendingReturnRailKey by remember { mutableStateOf<String?>(null) }
    var initialFocused by remember { mutableStateOf(false) }
    var nowMsTick by remember { mutableLongStateOf(System.currentTimeMillis()) }

    var winStartMs by remember { mutableLongStateOf(defaultNowWinStart(System.currentTimeMillis())) }
    var focusTimeMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var selStartMs by remember { mutableStateOf<Long?>(null) }
    var guidesSpanStartMs by remember { mutableLongStateOf(0L) }
    var guidesSpanEndMs by remember { mutableLongStateOf(0L) }

    val dayFmt = remember { SimpleDateFormat("EEE d", Locale("pl")) }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMsTick = System.currentTimeMillis()
        }
    }

    val maxCatchupDays = remember(channels) { catchupDepth.maxDaysAcross(channels).coerceAtLeast(1) }
    val isScrolledAwayFromNow = dayOffset != 0 || abs(winStartMs - defaultNowWinStart(nowMsTick)) > 45 * 60_000L

    BackHandler {
        when {
            optionsChannel != null -> optionsChannel = null
            filtersOpen -> filtersOpen = false
            countryOpen -> countryOpen = false
            dayPickerOpen -> dayPickerOpen = false
            isScrolledAwayFromNow -> {
                val now = System.currentTimeMillis()
                nowMsTick = now
                dayOffset = 0
                winStartMs = defaultNowWinStart(now)
                focusTimeMs = now
                selStartMs = null
                val cur = selectedChannel
                if (cur != null) {
                    val progs = rowGuides[cur.id].orEmpty()
                    selectedProgramme = progs.firstOrNull { it.isLiveAt(now) } ?: progs.firstOrNull()
                }
            }
            else -> onBack()
        }
    }

    LaunchedEffect(pendingReturnRailKey, continueRailTiles, favRailTiles, loadingContinue, loadingFav) {
        val key = pendingReturnRailKey ?: return@LaunchedEffect
        val loading = when (activeFilterId) {
            FILTER_CONTINUE -> loadingContinue
            FILTER_FAV -> loadingFav
            else -> false
        }
        if (loading) return@LaunchedEffect
        delay(50L)
        val fr = railRequesters[key]
            ?: railRequesters.values.firstOrNull()
            ?: if (activeFilterId == FILTER_FAV) favTabFocus else continueTabFocus
        pendingReturnRailKey = null
        runCatching { fr.requestFocus() }
    }

    // 300 ms debounce przy szybkim przewijaniu kategorii pilotem.
    LaunchedEffect(pendingFilterId) {
        if (pendingFilterId == activeFilterId) return@LaunchedEffect
        delay(300L)
        activeFilterId = pendingFilterId
        stateStore.selectedGuideFilterId = pendingFilterId
    }

    LaunchedEffect(activeFilterId) {
        stateStore.selectedGuideFilterId = activeFilterId
    }

    LaunchedEffect(dayPickerOpen) {
        if (dayPickerOpen) wasDayPickerOpen = true
        else if (wasDayPickerOpen) {
            wasDayPickerOpen = false
            delay(40L)
            runCatching { dayButtonFocus.requestFocus() }
        }
    }
    LaunchedEffect(filtersOpen) {
        if (filtersOpen) wasFiltersOpen = true
        else if (wasFiltersOpen) {
            wasFiltersOpen = false
            delay(40L)
            runCatching { filtersButtonFocus.requestFocus() }
        }
    }
    LaunchedEffect(countryOpen) {
        if (countryOpen) wasCountryOpen = true
        else if (wasCountryOpen) {
            wasCountryOpen = false
            delay(40L)
            runCatching { countryButtonFocus.requestFocus() }
        }
    }
    LaunchedEffect(optionsChannel) {
        val ch = optionsChannel
        if (ch != null) {
            lastOptionsChannelId = ch.id
        } else if (lastOptionsChannelId != null) {
            val id = lastOptionsChannelId!!
            lastOptionsChannelId = null
            delay(40L)
            val fr = if (id == channels.firstOrNull()?.id) initialChannelFocus else channelCellRequesters[id]
            runCatching { fr?.requestFocus() }
        }
    }

    // Startowe dane i kategorie (odświeżane również przy zmianie filtra kraju).
    LaunchedEffect(prefs.preferredCountry, prefs.onlyPreferredCountry) {
        stateStore.ensureLoaded()
        val srcs = repo.activeSources().map { it.id }
        sourceIds = srcs
        val loadedCats = repo.loadCategories(srcs)
        categories = loadedCats
        if (activeFilterId > 0L && loadedCats.none { it.id == activeFilterId }) {
            pendingFilterId = FILTER_CONTINUE
            activeFilterId = FILTER_CONTINUE
        }
    }

    // Dedykowany pasek „Ulubione”: emisje na zywo i nowe nieobejrzane odcinki z archiwum + licznik powiadomien.
    LaunchedEffect(followedShows, sourceIds, watchRecords, nowMsTick / 300_000L) {
        if (sourceIds.isEmpty() || followedShows.isEmpty()) {
            favRailTiles = emptyList()
            favNewCount = 0
            loadingFav = false
            return@LaunchedEffect
        }
        loadingFav = true
        val nowMs = System.currentTimeMillis()
        val liveItems = ArrayList<NuvioTile>()
        val archiveItems = ArrayList<NuvioTile>()
        for (show in followedShows.take(16)) {
            val hits = repo.searchProgrammesFts(
                query = show.title,
                fromMs = nowMs - 7L * 86_400_000L,
                toMs = nowMs + 6L * 3_600_000L,
                limit = 24,
            ).filter { (_, pr) -> NuvioShowIdentity.normalizeTitle(pr.title) == show.showKey }
            if (hits.isEmpty()) continue
            val airings = NuvioShowIdentity.dedupeAndOrderAirings(
                raw = hits,
                nowMs = nowMs,
                isPlayableArchive = { ch, p ->
                    val days = catchupDepth.realDaysFor(ch).coerceAtLeast(1)
                    ch.catchup && p.stopMs <= nowMs && p.startMs >= nowMs - days * 86_400_000L
                },
            )
            for (airing in airings) {
                when (airing.kind) {
                    NuvioAiringKind.LIVE -> {
                        val cover = coverResolver.cachedCoverOrNull(airing.programme)
                        liveItems.add(
                            NuvioTile(
                                channel = airing.channel,
                                programme = airing.programme,
                                mark = NuvioTileMark.LIVE,
                                progress = airing.programme.progressAt(nowMs),
                                series = airing.episode != null,
                                extra = airing.programme.episodeLabel,
                                resolvedImageUrl = cover,
                            ),
                        )
                    }
                    NuvioAiringKind.ARCHIVE -> {
                        val epKey = airing.episodeKey.ifEmpty { NuvioShowIdentity.normalizeTitle(airing.programme.title) }
                        if (stateStore.watchStatusFor(airing.programme.title, epKey) != NuvioWatchStatus.WATCHED) {
                            val cover = coverResolver.cachedCoverOrNull(airing.programme)
                            archiveItems.add(
                                NuvioTile(
                                    channel = airing.channel,
                                    programme = airing.programme,
                                    mark = NuvioTileMark.ARCHIVE,
                                    series = airing.episode != null,
                                    extra = airing.programme.episodeLabel ?: "Nowy",
                                    resolvedImageUrl = cover,
                                ),
                            )
                        }
                    }
                    NuvioAiringKind.SOON -> Unit
                }
            }
        }
        val combined = (liveItems + archiveItems).distinctBy { it.key }.take(18)
        favRailTiles = combined
        favNewCount = combined.size
        loadingFav = false

        if (combined.isNotEmpty()) {
            val updated = combined.toMutableList()
            var changed = false
            for (i in updated.indices) {
                val t = updated[i]
                val pr = t.programme ?: continue
                if (t.resolvedImageUrl.isNullOrBlank()) {
                    val url = coverResolver.resolveCover(t.channel, pr)
                    if (!url.isNullOrBlank()) {
                        updated[i] = t.copy(resolvedImageUrl = url)
                        changed = true
                    }
                }
            }
            if (changed) favRailTiles = updated.toList()
        }
    }

    // Dedykowany pasek „Oglądaj dalej”: historia ogladania programow z opcja wznowienia od zapisanego timestampu.
    LaunchedEffect(resumes, recents, sourceIds) {
        if (sourceIds.isEmpty()) {
            continueRailTiles = emptyList()
            loadingContinue = false
            return@LaunchedEffect
        }
        loadingContinue = true
        val nowMs = System.currentTimeMillis()
        val seenChannelStart = HashSet<Pair<Long, Long>>()
        val seenChannelTitle = HashSet<Pair<Long, String>>()
        val built = ArrayList<NuvioTile>(18)

        fun buildResumeTile(ch: NuvioChannel, pr: NuvioProgramme, resume: pl.iptv.owntv.uinuvio.engine.NuvioResumeEntry?): NuvioTile {
            val days = if (ch.catchup) catchupDepth.realDaysFor(ch).coerceAtLeast(1) else 0
            val inCatchup = ch.catchup && pr.startMs >= nowMs - days * 86_400_000L
            val isLive = pr.isLiveAt(nowMs)
            val hasTs = resume != null && resume.positionMs > pr.startMs + 5_000L
            val canResumeTs = hasTs && inCatchup && (pr.isPastAt(nowMs) || isLive)
            val mark = when {
                canResumeTs -> NuvioTileMark.RESUME
                isLive -> NuvioTileMark.LIVE
                pr.isPastAt(nowMs) && inCatchup -> NuvioTileMark.ARCHIVE
                else -> NuvioTileMark.SOON
            }
            val progFraction = when {
                hasTs -> resume!!.fraction
                isLive -> pr.progressAt(nowMs)
                else -> null
            }
            val tsBadge = if (canResumeTs) formatResumeOffset(resume!!.positionMs - pr.startMs) else null
            return NuvioTile(
                channel = ch,
                programme = pr,
                mark = mark,
                progress = progFraction,
                extra = tsBadge,
                resolvedImageUrl = coverResolver.cachedCoverOrNull(pr) ?: pr.imageUrl,
            )
        }

        for (res in resumes.sortedByDescending { it.updatedMs }) {
            if (built.size >= 18) break
            val ch = repo.getChannel(res.channelId) ?: continue
            val pr = NuvioProgramme(
                id = 0L,
                sourceId = ch.sourceId,
                epgChannelId = ch.epgChannelId ?: "",
                startMs = res.startMs,
                stopMs = res.stopMs,
                title = res.title,
                episodeLabel = res.episodeLabel,
                imageUrl = res.imageUrl,
            )
            val normTitle = NuvioShowIdentity.normalizeTitle(pr.title)
            if (!seenChannelStart.add(ch.id to pr.startMs)) continue
            if (normTitle.isNotEmpty()) seenChannelTitle.add(ch.id to normTitle)
            built.add(buildResumeTile(ch, pr, res))
        }

        for (rec in recents.sortedByDescending { it.watchedAtMs }) {
            if (built.size >= 18) break
            val ch = repo.getChannel(rec.channelId) ?: continue
            val pr = if (rec.programmeTitle != null && rec.startMs != null && rec.stopMs != null) {
                NuvioProgramme(
                    id = 0L,
                    sourceId = ch.sourceId,
                    epgChannelId = ch.epgChannelId ?: "",
                    startMs = rec.startMs,
                    stopMs = rec.stopMs,
                    title = rec.programmeTitle,
                )
            } else {
                val guide = repo.loadGuideRow(ch, rec.watchedAtMs - 3_600_000L, rec.watchedAtMs + 3_600_000L, withDescription = false)
                guide.firstOrNull { rec.watchedAtMs in it.startMs until it.stopMs }
                    ?: guide.firstOrNull { it.isLiveAt(nowMs) }
                    ?: NuvioProgramme(
                        id = 0L,
                        sourceId = ch.sourceId,
                        epgChannelId = ch.epgChannelId ?: "",
                        startMs = rec.watchedAtMs,
                        stopMs = rec.watchedAtMs + 3_600_000L,
                        title = ch.displayName,
                    )
            }
            val normTitle = NuvioShowIdentity.normalizeTitle(pr.title)
            if (!seenChannelStart.add(ch.id to pr.startMs)) continue
            if (normTitle.isNotEmpty() && !seenChannelTitle.add(ch.id to normTitle)) continue
            val matchingResume = resumes.firstOrNull { it.channelId == ch.id && it.startMs == pr.startMs }
            built.add(buildResumeTile(ch, pr, matchingResume))
        }

        continueRailTiles = built
        loadingContinue = false

        if (built.isNotEmpty()) {
            val updated = built.toMutableList()
            var changed = false
            for (i in updated.indices) {
                val t = updated[i]
                val pr = t.programme ?: continue
                if (t.resolvedImageUrl.isNullOrBlank()) {
                    val url = coverResolver.resolveCover(t.channel, pr)
                    if (!url.isNullOrBlank()) {
                        updated[i] = t.copy(resolvedImageUrl = url)
                        changed = true
                    }
                }
            }
            if (changed) continueRailTiles = updated.toList()
        }
    }

    // Ladowanie okna kanalow dla aktualnego filtra.
    LaunchedEffect(
        sourceIds,
        activeFilterId,
        disabledCats,
        hiddenChannels,
        favIds,
        prefs.preferredCountry,
        prefs.onlyPreferredCountry,
        prefs.cleanChannelNames,
    ) {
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
            FILTER_FAV -> favIds.take(160).takeIf { it.isNotEmpty() }
            else -> null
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

        val ret = stateStore.consumeReturnFocus("GUIDE")
        if (ret != null) {
            if (ret.fromRail) {
                pendingReturnRailKey = "${ret.channelId}|${ret.programmeStartMs}"
                delay(60L)
                val targetFr = railRequesters[pendingReturnRailKey]
                    ?: railRequesters.values.firstOrNull()
                    ?: if (activeFilterId == FILTER_FAV) favTabFocus else continueTabFocus
                runCatching { targetFr.requestFocus() }
            } else {
                val retIdx = firstBatch.indexOfFirst { it.id == ret.channelId }
                if (retIdx >= 0) {
                    selectedChannel = firstBatch[retIdx]
                    if (ret.programmeStartMs > 0L) {
                        focusTimeMs = ret.programmeStartMs
                        selStartMs = ret.programmeStartMs
                        val targetWin = snapHalfHour(ret.programmeStartMs) - 30 * 60_000L
                        winStartMs = targetWin
                    }
                    gridListState.scrollToItem(retIdx)
                    delay(60L)
                    runCatching { rowGuideRequesters[ret.channelId]?.requestFocus() }
                }
            }
        }

        if (selectedChannel == null || firstBatch.none { it.id == selectedChannel?.id }) {
            selectedChannel = firstBatch.firstOrNull()
        }

        if (!reportedReady) {
            reportedReady = true
            val dt = SystemClock.elapsedRealtime() - screenStartMs
            ExtUiBenchBus.recordMetric("guide_first_render_ms", dt, "channels=${firstBatch.size}")
            onFirstContentReady()
        }
        if (!initialFocused && ret == null) {
            initialFocused = true
            delay(80L)
            val tabFr = if (activeFilterId == FILTER_FAV) favTabFocus else continueTabFocus
            runCatching { tabFr.requestFocus() }
        }

        // Odswiez pasek kafelkow kategorii, gdy aktywna jest konkretna kategoria.
        if (activeFilterId > 0L) {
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
            categoryRailTiles = builtTiles
            if (builtTiles.isNotEmpty()) {
                stateStore.saveRailCache(0L, "cat_$activeFilterId", builtTiles)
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
                    categoryRailTiles = snapshotUpdated
                    stateStore.saveRailCache(0L, "cat_$activeFilterId", snapshotUpdated)
                }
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

    val windowEndMs = winStartMs + EPG_WINDOW_MINUTES * 60_000L

    // Dogrywanie wielogodzinnego okna EPG (+/- 12h..+24h) dla widocznych wierszy; szybkie przewijanie poziome bez przeładowań.
    val firstVisibleIdx by remember { derivedStateOf { gridListState.firstVisibleItemIndex } }
    val needBufferRefetch = guidesSpanStartMs == 0L ||
        winStartMs - EPG_EDGE_REFETCH_MS < guidesSpanStartMs ||
        windowEndMs + EPG_EDGE_REFETCH_MS > guidesSpanEndMs

    LaunchedEffect(firstVisibleIdx, channels, needBufferRefetch, winStartMs) {
        if (channels.isEmpty()) return@LaunchedEffect
        if (needBufferRefetch) {
            rowGuides.clear()
            guidesSpanStartMs = winStartMs - EPG_BUFFER_BEFORE_MS
            guidesSpanEndMs = winStartMs + EPG_BUFFER_AFTER_MS
        } else if (rowGuides.isNotEmpty()) {
            delay(80L)
        }
        val slice = channels.drop((firstVisibleIdx - 2).coerceAtLeast(0)).take(18)
        val missing = slice.filter { it.id !in rowGuides }
        if (missing.isEmpty()) return@LaunchedEffect
        val spanStart = guidesSpanStartMs
        val spanEnd = guidesSpanEndMs
        val loaded = withContext(Dispatchers.IO) {
            HashMap<Long, List<NuvioProgramme>>(missing.size).apply {
                for (ch in missing) {
                    put(ch.id, repo.loadGuideRow(ch, spanStart, spanEnd, withDescription = true))
                }
            }
        }
        rowGuides.putAll(loaded)
        val cur = selectedChannel
        if (cur != null && selectedProgramme == null) {
            val progs = rowGuides[cur.id].orEmpty()
            val t = focusTimeMs
            selectedProgramme = progs.firstOrNull { t in it.startMs until it.stopMs } ?: progs.firstOrNull()
        }
    }

    fun jumpToDay(off: Int) {
        dayOffset = off
        val now = System.currentTimeMillis()
        nowMsTick = now
        if (off == 0) {
            winStartMs = defaultNowWinStart(now)
            focusTimeMs = now
        } else {
            val cal = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, off)
                set(Calendar.HOUR_OF_DAY, 19)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            winStartMs = cal.timeInMillis
            focusTimeMs = cal.timeInMillis + 15 * 60_000L
        }
        selStartMs = null
    }

    fun moveChannelFocus(currentIndex: Int, delta: Int) {
        if (channels.isEmpty()) return
        val nextIdx = (currentIndex + delta).coerceIn(0, channels.lastIndex)
        if (nextIdx == currentIndex) return
        val nextCh = channels[nextIdx]
        scope.launch {
            gridListState.scrollToItem((nextIdx - 1).coerceAtLeast(0))
            delay(35L)
            selectedChannel = nextCh
            val progs = rowGuides[nextCh.id].orEmpty()
            val match = progs.firstOrNull { focusTimeMs in it.startMs until it.stopMs }
                ?: progs.firstOrNull { it.stopMs > winStartMs && it.startMs < windowEndMs }
            selectedProgramme = match
            selStartMs = match?.startMs
            runCatching { rowGuideRequesters[nextCh.id]?.requestFocus() }
        }
    }

    Box(Modifier.fillMaxSize().background(p.bg)) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = NuvioSpacing.Space40, vertical = NuvioSpacing.Space20),
            verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
        ) {
            // 1. Gorny pasek nawigacyjny
            Row(
                Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (it.hasFocus) gridFocused = false },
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
                    focusRequester = dayButtonFocus,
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
                val dayOffsets = remember(maxCatchupDays) { ((-maxCatchupDays)..MAX_FUTURE_DAYS).toList().reversed() }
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
                                jumpToDay(off)
                                dayPickerOpen = false
                            },
                        )
                    }
                }
            }

            // 2. Dynamiczna gora: gdy fokus jest w przewodniku i wlaczony podglad -> opis po lewej + okno podgladu po prawej;
            // w przeciwnym razie -> szeroki rzad kafelkow "Teraz" + pasek filtrow pod nim.
            val selCh = selectedChannel
            val showTopPreview = gridFocused && prefs.previewEnabled && selCh != null
            if (showTopPreview && selCh != null) {
                val nowMs = nowMsTick
                val pr = selectedProgramme
                val isUnavailable = (unavailableUntil[selCh.id] ?: 0L) > nowMs
                Row(
                    Modifier.fillMaxWidth().height(216.dp),
                    horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space20),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        Modifier.weight(1f).padding(top = NuvioSpacing.Space8),
                        verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                    ) {
                        NuvioText(
                            text = pr?.title ?: selCh.displayName,
                            variant = NuvioTextVariant.TitleScreen,
                            lines = 1,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            when {
                                pr?.isLiveAt(nowMs) == true -> NuvioTag(stringResource(R.string.nuvio_status_live), NuvioTagKind.Live)
                                pr != null && pr.isPastAt(nowMs) && selCh.catchup -> NuvioTag(stringResource(R.string.nuvio_status_archive), NuvioTagKind.Archive)
                            }
                            if (pr?.episodeLabel != null) {
                                NuvioTag(pr.episodeLabel, NuvioTagKind.Badge)
                            }
                            val metaLine = listOfNotNull(
                                pr?.let { "${timeFmt.format(Date(it.startMs))}–${timeFmt.format(Date(it.stopMs))}" },
                                selCh.displayName,
                                pr?.category ?: selCh.categoryName,
                            ).joinToString(" · ")
                            NuvioText(metaLine, variant = NuvioTextVariant.LabelSmall, tone = NuvioTone.Secondary, lines = 1)
                        }
                        val synopsis = pr?.description?.takeIf { it.isNotBlank() }
                        if (synopsis != null) {
                            NuvioText(
                                text = synopsis,
                                variant = NuvioTextVariant.BodySmall,
                                tone = NuvioTone.Secondary,
                                lines = 3,
                            )
                        }
                    }

                    NuvioLivePreviewBox(
                        channel = selCh,
                        programme = pr,
                        previewEnabled = prefs.previewEnabled,
                        reducedMotion = prefs.reducedMotion,
                        activePreviewChannelId = snap.previewChannelId,
                        isUnavailable = isUnavailable,
                        bridge = bridge,
                        modifier = Modifier.width(384.dp).height(216.dp),
                    )
                }
            } else {
                val shownRailTiles = when (activeFilterId) {
                    FILTER_CONTINUE -> continueRailTiles
                    FILTER_FAV -> favRailTiles
                    else -> categoryRailTiles
                }
                val railLoading = when (activeFilterId) {
                    FILTER_CONTINUE -> loadingContinue
                    FILTER_FAV -> loadingFav
                    else -> loadingChannels
                }
                val railTitle = when (activeFilterId) {
                    FILTER_CONTINUE -> stringResource(R.string.nuvio_filter_continue)
                    FILTER_FAV -> stringResource(R.string.nuvio_rail_fav_title)
                    else -> categories.firstOrNull { it.id == activeFilterId }?.name
                        ?: stringResource(R.string.nuvio_discover_live)
                }
                val railEmptyMsg = when (activeFilterId) {
                    FILTER_CONTINUE -> stringResource(R.string.nuvio_rail_continue_empty)
                    FILTER_FAV -> stringResource(R.string.nuvio_rail_fav_empty)
                    else -> stringResource(R.string.nuvio_rail_no_guide)
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (it.hasFocus) gridFocused = false },
                    verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                ) {
                    NuvioText(railTitle, variant = NuvioTextVariant.TitleShelf, lines = 1)
                    if (shownRailTiles.isEmpty()) {
                        NuvioRowStatus(
                            message = if (railLoading) stringResource(R.string.nuvio_rail_loading) else railEmptyMsg,
                            loading = railLoading,
                        )
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
                            itemsIndexed(shownRailTiles, key = { idx, it -> "${activeFilterId}_${it.key}_$idx" }) { _, tile ->
                                val tileReq = remember(tile.key) {
                                    railRequesters.getOrPut(tile.key) { FocusRequester() }
                                }
                                val cardStatus = when (tile.mark) {
                                    NuvioTileMark.LIVE -> NuvioCardStatus.Live
                                    NuvioTileMark.ARCHIVE, NuvioTileMark.RESUME -> NuvioCardStatus.Archive
                                    else -> null
                                }
                                val badgeText = when {
                                    tile.mark == NuvioTileMark.RESUME && !tile.extra.isNullOrBlank() ->
                                        stringResource(R.string.nuvio_resume_at, tile.extra)
                                    else -> tile.extra
                                }
                                val isBadgeStrong = tile.mark == NuvioTileMark.RESUME ||
                                    (activeFilterId == FILTER_FAV && tile.mark == NuvioTileMark.ARCHIVE)
                                NuvioMediaCard(
                                    image = tile.resolvedImageUrl ?: tile.programme?.imageUrl,
                                    title = tile.programme?.title ?: tile.channel.displayName,
                                    subtitle = tile.channel.displayName,
                                    width = NuvioSize.LandscapeW,
                                    height = NuvioSize.LandscapeH,
                                    status = cardStatus,
                                    badge = badgeText,
                                    badgeStrong = isBadgeStrong,
                                    progress = tile.progress,
                                    logoUrl = tile.channel.logoUrl,
                                    channelFallbackLabel = tile.channel.displayName,
                                    focusRequester = tileReq,
                                    onClick = {
                                        bridge.stopPreview()
                                        val nowClick = System.currentTimeMillis()
                                        val prog = tile.programme
                                        stateStore.saveReturnFocus("GUIDE", tile.channel.id, prog?.startMs ?: 0L, fromRail = true)
                                        when {
                                            prog == null -> onPlayLive(tile.channel, channels)
                                            activeFilterId == FILTER_CONTINUE -> {
                                                val res = stateStore.resumeFor(tile.channel.id, prog.startMs)
                                                val days = if (tile.channel.catchup) catchupDepth.realDaysFor(tile.channel).coerceAtLeast(1) else 0
                                                val inCatchup = tile.channel.catchup && prog.startMs >= nowClick - days * 86_400_000L
                                                if (res != null && res.positionMs > prog.startMs + 5_000L && inCatchup &&
                                                    (prog.isPastAt(nowClick) || prog.isLiveAt(nowClick))
                                                ) {
                                                    val off = (res.positionMs - prog.startMs - 5_000L).coerceAtLeast(0L)
                                                    onPlayArchive(tile.channel, prog, off)
                                                } else if (prog.isLiveAt(nowClick)) {
                                                    onPlayLive(tile.channel, channels)
                                                } else if (prog.isPastAt(nowClick) && tile.channel.catchup) {
                                                    onPlayArchive(tile.channel, prog, 0L)
                                                } else {
                                                    onOpenProgramme(tile.channel, prog)
                                                }
                                            }
                                            activeFilterId == FILTER_FAV -> {
                                                if (tile.mark == NuvioTileMark.LIVE) onPlayLive(tile.channel, channels)
                                                else if (tile.channel.catchup) onPlayArchive(tile.channel, prog, 0L)
                                                else onOpenProgramme(tile.channel, prog)
                                            }
                                            else -> onPlayLive(tile.channel, channels)
                                        }
                                    },
                                    onLongClick = {
                                        val prog = tile.programme
                                        if (prog != null) {
                                            bridge.stopPreview()
                                            stateStore.saveReturnFocus("GUIDE", tile.channel.id, prog.startMs, fromRail = true)
                                            onOpenProgramme(tile.channel, prog)
                                        } else {
                                            optionsChannel = tile.channel
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Pasek filtrow kategorii (bez „Wszystkie”): 1. Oglądaj dalej, 2. Ulubione (+ kropka z liczbą), potem kategorie + Filtry + Kraj
            LazyRow(
                modifier = Modifier.onFocusChanged { if (it.hasFocus) gridFocused = false },
                horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                contentPadding = PaddingValues(top = NuvioSpacing.Space4),
            ) {
                item {
                    NuvioButton(
                        label = stringResource(R.string.nuvio_filter_continue),
                        kind = NuvioButtonKind.Chip,
                        selected = activeFilterId == FILTER_CONTINUE,
                        focusRequester = continueTabFocus,
                        onClick = { pendingFilterId = FILTER_CONTINUE; activeFilterId = FILTER_CONTINUE },
                        onFocus = { if (it) pendingFilterId = FILTER_CONTINUE },
                    )
                }
                item {
                    NuvioButton(
                        label = stringResource(R.string.nuvio_filter_fav),
                        kind = NuvioButtonKind.Chip,
                        selected = activeFilterId == FILTER_FAV,
                        badgeCount = favNewCount,
                        focusRequester = favTabFocus,
                        onClick = { pendingFilterId = FILTER_FAV; activeFilterId = FILTER_FAV },
                        onFocus = { if (it) pendingFilterId = FILTER_FAV },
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
                        focusRequester = filtersButtonFocus,
                        onClick = { filtersOpen = true },
                    )
                }
                item {
                    val countrySelected = !prefs.preferredCountry.equals("ALL", ignoreCase = true)
                    val cLabel = if (countrySelected) stringResource(R.string.nuvio_filter_country_val, prefs.preferredCountry)
                    else stringResource(R.string.nuvio_filter_country)
                    NuvioButton(
                        label = cLabel,
                        icon = "globe",
                        kind = NuvioButtonKind.Chip,
                        selected = countrySelected || countryOpen,
                        focusRequester = countryButtonFocus,
                        onClick = { countryOpen = true },
                    )
                }
            }

            // 3. Os czasu (EpgRuler) + Siatka EPG przewijana w poziomie (od archiwum do +3 dni)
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
                val watchByKey = remember(watchRecords) { watchRecords.associateBy { it.key } }
                val minArchiveMs = nowMs - maxCatchupDays * 86_400_000L
                val maxFutureMs = nowMs + MAX_FUTURE_DAYS * 86_400_000L
                val fadeLeftBrush = remember(p.bg) { NuvioGradient.epgFadeLeft(p.bg) }
                val fadeRightBrush = remember(p.bg) { NuvioGradient.epgFadeRight(p.bg) }

                EpgRuler(
                    winStartMs = winStartMs,
                    spanMinutes = EPG_WINDOW_MINUTES,
                    nowMs = nowMs,
                    timeFmt = timeFmt,
                    dayFmt = dayFmt,
                )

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
                        val guideFr = remember(ch.id) {
                            rowGuideRequesters.getOrPut(ch.id) { FocusRequester() }
                        }
                        val cellFr = remember(ch.id) {
                            channelCellRequesters.getOrPut(ch.id) { FocusRequester() }
                        }

                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(NuvioSize.EpgRowH)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (ev.key) {
                                        Key.ChannelUp, Key.PageUp -> {
                                            moveChannelFocus(rowIndex, -6)
                                            true
                                        }
                                        Key.ChannelDown, Key.PageDown -> {
                                            moveChannelFocus(rowIndex, 6)
                                            true
                                        }
                                        else -> false
                                    }
                                },
                            horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EpgChannelCell(
                                channel = ch,
                                unavailable = unavail,
                                focusRequester = if (rowIndex == 0) initialChannelFocus else cellFr,
                                onFocus = {
                                    gridFocused = true
                                    selectedChannel = ch
                                    selectedProgramme = rowProgs.firstOrNull { focusTimeMs in it.startMs until it.stopMs }
                                        ?: rowProgs.firstOrNull { it.isLiveAt(nowMs) }
                                        ?: rowProgs.firstOrNull()
                                },
                                onClick = {
                                    bridge.stopPreview()
                                    stateStore.saveReturnFocus("GUIDE", ch.id, selectedProgramme?.startMs ?: nowMs)
                                    onPlayLive(ch, channels)
                                },
                                onLongClick = { optionsChannel = ch },
                            )

                            EpgGuideRow(
                                channel = ch,
                                programmes = rowProgs,
                                winStartMs = winStartMs,
                                windowEndMs = windowEndMs,
                                nowMs = nowMs,
                                focusTimeMs = focusTimeMs,
                                selectedStartMs = if (isActiveRow) selStartMs else null,
                                isActiveRow = isActiveRow,
                                timeFmt = timeFmt,
                                reminders = reminders,
                                watchRecords = watchByKey,
                                fadeLeftBrush = fadeLeftBrush,
                                fadeRightBrush = fadeRightBrush,
                                focusRequester = guideFr,
                                minTimeMs = if (ch.catchup) minArchiveMs else (nowMs - 6 * 3_600_000L),
                                maxTimeMs = maxFutureMs,
                                onFocused = { picked ->
                                    gridFocused = true
                                    selectedChannel = ch
                                    selectedProgramme = picked
                                    if (picked != null) {
                                        selStartMs = picked.startMs
                                        focusTimeMs = ((picked.startMs + picked.stopMs) / 2L).coerceIn(winStartMs, windowEndMs)
                                    }
                                },
                                onStepTime = { nextProg, nextFocusMs, nextWinStartMs ->
                                    selectedChannel = ch
                                    selectedProgramme = nextProg
                                    selStartMs = nextProg?.startMs
                                    focusTimeMs = nextFocusMs
                                    winStartMs = nextWinStartMs
                                },
                                onClick = { prog ->
                                    bridge.stopPreview()
                                    stateStore.saveReturnFocus("GUIDE", ch.id, prog?.startMs ?: nowMs)
                                    when {
                                        prog == null -> onPlayLive(ch, channels)
                                        prog.isLiveAt(nowMs) -> onPlayLive(ch, channels)
                                        prog.isPastAt(nowMs) && ch.catchup -> onPlayArchive(ch, prog, 0L)
                                        else -> onOpenProgramme(ch, prog)
                                    }
                                },
                                onLongClick = { prog ->
                                    if (prog != null) {
                                        bridge.stopPreview()
                                        stateStore.saveReturnFocus("GUIDE", ch.id, prog.startMs)
                                        onOpenProgramme(ch, prog)
                                    } else {
                                        optionsChannel = ch
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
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
                    stateStore.saveReturnFocus("GUIDE", ch.id, nowMsTick)
                    onPlayLive(ch, channels)
                },
                onPlayArchive = { prog ->
                    bridge.stopPreview()
                    stateStore.saveReturnFocus("GUIDE", ch.id, prog.startMs)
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
        if (countryOpen) {
            NuvioCountryPanel(
                preferredCountry = prefs.preferredCountry,
                onlyPreferred = prefs.onlyPreferredCountry,
                onSelectCountry = { code ->
                    stateStore.updatePrefs {
                        it.copy(
                            preferredCountry = code,
                            onlyPreferredCountry = if (code.equals("ALL", true)) false else it.onlyPreferredCountry,
                        )
                    }
                },
                onToggleOnly = {
                    stateStore.updatePrefs { it.copy(onlyPreferredCountry = !it.onlyPreferredCountry) }
                },
                onDismiss = { countryOpen = false },
            )
        }
    }
}

@Composable
private fun EpgRuler(
    winStartMs: Long,
    spanMinutes: Long,
    nowMs: Long,
    timeFmt: SimpleDateFormat,
    dayFmt: SimpleDateFormat,
) {
    val p = NuvioColor
    val totalMs = spanMinutes * 60_000L
    val isDifferentDay = abs(winStartMs - nowMs) > 6 * 3_600_000L
    Row(
        Modifier.fillMaxWidth().height(22.dp),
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
            val ticks = remember(winStartMs, spanMinutes) {
                val firstTick = snapHalfHour(winStartMs)
                val out = ArrayList<Long>(6)
                var t = firstTick
                val end = winStartMs + totalMs
                while (t < end - 10 * 60_000L) {
                    if (t >= winStartMs - 60_000L) out.add(t)
                    t += EPG_STEP_MINUTES * 60_000L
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
            if (nowMs in winStartMs..(winStartMs + totalMs)) {
                val nowDp = ((nowMs - winStartMs) * dpPerMs).dp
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

@Composable
private fun EpgGuideRow(
    channel: NuvioChannel,
    programmes: List<NuvioProgramme>,
    winStartMs: Long,
    windowEndMs: Long,
    nowMs: Long,
    focusTimeMs: Long,
    selectedStartMs: Long?,
    isActiveRow: Boolean,
    timeFmt: SimpleDateFormat,
    reminders: List<pl.iptv.owntv.uinuvio.engine.NuvioReminder>,
    watchRecords: Map<String, pl.iptv.owntv.uinuvio.engine.NuvioWatchRecord>,
    fadeLeftBrush: androidx.compose.ui.graphics.Brush,
    fadeRightBrush: androidx.compose.ui.graphics.Brush,
    focusRequester: FocusRequester,
    minTimeMs: Long,
    maxTimeMs: Long,
    onFocused: (NuvioProgramme?) -> Unit,
    onStepTime: (NuvioProgramme?, Long, Long) -> Unit,
    onClick: (NuvioProgramme?) -> Unit,
    onLongClick: (NuvioProgramme?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = NuvioColor
    var rowFocused by remember { mutableStateOf(false) }
    val totalWindowMs = (windowEndMs - winStartMs).coerceAtLeast(60_000L)
    val visibleProgs = remember(programmes, winStartMs, windowEndMs) {
        programmes.filter { it.stopMs > winStartMs && it.startMs < windowEndMs }
    }
    val activeProg = remember(visibleProgs, selectedStartMs, focusTimeMs, nowMs, rowFocused) {
        when {
            rowFocused && selectedStartMs != null -> visibleProgs.firstOrNull { it.startMs == selectedStartMs }
            else -> null
        } ?: visibleProgs.firstOrNull { focusTimeMs in it.startMs until it.stopMs }
            ?: visibleProgs.firstOrNull { it.isLiveAt(nowMs) }
            ?: visibleProgs.firstOrNull()
    }

    BoxWithConstraints(
        modifier
            .height(NuvioSize.EpgCellH)
            .clip(RoundedCornerShape(NuvioRadius.Radius16))
            .nuvioOk(
                focusRequester = focusRequester,
                onFocus = { f ->
                    rowFocused = f
                    if (f) onFocused(activeProg)
                },
                onLongClick = { onLongClick(activeProg) },
                onClick = { onClick(activeProg) },
            )
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.DirectionRight -> {
                        val curIdx = if (activeProg != null) programmes.indexOfFirst { it.startMs == activeProg.startMs } else -1
                        val nextProg = if (curIdx in 0 until programmes.lastIndex) programmes[curIdx + 1] else null
                        if (nextProg != null && nextProg.startMs < maxTimeMs) {
                            val nextWinStart = if (nextProg.stopMs > windowEndMs - 10 * 60_000L) {
                                (snapHalfHour(nextProg.startMs) - 30 * 60_000L).coerceAtMost(maxTimeMs - totalWindowMs)
                            } else {
                                winStartMs
                            }
                            onStepTime(nextProg, ((nextProg.startMs + nextProg.stopMs) / 2L).coerceAtMost(maxTimeMs), nextWinStart)
                            true
                        } else if (winStartMs + totalWindowMs < maxTimeMs) {
                            val shiftedWin = (winStartMs + 60 * 60_000L).coerceAtMost(maxTimeMs - totalWindowMs)
                            val targetT = (focusTimeMs + 60 * 60_000L).coerceAtMost(maxTimeMs)
                            val candidate = programmes.firstOrNull { targetT in it.startMs until it.stopMs }
                                ?: programmes.firstOrNull { it.stopMs > shiftedWin && it.startMs < shiftedWin + totalWindowMs }
                            onStepTime(candidate, targetT, shiftedWin)
                            true
                        } else {
                            true
                        }
                    }
                    Key.DirectionLeft -> {
                        val curIdx = if (activeProg != null) programmes.indexOfFirst { it.startMs == activeProg.startMs } else -1
                        val prevProg = if (curIdx > 0) programmes[curIdx - 1] else null
                        if (prevProg != null && prevProg.stopMs > minTimeMs) {
                            val prevWinStart = if (prevProg.startMs < winStartMs + 10 * 60_000L) {
                                (snapHalfHour(prevProg.startMs)).coerceAtLeast(minTimeMs)
                            } else {
                                winStartMs
                            }
                            onStepTime(prevProg, ((prevProg.startMs + prevProg.stopMs) / 2L).coerceAtLeast(minTimeMs), prevWinStart)
                            true
                        } else if (winStartMs > minTimeMs) {
                            val shiftedWin = (winStartMs - 60 * 60_000L).coerceAtLeast(minTimeMs)
                            val targetT = (focusTimeMs - 60 * 60_000L).coerceAtLeast(minTimeMs)
                            val candidate = programmes.firstOrNull { targetT in it.startMs until it.stopMs }
                                ?: programmes.lastOrNull { it.stopMs > shiftedWin && it.startMs < shiftedWin + totalWindowMs }
                            onStepTime(candidate, targetT, shiftedWin)
                            true
                        } else {
                            // Na lewej granicy przejdź fokusem do kolumny kanałów po lewej
                            false
                        }
                    }
                    else -> false
                }
            },
    ) {
        val totalDp = maxWidth
        if (visibleProgs.isEmpty()) {
            EpgProgramCellView(
                channel = channel,
                programme = null,
                width = totalDp,
                focused = rowFocused,
                nowMs = nowMs,
                timeFmt = timeFmt,
                reminded = false,
                watchStatus = null,
                watchProgress = null,
                startEdgePad = if (isActiveRow) 20.dp else 0.dp,
                endEdgePad = if (isActiveRow) 20.dp else 0.dp,
            )
        } else {
            val dpPerMs = totalDp.value / totalWindowMs.toFloat()
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4),
            ) {
                // Ewentualny pusty odstep jesli pierwszy program zaczyna sie po winStartMs
                val firstClipStart = visibleProgs.first().startMs.coerceAtLeast(winStartMs)
                if (firstClipStart > winStartMs) {
                    val gapDp = ((firstClipStart - winStartMs) * dpPerMs).dp
                    if (gapDp > 2.dp) Spacer(Modifier.width(gapDp))
                }
                for ((idx, prog) in visibleProgs.withIndex()) {
                    val clipStart = prog.startMs.coerceAtLeast(winStartMs)
                    val clipStop = prog.stopMs.coerceAtMost(windowEndMs)
                    val cellDp = (((clipStop - clipStart) * dpPerMs) - 3f).coerceAtLeast(48f).dp
                    val isCellFocused = rowFocused && activeProg?.startMs == prog.startMs
                    val isReminded = reminders.any { it.channelId == channel.id && it.startMs == prog.startMs }
                    val showKey = NuvioShowIdentity.normalizeTitle(prog.title)
                    val epKey = NuvioShowIdentity.episodeKey(prog.title, prog.description, prog.episodeLabel).ifEmpty { showKey }
                    val wRec = if (showKey.isNotEmpty()) watchRecords["$showKey|$epKey"] else null
                    val wStatus = wRec?.status
                    val wProg = if (wRec != null && wRec.durationMs > 0L && wRec.status == NuvioWatchStatus.IN_PROGRESS) {
                        (wRec.watchedMs.toFloat() / wRec.durationMs.toFloat()).coerceIn(0.03f, 0.98f)
                    } else null

                    if (idx > 0) {
                        val prevStop = visibleProgs[idx - 1].stopMs.coerceAtLeast(winStartMs)
                        if (clipStart > prevStop + 60_000L) {
                            val midGap = ((clipStart - prevStop) * dpPerMs).dp
                            if (midGap > 4.dp) Spacer(Modifier.width(midGap))
                        }
                    }

                    EpgProgramCellView(
                        channel = channel,
                        programme = prog,
                        width = cellDp,
                        focused = isCellFocused,
                        nowMs = nowMs,
                        timeFmt = timeFmt,
                        reminded = isReminded,
                        watchStatus = wStatus,
                        watchProgress = wProg,
                        startEdgePad = if (isActiveRow && idx == 0) 20.dp else 0.dp,
                        endEdgePad = if (isActiveRow && idx == visibleProgs.lastIndex) 20.dp else 0.dp,
                    )
                }
            }
        }

        // Czerwona pionowa linia "teraz" 2 dp wzdłuż osi czasu.
        if (nowMs in winStartMs..windowEndMs) {
            val nowRatio = ((nowMs - winStartMs).toFloat() / totalWindowMs.toFloat()).coerceIn(0f, 1f)
            Box(
                Modifier
                    .offset(x = totalDp * nowRatio)
                    .width(NuvioSize.Stroke2)
                    .fillMaxHeight()
                    .background(p.live),
            )
        }

        // Krawędziowe gradienty 28 dp + szewrony tylko dla aktywnego wiersza.
        if (isActiveRow) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .width(28.dp)
                    .fillMaxHeight()
                    .background(fadeLeftBrush),
                contentAlignment = Alignment.CenterStart,
            ) {
                NuvioIcon("chevron-left", size = NuvioSize.Icon16, tint = p.text70, modifier = Modifier.padding(start = 4.dp))
            }
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .width(28.dp)
                    .fillMaxHeight()
                    .background(fadeRightBrush),
                contentAlignment = Alignment.CenterEnd,
            ) {
                NuvioIcon("chevron-right", size = NuvioSize.Icon16, tint = p.text70, modifier = Modifier.padding(end = 4.dp))
            }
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
private fun EpgProgramCellView(
    channel: NuvioChannel,
    programme: NuvioProgramme?,
    width: androidx.compose.ui.unit.Dp,
    focused: Boolean,
    nowMs: Long,
    timeFmt: SimpleDateFormat,
    reminded: Boolean,
    watchStatus: NuvioWatchStatus?,
    watchProgress: Float?,
    startEdgePad: androidx.compose.ui.unit.Dp = 0.dp,
    endEdgePad: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val p = NuvioColor
    val live = programme?.isLiveAt(nowMs) == true
    val arch = programme != null && programme.isPastAt(nowMs) && channel.catchup
    val shape = RoundedCornerShape(NuvioRadius.Radius16)
    val bg = when {
        focused -> p.focus
        live -> p.fill24
        else -> p.surface
    }
    Box(
        modifier = Modifier
            .width(width)
            .height(NuvioSize.EpgCellH)
            .nuvioFocusLook(NuvioFocusStyle.Fill, focused, shape)
            .clip(shape)
            .border(if (live && !focused) NuvioSize.Stroke1 else 0.dp, if (live && !focused) p.lineStrong else p.bg.copy(alpha = 0f), shape)
            .background(bg, shape)
            .alpha(if (programme != null && programme.isPastAt(nowMs) && !arch && !focused) 0.55f else 1f),
    ) {
        Box(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxSize().padding(
                    start = NuvioSpacing.Space12 + startEdgePad,
                    end = NuvioSpacing.Space12 + endEdgePad,
                ),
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
                if (watchStatus == NuvioWatchStatus.WATCHED) {
                    NuvioIcon(
                        name = "check",
                        size = NuvioSize.Icon16,
                        tint = if (focused) p.onFocus70 else p.archive,
                    )
                } else if (reminded) {
                    NuvioIcon(
                        name = "bell",
                        size = NuvioSize.Icon16,
                        tint = if (focused) p.onFocus else p.delay,
                    )
                } else if (programme?.episodeLabel != null && !programme.isPastAt(nowMs) && width > 130.dp) {
                    NuvioText(
                        text = programme.episodeLabel,
                        variant = NuvioTextVariant.CaptionRegular,
                        tone = if (focused) NuvioTone.OnFocus70 else NuvioTone.Archive,
                        lines = 1,
                    )
                }
                if (programme != null && width > 96.dp) {
                    NuvioText(
                        text = timeFmt.format(Date(programme.startMs)),
                        variant = NuvioTextVariant.CaptionRegular,
                        tone = if (focused) NuvioTone.OnFocus70 else NuvioTone.Secondary,
                        lines = 1,
                    )
                }
            }
            if (watchProgress != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(p.line),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(watchProgress)
                            .fillMaxHeight()
                            .background(if (focused) p.onFocus else p.sliderFill),
                    )
                }
            }
        }
    }
}
