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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import pl.iptv.owntv.uinuvio.ds.NuvioContentBlock
import pl.iptv.owntv.uinuvio.ds.NuvioDivider
import pl.iptv.owntv.uinuvio.ds.NuvioEpgGridHeader
import pl.iptv.owntv.uinuvio.ds.NuvioFocusStyle
import pl.iptv.owntv.uinuvio.ds.NuvioGradient
import pl.iptv.owntv.uinuvio.ds.NuvioGuideSkeleton
import pl.iptv.owntv.uinuvio.ds.NuvioIcon
import pl.iptv.owntv.uinuvio.ds.NuvioMedia
import pl.iptv.owntv.uinuvio.ds.NuvioMediaCard
import pl.iptv.owntv.uinuvio.ds.NuvioMoreCard
import pl.iptv.owntv.uinuvio.ds.NuvioNavTab
import pl.iptv.owntv.uinuvio.ds.NuvioNavigation
import pl.iptv.owntv.uinuvio.ds.NuvioRadius
import pl.iptv.owntv.uinuvio.ds.NuvioRowStatus
import pl.iptv.owntv.uinuvio.ds.NuvioScreen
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
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioCountryDetector
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioEpgCategories
import pl.iptv.owntv.uinuvio.engine.NuvioEpgCategory
import pl.iptv.owntv.uinuvio.engine.NuvioHabitEngine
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

private const val FILTER_ALL = -1L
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
    val habitEvents by stateStore.habitEvents.collectAsStateWithLifecycle()
    val recentCountries by stateStore.recentCountries.collectAsStateWithLifecycle()

    var sourceIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var epgCategories by remember { mutableStateOf<List<NuvioEpgCategory>>(emptyList()) }
    var countryCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var pendingFilterId by remember { mutableLongStateOf(stateStore.selectedGuideFilterId) }
    var activeFilterId by remember { mutableLongStateOf(stateStore.selectedGuideFilterId) }
    var dayOffset by remember { mutableIntStateOf(0) }
    var dayPickerOpen by remember { mutableStateOf(false) }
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
    val countryButtonFocus = remember { FocusRequester() }
    val initialChannelFocus = remember { FocusRequester() }
    val rowGuideRequesters = remember { HashMap<Long, FocusRequester>() }
    val channelCellRequesters = remember { HashMap<Long, FocusRequester>() }
    val railRequesters = remember { HashMap<String, FocusRequester>() }
    var wasDayPickerOpen by remember { mutableStateOf(false) }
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
    LaunchedEffect(countryOpen) {
        if (countryOpen) {
            wasCountryOpen = true
            if (countryCounts.isEmpty() && sourceIds.isNotEmpty()) {
                countryCounts = repo.loadCountryChannelCounts(sourceIds)
            }
        } else if (wasCountryOpen) {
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

    // Startowe dane i polskie kategorie z EPG (odswiezane rowniez przy zmianie filtra kraju).
    LaunchedEffect(prefs.preferredCountry, prefs.onlyPreferredCountry) {
        stateStore.ensureLoaded()
        val srcs = repo.activeSources().map { it.id }
        sourceIds = srcs
        val loadedCats = repo.loadAvailableEpgCategories(srcs, System.currentTimeMillis())
        epgCategories = loadedCats
        val valid = activeFilterId == FILTER_CONTINUE ||
            activeFilterId == FILTER_FAV ||
            activeFilterId == FILTER_ALL ||
            loadedCats.any { it.filterId == activeFilterId }
        if (!valid) {
            pendingFilterId = FILTER_CONTINUE
            activeFilterId = FILTER_CONTINUE
        }
    }

    // Dedykowany pasek „Ulubione”: najpierw Live, potem nowe nieobejrzane z archiwum, dalej wszystkie pozostale ulubione (bez odcinkow na filmach!).
    val favFollowedBadge = stringResource(R.string.nuvio_fav_followed_label)
    val favNewBadge = stringResource(R.string.nuvio_status_new)
    val newEpBadge = stringResource(R.string.nuvio_status_new_ep)
    val newEditionBadge = stringResource(R.string.nuvio_status_new_edition)
    LaunchedEffect(activeFilterId, followedShows, sourceIds, watchRecords, nowMsTick / 300_000L) {
        if (sourceIds.isEmpty() || followedShows.isEmpty()) {
            favRailTiles = emptyList()
            favNewCount = 0
            loadingFav = false
            return@LaunchedEffect
        }
        if (activeFilterId != FILTER_FAV) {
            // Nie blokuj startu przewodnika 24 zapytaniami FTS — odswiez w tle z opoznieniem.
            delay(1200L)
        }
        loadingFav = true
        val nowMs = System.currentTimeMillis()
        val liveItems = ArrayList<NuvioTile>()
        val archiveItems = ArrayList<NuvioTile>()
        val fallbackChannel = channels.firstOrNull() ?: repo.loadChannelsWindow(sourceIds, limit = 1).firstOrNull()
        val firstHitByShow = HashMap<String, Pair<NuvioChannel, NuvioProgramme>>()

        for (show in followedShows.take(24)) {
            val hits = repo.searchProgrammesFts(
                query = show.title,
                fromMs = nowMs - 7L * 86_400_000L,
                toMs = nowMs + 48L * 3_600_000L,
                limit = 24,
            ).filter { (_, pr) -> NuvioShowIdentity.normalizeTitle(pr.title) == show.showKey }
            if (hits.isEmpty()) continue
            firstHitByShow[show.showKey] = hits.first()
            val airings = NuvioShowIdentity.dedupeAndOrderAirings(
                raw = hits,
                nowMs = nowMs,
                isPlayableArchive = { ch, p ->
                    val days = catchupDepth.realDaysFor(ch).coerceAtLeast(1)
                    ch.catchup && p.stopMs <= nowMs && p.startMs >= nowMs - days * 86_400_000L
                },
            )
            for (airing in airings) {
                val isMovie = NuvioEpgCategories.isMovie(airing.programme.title, airing.programme.category, airing.programme.description)
                val safeEp = if (isMovie) null else airing.programme.episodeLabel
                val isSeries = !isMovie && NuvioEpgCategories.isSeries(airing.programme.title, airing.programme.category, safeEp)
                when (airing.kind) {
                    NuvioAiringKind.LIVE -> {
                        val cover = coverResolver.cachedCoverOrNull(airing.programme)
                        liveItems.add(
                            NuvioTile(
                                channel = airing.channel,
                                programme = airing.programme,
                                mark = NuvioTileMark.LIVE,
                                progress = airing.programme.progressAt(nowMs),
                                series = isSeries,
                                extra = safeEp,
                                resolvedImageUrl = cover,
                            ),
                        )
                    }
                    NuvioAiringKind.ARCHIVE -> {
                        val epKey = airing.episodeKey.ifEmpty { NuvioShowIdentity.normalizeTitle(airing.programme.title) }
                        if (stateStore.watchStatusFor(airing.programme.title, epKey) != NuvioWatchStatus.WATCHED) {
                            val cover = coverResolver.cachedCoverOrNull(airing.programme)
                            val cyclic = NuvioEpgCategories.isCyclicNews(airing.programme.title, airing.programme.category)
                            archiveItems.add(
                                NuvioTile(
                                    channel = airing.channel,
                                    programme = airing.programme,
                                    mark = NuvioTileMark.ARCHIVE,
                                    series = isSeries,
                                    extra = when {
                                        safeEp != null -> safeEp
                                        cyclic -> newEditionBadge
                                        else -> favNewBadge
                                    },
                                    resolvedImageUrl = cover,
                                ),
                            )
                        }
                    }
                    NuvioAiringKind.SOON -> Unit
                }
            }
        }
        val activeCombined = (liveItems + archiveItems).distinctBy { it.key }
        val activeShowKeys = activeCombined.mapNotNull { it.programme?.let { pr -> NuvioShowIdentity.normalizeTitle(pr.title) } }.toHashSet()

        // Pozostałe ulubione programy (także te bez bieżących emisji Live ani nowych w Archiwum).
        val restItems = ArrayList<NuvioTile>()
        for (show in followedShows) {
            if (show.showKey in activeShowKeys) continue
            val hit = firstHitByShow[show.showKey]
            val ch = hit?.first ?: fallbackChannel ?: continue
            val prog = hit?.second ?: NuvioProgramme(
                id = 0L,
                sourceId = ch.sourceId,
                epgChannelId = ch.epgChannelId ?: "",
                startMs = nowMs + 3_600_000L,
                stopMs = nowMs + 7_200_000L,
                title = show.title,
            )
            val cover = coverResolver.cachedCoverOrNull(prog) ?: prog.imageUrl
            restItems.add(
                NuvioTile(
                    channel = ch,
                    programme = prog,
                    mark = NuvioTileMark.SOON,
                    series = false,
                    extra = favFollowedBadge,
                    resolvedImageUrl = cover,
                ),
            )
        }

        val combined = (activeCombined + restItems).distinctBy { it.key }.take(28)
        favRailTiles = combined
        favNewCount = activeCombined.size
        loadingFav = false

        if (combined.isNotEmpty()) {
            coverResolver.resolveAndPrefetchTiles(combined) { updated ->
                favRailTiles = updated
            }
        }
    }

    // Dedykowany pasek „Ostatnie”: nawyk czasowy jako #1 + podbicie ulubionych za <=15 min + historia ogladania.
    LaunchedEffect(resumes, recents, watchRecords, habitEvents, followedShows, sourceIds, nowMsTick / 300_000L) {
        if (sourceIds.isEmpty()) {
            continueRailTiles = emptyList()
            loadingContinue = false
            return@LaunchedEffect
        }
        loadingContinue = true
        val nowMs = System.currentTimeMillis()
        val seenChannelStart = HashSet<Pair<Long, Long>>()
        val seenChannelTitle = HashSet<Pair<Long, String>>()
        val seenShowForNewCheck = HashSet<String>()
        val built = ArrayList<NuvioTile>(20)

        // 1. Nauka nawykow czasowych: program ogladany zwykle o tej porze dnia -> na pierwsza pozycje (#1) w Ostatnie!
        val topHabit = NuvioHabitEngine.scoreForWindow(habitEvents, nowMs).firstOrNull()
        if (topHabit != null) {
            val habitHits = repo.searchProgrammesFts(
                query = topHabit.title,
                fromMs = nowMs - 4 * 3_600_000L,
                toMs = nowMs + 60 * 60_000L,
                limit = 8,
            ).filter { (_, pr) -> NuvioShowIdentity.normalizeTitle(pr.title) == topHabit.showKey }
            val pickedHabit = habitHits.firstOrNull { (_, pr) -> pr.isLiveAt(nowMs) }
                ?: habitHits.firstOrNull { (ch, pr) -> ch.catchup && pr.isPastAt(nowMs) }
                ?: habitHits.firstOrNull { (_, pr) -> pr.startMs > nowMs }
            val habitCh = pickedHabit?.first ?: repo.getChannel(topHabit.channelId)
            val habitPr = pickedHabit?.second ?: habitCh?.let { ch ->
                val row = repo.loadGuideRow(ch, nowMs - 3_600_000L, nowMs + 2 * 3_600_000L, withDescription = false)
                row.firstOrNull { NuvioShowIdentity.normalizeTitle(it.title) == topHabit.showKey }
                    ?: row.firstOrNull { it.isLiveAt(nowMs) }
            }
            if (habitCh != null && habitPr != null) {
                val isLive = habitPr.isLiveAt(nowMs)
                val isArch = !isLive && habitPr.isPastAt(nowMs) && habitCh.catchup
                val isCyclic = NuvioEpgCategories.isCyclicNews(habitPr.title, habitPr.category)
                val isMov = NuvioEpgCategories.isMovie(habitPr.title, habitPr.category, habitPr.description)
                val extraTag = when {
                    isLive && isCyclic -> newEditionBadge
                    isArch && isCyclic -> newEditionBadge
                    isArch && !isMov -> newEpBadge
                    !isLive && habitPr.startMs > nowMs -> "Za ${((habitPr.startMs - nowMs + 59_999L) / 60_000L).coerceAtLeast(1)} min"
                    else -> null
                }
                seenChannelStart.add(habitCh.id to habitPr.startMs)
                seenChannelTitle.add(habitCh.id to topHabit.showKey)
                built.add(
                    NuvioTile(
                        channel = habitCh,
                        programme = habitPr,
                        mark = when {
                            isLive -> NuvioTileMark.LIVE
                            isArch -> NuvioTileMark.ARCHIVE
                            else -> NuvioTileMark.SOON
                        },
                        progress = if (isLive) habitPr.progressAt(nowMs) else null,
                        series = !isMov && !isCyclic && habitPr.episodeLabel != null,
                        extra = extraTag,
                        resolvedImageUrl = coverResolver.cachedCoverOrNull(habitPr) ?: habitPr.imageUrl,
                    ),
                )
            }
        }

        // 2. Podbicie ulubionych zaczynajacych sie w ciagu najblizszych 15 minut.
        if (followedShows.isNotEmpty()) {
            val upcomingCandidates = ArrayList<Pair<NuvioChannel, NuvioProgramme>>()
            for (show in followedShows.take(8)) {
                val hits = repo.searchProgrammesFts(
                    query = show.title,
                    fromMs = nowMs,
                    toMs = nowMs + 16 * 60_000L,
                    limit = 4,
                )
                upcomingCandidates.addAll(hits)
            }
            val within15 = NuvioHabitEngine.findUpcomingFavoritesWithin15Min(followedShows, upcomingCandidates, nowMs)
            for (up in within15) {
                val sk = NuvioShowIdentity.normalizeTitle(up.programme.title)
                if (!seenChannelStart.add(up.channel.id to up.programme.startMs)) continue
                if (sk.isNotEmpty()) seenChannelTitle.add(up.channel.id to sk)
                built.add(
                    NuvioTile(
                        channel = up.channel,
                        programme = up.programme,
                        mark = NuvioTileMark.SOON,
                        series = false,
                        extra = "Za ${up.minutesUntilStart} min",
                        resolvedImageUrl = coverResolver.cachedCoverOrNull(up.programme) ?: up.programme.imageUrl,
                    ),
                )
            }
        }

        suspend fun buildHistoryTile(
            ch: NuvioChannel,
            pr: NuvioProgramme,
            resume: pl.iptv.owntv.uinuvio.engine.NuvioResumeEntry?,
            watchedAtMs: Long,
        ): NuvioTile {
            val days = if (ch.catchup) catchupDepth.realDaysFor(ch).coerceAtLeast(1) else 0
            val inCatchup = ch.catchup && pr.startMs >= nowMs - days * 86_400_000L
            val isLive = pr.isLiveAt(nowMs)
            val hasTs = resume != null && resume.positionMs > pr.startMs + 5_000L
            val canResumeTs = hasTs && inCatchup && (pr.isPastAt(nowMs) || isLive)

            // Jeśli użytkownik oglądał starszy odcinek lub wydanie programu informacyjnego/cyklicznego,
            // sprawdź czy zaczęło się lub pojawiło w archiwum nowsze wydanie/odcinek.
            val showKey = NuvioShowIdentity.normalizeTitle(pr.title)
            var upgradedTile: NuvioTile? = null
            if (!canResumeTs && showKey.isNotEmpty() && seenShowForNewCheck.size < 10 && seenShowForNewCheck.add(showKey)) {
                val newerHits = repo.searchProgrammesFts(
                    query = NuvioShowIdentity.showDisplayTitle(pr.title),
                    fromMs = maxOf(watchedAtMs, pr.stopMs) + 60_000L,
                    toMs = nowMs + 15 * 60_000L,
                    limit = 10,
                ).filter { (hitCh, hitPr) ->
                    NuvioShowIdentity.normalizeTitle(hitPr.title) == showKey &&
                        hitPr.startMs > pr.startMs + 60_000L &&
                        (hitPr.isLiveAt(nowMs) || (hitCh.catchup && hitPr.isPastAt(nowMs)))
                }
                val bestNewer = newerHits.firstOrNull { (_, hp) -> hp.isLiveAt(nowMs) }
                    ?: newerHits.maxByOrNull { (_, hp) -> hp.startMs }
                if (bestNewer != null) {
                    val (nCh, nPr) = bestNewer
                    val epKey = NuvioShowIdentity.episodeKey(nPr.title, nPr.description, nPr.episodeLabel)
                        .ifEmpty { "${showKey}_${nPr.startMs}" }
                    if (stateStore.watchStatusFor(nPr.title, epKey) != NuvioWatchStatus.WATCHED) {
                        val isCyclic = NuvioEpgCategories.isCyclicNews(nPr.title, nPr.category)
                        val isMovie = NuvioEpgCategories.isMovie(nPr.title, nPr.category, nPr.description)
                        val nIsLive = nPr.isLiveAt(nowMs)
                        upgradedTile = NuvioTile(
                            channel = nCh,
                            programme = nPr,
                            mark = if (nIsLive) NuvioTileMark.LIVE else NuvioTileMark.ARCHIVE,
                            progress = if (nIsLive) nPr.progressAt(nowMs) else null,
                            series = !isMovie && !isCyclic,
                            extra = if (isCyclic) newEditionBadge else if (!isMovie) newEpBadge else favNewBadge,
                            resolvedImageUrl = coverResolver.cachedCoverOrNull(nPr) ?: nPr.imageUrl,
                        )
                    }
                }
            }
            if (upgradedTile != null) return upgradedTile

            val isMovie = NuvioEpgCategories.isMovie(pr.title, pr.category, pr.description)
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
                series = !isMovie && pr.episodeLabel != null,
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
            built.add(buildHistoryTile(ch, pr, res, res.updatedMs))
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
            built.add(buildHistoryTile(ch, pr, matchingResume, rec.watchedAtMs))
        }

        continueRailTiles = built
        loadingContinue = false

        if (built.isNotEmpty()) {
            coverResolver.resolveAndPrefetchTiles(built) { updated ->
                continueRailTiles = updated
            }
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
        val epgCat = NuvioEpgCategory.fromFilterId(activeFilterId)
        val catArg = if (activeFilterId > 0L) activeFilterId else null
        val onlyIds = when (activeFilterId) {
            FILTER_FAV -> favIds.take(160).takeIf { it.isNotEmpty() }
            else -> null
        }
        val nowLoadMs = System.currentTimeMillis()
        // Natychmiast wczytaj cache kafelkow kategorii, aby uniknac migotania pustego paska przy zmianie zakladki.
        if (epgCat != null || activeFilterId == FILTER_ALL) {
            val key = epgCat?.id ?: "all"
            val cached = stateStore.loadRailCache(0L, "cat_$key", nowLoadMs)
            categoryRailTiles = cached
        }
        val firstBatch = if (epgCat != null) {
            repo.loadChannelsForEpgCategory(sourceIds, epgCat, nowLoadMs, PAGE_CHANNELS)
        } else {
            repo.loadChannelsWindow(
                sourceIds = sourceIds,
                categoryId = catArg,
                onlyChannelIds = onlyIds,
                offset = 0,
                limit = PAGE_CHANNELS,
            )
        }
        channels = firstBatch
        hasMoreChannels = firstBatch.size == PAGE_CHANNELS && onlyIds == null && epgCat == null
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

        // Odswiez pasek kafelkow kategorii EPG najpopularniejszymi aktualnymi programami ze WSZYSTKICH kanalow kategorii.
        if (epgCat != null || activeFilterId == FILTER_ALL) {
            val nowMs = System.currentTimeMillis()
            val railT0 = SystemClock.elapsedRealtime()
            val builtTiles = repo.loadCategoryTopProgrammes(sourceIds, epgCat, nowMs, limit = 18)
            ExtUiBenchBus.recordMetric(
                "category_rail_ms",
                SystemClock.elapsedRealtime() - railT0,
                "cat=${epgCat?.id ?: "all"} count=${builtTiles.size}",
            )
            categoryRailTiles = builtTiles
            if (builtTiles.isNotEmpty()) {
                val key = epgCat?.id ?: "all"
                stateStore.saveRailCache(0L, "cat_$key", builtTiles)
                coverResolver.resolveAndPrefetchTiles(builtTiles) { snapshotUpdated ->
                    categoryRailTiles = snapshotUpdated
                    stateStore.saveRailCache(0L, "cat_$key", snapshotUpdated)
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

    NuvioScreen(padded = false) {
        val dayLabel = when (dayOffset) {
            0 -> stringResource(R.string.nuvio_day_today)
            -1 -> stringResource(R.string.nuvio_day_yesterday)
            1 -> stringResource(R.string.nuvio_day_tomorrow)
            else -> remember(dayOffset) {
                val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, dayOffset) }
                dayFmt.format(c.time)
            }
        }
        val selCh = selectedChannel
        val showTopPreview = gridFocused && prefs.previewEnabled && selCh != null

        Box(Modifier.fillMaxSize()) {
            // Warstwa 1 (tlo TopEnd): podglad Live 520x288 dp rozlewajacy sie do krawedzi ekranu 1:1 z NiuniaLiveTv
            if (showTopPreview && selCh != null) {
                val nowMs = nowMsTick
                val isUnavailable = (unavailableUntil[selCh.id] ?: 0L) > nowMs
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
                    NuvioLivePreviewBox(
                        channel = selCh,
                        programme = selectedProgramme,
                        previewEnabled = prefs.previewEnabled,
                        reducedMotion = prefs.reducedMotion,
                        activePreviewChannelId = snap.previewChannelId,
                        isUnavailable = isUnavailable,
                        bridge = bridge,
                        modifier = Modifier.size(width = 520.dp, height = 288.dp),
                        showOverlayChrome = false,
                    )
                }
            }

            // Warstwa 2 (glowna kolumna bez przerw miedzy top-bandem a filtrami/EPG)
            Column(Modifier.fillMaxSize()) {
                if (loadingChannels && channels.isEmpty()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = NuvioSpacing.Space40, vertical = NuvioSpacing.Space20)
                            .padding(top = 56.dp),
                    ) {
                        NuvioGuideSkeleton()
                    }
                } else {
                    if (dayPickerOpen) {
                        val dayOffsets = remember(maxCatchupDays) { ((-maxCatchupDays)..MAX_FUTURE_DAYS).toList().reversed() }
                        LazyRow(
                            modifier = Modifier.padding(
                                start = NuvioSpacing.Space40,
                                end = NuvioSpacing.Space40,
                                top = 68.dp,
                                bottom = NuvioSpacing.Space4,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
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

                    // Stale pasmo gorne (236 dp — top=74 dp pod nawigacje, zero pustej szczeliny przed chipami)
                    Box(Modifier.fillMaxWidth().height(236.dp)) {
                        if (showTopPreview && selCh != null) {
                            val nowMs = nowMsTick
                            val pr = selectedProgramme
                            val isMoviePr = pr != null && NuvioEpgCategories.isMovie(pr.title, pr.category, pr.description)
                            val (statusText, statusKind) = when {
                                pr?.isLiveAt(nowMs) == true -> stringResource(R.string.nuvio_status_live) to NuvioTagKind.Live
                                pr != null && pr.isPastAt(nowMs) && selCh.catchup -> stringResource(R.string.nuvio_status_archive) to NuvioTagKind.Archive
                                pr != null && !isMoviePr && !pr.episodeLabel.isNullOrBlank() -> pr.episodeLabel to NuvioTagKind.Badge
                                else -> null to NuvioTagKind.Chip
                            }
                            val timeMeta = listOfNotNull(
                                pr?.let { "${timeFmt.format(Date(it.startMs))}–${timeFmt.format(Date(it.stopMs))}" },
                                if (!isMoviePr) pr?.episodeLabel else null,
                                pr?.category ?: selCh.categoryName,
                            ).joinToString(" · ")
                            NuvioContentBlock(
                                title = pr?.title ?: selCh.displayName,
                                subtitle = selCh.displayName,
                                metaTag = statusText,
                                metaTagKind = statusKind,
                                metaTrailing = timeMeta.ifBlank { null },
                                description = pr?.description?.takeIf { it.isNotBlank() },
                                logoUrl = selCh.logoUrl,
                                modifier = Modifier
                                    .padding(start = NuvioSpacing.Space40, top = if (dayPickerOpen) NuvioSpacing.Space8 else 74.dp)
                                    .width(440.dp),
                            )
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
                            val railEmptyMsg = when (activeFilterId) {
                                FILTER_CONTINUE -> stringResource(R.string.nuvio_rail_continue_empty)
                                FILTER_FAV -> stringResource(R.string.nuvio_rail_fav_empty)
                                else -> stringResource(R.string.nuvio_rail_no_guide)
                            }
                            val showMoreHistoryCard = activeFilterId == FILTER_CONTINUE && !railLoading
                            val historyMoreLabel = stringResource(R.string.nuvio_more_history)
                            val historyMoreSub = stringResource(R.string.nuvio_more_history_sub)
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .padding(top = if (dayPickerOpen) 0.dp else 74.dp)
                                    .onFocusChanged { if (it.hasFocus) gridFocused = false },
                            ) {
                                if (shownRailTiles.isEmpty() && !showMoreHistoryCard) {
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = NuvioSpacing.Space40, vertical = NuvioSpacing.Space12),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        NuvioRowStatus(
                                            message = if (railLoading) stringResource(R.string.nuvio_rail_loading) else railEmptyMsg,
                                            loading = railLoading,
                                        )
                                    }
                                } else {
                                    LazyRow(
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(
                                            start = NuvioSpacing.Space40,
                                            end = NuvioSpacing.Space40,
                                            top = 6.dp,
                                            bottom = NuvioSpacing.Space12,
                                        ),
                                        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
                                        verticalAlignment = Alignment.Top,
                                    ) {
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
                                                (activeFilterId == FILTER_FAV && tile.mark == NuvioTileMark.ARCHIVE) ||
                                                tile.extra == newEpBadge ||
                                                tile.extra == newEditionBadge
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
                                                series = tile.series,
                                                logoUrl = tile.channel.logoUrl,
                                                channelFallbackLabel = tile.channel.displayName,
                                                focusRequester = tileReq,
                                                onClick = {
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
                                                                bridge.stopPreview()
                                                                onPlayArchive(tile.channel, prog, 0L)
                                                            } else {
                                                                bridge.stopPreview()
                                                                onOpenProgramme(tile.channel, prog)
                                                            }
                                                        }
                                                        activeFilterId == FILTER_FAV -> {
                                                            if (tile.mark == NuvioTileMark.LIVE) onPlayLive(tile.channel, channels)
                                                            else if (tile.mark == NuvioTileMark.ARCHIVE && tile.channel.catchup) {
                                                                bridge.stopPreview()
                                                                onPlayArchive(tile.channel, prog, 0L)
                                                            } else {
                                                                bridge.stopPreview()
                                                                onOpenProgramme(tile.channel, prog)
                                                            }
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
                                        if (showMoreHistoryCard) {
                                            item(key = "more_history_card") {
                                                NuvioMoreCard(
                                                    label = historyMoreLabel,
                                                    subtitle = historyMoreSub,
                                                    icon = "history",
                                                    onClick = {
                                                        bridge.stopPreview()
                                                        onOpenRecents()
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Pasek filtrow: bezposrednio pod kaflami (height = 56 dp 1:1 z NiuniaLiveTv)
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .onFocusChanged { if (it.hasFocus) gridFocused = false },
                        contentPadding = PaddingValues(start = NuvioSpacing.Space40, end = 120.dp),
                        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                        verticalAlignment = Alignment.Top,
                    ) {
                        item {
                            NuvioButton(
                                label = stringResource(R.string.nuvio_filter_continue),
                                kind = NuvioButtonKind.Chip,
                                selected = activeFilterId == FILTER_CONTINUE,
                                focusRequester = continueTabFocus,
                                onClick = { pendingFilterId = FILTER_CONTINUE; activeFilterId = FILTER_CONTINUE },
                                onLongClick = {
                                    bridge.stopPreview()
                                    onOpenRecents()
                                },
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
                        item {
                            NuvioButton(
                                label = stringResource(R.string.nuvio_filter_all),
                                kind = NuvioButtonKind.Chip,
                                selected = activeFilterId == FILTER_ALL,
                                onClick = { pendingFilterId = FILTER_ALL; activeFilterId = FILTER_ALL },
                                onFocus = { if (it) pendingFilterId = FILTER_ALL },
                            )
                        }
                        if (epgCategories.isNotEmpty()) {
                            item {
                                NuvioDivider(
                                    Modifier
                                        .height(20.dp)
                                        .width(NuvioSize.Stroke1),
                                )
                            }
                        }
                        items(epgCategories, key = { it.id }) { cat ->
                            NuvioButton(
                                label = cat.labelPl,
                                kind = NuvioButtonKind.Chip,
                                selected = activeFilterId == cat.filterId,
                                onClick = { pendingFilterId = cat.filterId; activeFilterId = cat.filterId },
                                onFocus = { if (it) pendingFilterId = cat.filterId },
                            )
                        }
                        item {
                            val countrySelected = !prefs.preferredCountry.equals("ALL", ignoreCase = true)
                            val cLabel = if (countrySelected) {
                                val canon = NuvioCountryDetector.canonicalCode(prefs.preferredCountry)
                                val plName = Locale("", canon).getDisplayCountry(Locale("pl"))
                                    .takeIf { it.isNotBlank() && !it.equals(canon, true) } ?: canon
                                val cnt = countryCounts[canon]
                                if (cnt != null && cnt > 0) "$plName ($cnt)" else plName
                            } else {
                                stringResource(R.string.nuvio_filter_country)
                            }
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

                    // Os czasu + siatka EPG bezposrednio pod paskiem filtrow
                    if (!loadingChannels && channels.isEmpty()) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = NuvioSpacing.Space40, vertical = NuvioSpacing.Space20),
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

                        NuvioEpgGridHeader(
                            winStartMs = winStartMs,
                            spanMinutes = EPG_WINDOW_MINUTES,
                            stepMinutes = EPG_STEP_MINUTES,
                            nowMs = nowMs,
                            timeFmt = timeFmt,
                            dayFmt = dayFmt,
                            snapHalfHour = ::snapHalfHour,
                            modifier = Modifier.padding(horizontal = NuvioSpacing.Space40),
                        )

                        LazyColumn(
                            state = gridListState,
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                            contentPadding = PaddingValues(
                                start = NuvioSpacing.Space40,
                                end = NuvioSpacing.Space40,
                                top = NuvioSpacing.Space4,
                                bottom = 56.dp,
                            ),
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
                                            stateStore.saveReturnFocus("GUIDE", ch.id, prog?.startMs ?: nowMs)
                                            when {
                                                prog == null -> onPlayLive(ch, channels)
                                                prog.isLiveAt(nowMs) -> onPlayLive(ch, channels)
                                                prog.isPastAt(nowMs) && ch.catchup -> {
                                                    bridge.stopPreview()
                                                    onPlayArchive(ch, prog, 0L)
                                                }
                                                else -> {
                                                    bridge.stopPreview()
                                                    onOpenProgramme(ch, prog)
                                                }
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
            }

            // Warstwa 3: plywajacy pasek nawigacji u gory nad podgladem wideo (1:1 z NiuniaLiveTv)
            Box(
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = NuvioSpacing.Space40, vertical = NuvioSpacing.Space16),
            ) {
                NuvioNavigation(
                    activeTab = NuvioNavTab.TODAY,
                    onSearch = { bridge.stopPreview(); onOpenSearch() },
                    onToday = { dayPickerOpen = !dayPickerOpen },
                    onDiscover = { bridge.stopPreview(); onOpenDiscover() },
                    onSettings = { bridge.stopPreview(); onOpenSettings() },
                    dayLabel = dayLabel,
                    daySelected = dayOffset != 0 || dayPickerOpen,
                    onDayClick = { dayPickerOpen = !dayPickerOpen },
                    todayFocusRequester = dayButtonFocus,
                    modifier = Modifier.onFocusChanged { if (it.hasFocus) gridFocused = false },
                )
            }

            // Warstwa 4: dolny pasek z biezacym programem wybranego kanalu, gdy top-preview jest ukryty
            if (!showTopPreview && selCh != null) {
                val pr = selectedProgramme
                Row(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomStart)
                        .background(Brush.verticalGradient(0f to Color.Transparent, 1f to p.bg))
                        .padding(horizontal = NuvioSpacing.Space40, vertical = NuvioSpacing.Space12),
                    horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NuvioText(selCh.displayName, variant = NuvioTextVariant.Label, tone = NuvioTone.Secondary, lines = 1)
                    if (pr != null) {
                        NuvioText("·", variant = NuvioTextVariant.LabelSmall, tone = NuvioTone.Tertiary)
                        NuvioText(pr.title, variant = NuvioTextVariant.Body, lines = 1, modifier = Modifier.weight(1f, fill = false))
                        NuvioText(
                            "${timeFmt.format(Date(pr.startMs))}–${timeFmt.format(Date(pr.stopMs))}",
                            variant = NuvioTextVariant.CaptionRegular,
                            tone = NuvioTone.Tertiary,
                            lines = 1,
                        )
                    }
                }
            }
        }
    }

    // Panele nalozone na przewodnik (organizm NuvioScreen / NuvioOverlay)
    Box(Modifier.fillMaxSize()) {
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
        if (countryOpen) {
            NuvioCountryPanel(
                preferredCountry = prefs.preferredCountry,
                onlyPreferred = prefs.onlyPreferredCountry,
                channelCounts = countryCounts,
                recentCountries = recentCountries,
                onSelectCountry = { code ->
                    stateStore.recordCountryPick(code)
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
                } else if (programme?.episodeLabel != null &&
                    !NuvioEpgCategories.isMovie(programme.title, programme.category, programme.description) &&
                    !programme.isPastAt(nowMs) &&
                    width > 130.dp
                ) {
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
