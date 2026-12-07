package pl.iptv.owntv.uinuvio.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.iptv.owntv.uinuvio.R
import pl.iptv.owntv.uinuvio.catchup.NuvioCoverResolver
import pl.iptv.owntv.uinuvio.ds.NuvioButton
import pl.iptv.owntv.uinuvio.ds.NuvioButtonKind
import pl.iptv.owntv.uinuvio.ds.NuvioCardStatus
import pl.iptv.owntv.uinuvio.ds.NuvioChipRow
import pl.iptv.owntv.uinuvio.ds.NuvioCollection
import pl.iptv.owntv.uinuvio.ds.NuvioDiscoverHero
import pl.iptv.owntv.uinuvio.ds.NuvioDiscoverSkeleton
import pl.iptv.owntv.uinuvio.ds.NuvioListRow
import pl.iptv.owntv.uinuvio.ds.NuvioNavTab
import pl.iptv.owntv.uinuvio.ds.NuvioNavigation
import pl.iptv.owntv.uinuvio.ds.NuvioOverlay
import pl.iptv.owntv.uinuvio.ds.NuvioPosterCard
import pl.iptv.owntv.uinuvio.ds.NuvioRowKind
import pl.iptv.owntv.uinuvio.ds.NuvioScreen
import pl.iptv.owntv.uinuvio.ds.NuvioSize
import pl.iptv.owntv.uinuvio.ds.NuvioSpacing
import pl.iptv.owntv.uinuvio.ds.NuvioTagKind
import pl.iptv.owntv.uinuvio.ds.NuvioText
import pl.iptv.owntv.uinuvio.ds.NuvioTextVariant
import pl.iptv.owntv.uinuvio.ds.NuvioTone
import pl.iptv.owntv.uinuvio.ds.NuvioTrailing
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioCountryDetector
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioEpgCategories
import pl.iptv.owntv.uinuvio.engine.NuvioEpgCategory
import pl.iptv.owntv.uinuvio.engine.NuvioHabitEngine
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioShowIdentity
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import pl.iptv.owntv.uinuvio.engine.NuvioTile
import pl.iptv.owntv.uinuvio.engine.NuvioTileMark
import pl.iptv.owntv.uinuvio.engine.NuvioWatchStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class DiscoverTypeFilter { ALL, MOVIE, SERIES, SHOW }
private enum class DiscoverYearFilter { ALL, Y2020_PLUS, Y2010_2019, OLDER }
private enum class DiscoverRatingFilter { ALL, R7_PLUS, R8_PLUS }
private enum class DiscoverAvailFilter { ALL, LIVE, ARCHIVE }

private data class DiscoverItem(
    val tile: NuvioTile,
    val category: NuvioEpgCategory?,
    val countryCode: String?,
    val isMovie: Boolean,
    val isSeries: Boolean,
    val rating10: Double?,
    val sortTimestampMs: Long,
    val isWatched: Boolean,
)

/**
 * Zjednoczony ekran Odkrywaj + Historia (KE `DiscoverScreen` renderowany ściśle na
 * organizmach Niuni: `NuvioScreen`, `NuvioNavigation`, `NuvioDiscoverHero`,
 * `NuvioChipRow`, `NuvioCollection`, `NuvioPosterCard`, `NuvioOverlay`, `NuvioDiscoverSkeleton`).
 */
@Composable
fun NuvioDiscoverScreen(
    repo: NuvioEngineRepository,
    stateStore: NuvioStateStore,
    coverResolver: NuvioCoverResolver,
    favoriteIds: Set<Long>,
    initialWatchedOnly: Boolean = false,
    onBack: () -> Unit,
    onOpenGuide: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onPlayLive: (NuvioChannel) -> Unit,
    onPlayArchive: (NuvioChannel, NuvioProgramme, Long) -> Unit,
    onOpenProgramme: (NuvioChannel, NuvioProgramme) -> Unit,
) {
    val prefs by stateStore.prefs.collectAsState()
    val resumes by stateStore.resumes.collectAsState()
    val recents by stateStore.recents.collectAsState()
    val watchRecords by stateStore.watchRecords.collectAsState()
    val followedShows by stateStore.followedShows.collectAsState()
    val habitEvents by stateStore.habitEvents.collectAsState()
    val recentCountries by stateStore.recentCountries.collectAsState()
    val scope = rememberCoroutineScope()

    var watchedOnly by remember { mutableStateOf(initialWatchedOnly) }
    LaunchedEffect(initialWatchedOnly) {
        watchedOnly = initialWatchedOnly
    }

    var typeFilter by remember { mutableStateOf(DiscoverTypeFilter.ALL) }
    var categoryFilter by remember { mutableStateOf<NuvioEpgCategory?>(null) }
    var countryFilter by remember { mutableStateOf<String?>(null) }
    var yearFilter by remember { mutableStateOf(DiscoverYearFilter.ALL) }
    var ratingFilter by remember { mutableStateOf(DiscoverRatingFilter.ALL) }
    var availFilter by remember { mutableStateOf(DiscoverAvailFilter.ALL) }

    var catPickerOpen by remember { mutableStateOf(false) }
    var countryPickerOpen by remember { mutableStateOf(false) }
    var menuTile by remember { mutableStateOf<NuvioTile?>(null) }

    var loading by remember { mutableStateOf(true) }
    var catalogPool by remember { mutableStateOf<List<DiscoverItem>>(emptyList()) }
    var historyPool by remember { mutableStateOf<List<DiscoverItem>>(emptyList()) }
    var countryCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    val resolvedCovers = remember { mutableStateMapOf<String, String>() }

    var focusedTile by remember { mutableStateOf<NuvioTile?>(null) }
    var heroTile by remember { mutableStateOf<NuvioTile?>(null) }
    var contentFocused by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }

    val filtersFocus = remember { FocusRequester() }
    val returnFocus = remember { FocusRequester() }
    var pendingReturnKey by remember { mutableStateOf<String?>(null) }
    val gridState = rememberLazyListState()
    val nowMs = System.currentTimeMillis()
    val plLocale = remember { Locale("pl") }

    // Zbiorczy loader katalogu EPG (KE) + ujednoliconej historii oglądania (Obejrzane).
    LaunchedEffect(refreshTick, resumes.size, recents.size, watchRecords.size) {
        val hadData = catalogPool.isNotEmpty() || historyPool.isNotEmpty()
        if (!hadData) loading = true

        val sources = repo.activeSources().map { it.id }
        val loaded = withContext(Dispatchers.IO) {
            if (sources.isEmpty()) {
                return@withContext Triple(emptyList<DiscoverItem>(), emptyList<DiscoverItem>(), emptyMap<String, Int>())
            }
            val now = System.currentTimeMillis()
            val counts = runCatching { repo.loadCountryChannelCounts(sources) }.getOrDefault(emptyMap())
            val channels = repo.loadChannelsWindow(
                sourceIds = sources,
                limit = 64,
                respectDisabledCategories = false,
            )

            fun isArchivable(ch: NuvioChannel, pr: NuvioProgramme): Boolean {
                if (!ch.catchup || !pr.isPastAt(now)) return false
                val days = stateStore.getCatchupDepthDays(ch.sourceId) ?: ch.catchupDays.coerceAtLeast(7)
                return days > 0 && (now - pr.startMs) <= days * 86_400_000L
            }

            val rawPairs = ArrayList<Pair<NuvioChannel, NuvioProgramme>>(180)
            for (ch in channels.take(28)) {
                val rows = repo.loadGuideRow(ch, now - 6 * 3_600_000L, now + 6 * 3_600_000L, withDescription = true)
                rows.filter { it.isLiveAt(now) || isArchivable(ch, it) }
                    .forEach { rawPairs.add(ch to it) }
            }
            repo.loadEveningProgrammes(sources, now, limit = 24).forEach { rawPairs.add(it) }
            listOf("film", "serial", "dokument", "sport", "komedia", "kryminał", "informacj").forEach { kw ->
                repo.loadEpgGenreSample(sources, kw, now, limit = 18).forEach { rawPairs.add(it) }
            }

            val watchByKey = watchRecords.associateBy { it.key }
            val byShowKey = LinkedHashMap<String, DiscoverItem>(rawPairs.size)
            for ((ch, pr) in rawPairs) {
                val showKey = NuvioShowIdentity.normalizeTitle(pr.title)
                if (showKey.isEmpty()) continue
                val isLive = pr.isLiveAt(now)
                val isArch = isArchivable(ch, pr)
                val mark = when {
                    isLive -> NuvioTileMark.LIVE
                    isArch -> NuvioTileMark.ARCHIVE
                    else -> NuvioTileMark.SOON
                }
                val isMovie = NuvioEpgCategories.isMovie(pr.title, pr.category, pr.description)
                val isSeries = !isMovie && NuvioEpgCategories.isSeries(pr.title, pr.category, pr.episodeLabel)
                val cat = NuvioEpgCategories.classifyProgrammeCategory(pr.category, pr.title)
                    ?: NuvioEpgCategories.classifyChannelName(ch.name, ch.categoryName)
                val country = NuvioCountryDetector.detect(ch.name, ch.categoryName)
                val rating10 = parseRating10(pr.starRating)
                val epKey = NuvioShowIdentity.episodeKey(pr.title, pr.description, pr.episodeLabel)
                val isWatched = watchByKey["$showKey|$epKey"]?.status == NuvioWatchStatus.WATCHED
                val cachedCover = coverResolver.cachedCoverOrNull(pr) ?: pr.imageUrl
                val tile = NuvioTile(
                    channel = ch,
                    programme = pr,
                    mark = mark,
                    progress = if (isLive) pr.progressAt(now) else null,
                    series = isSeries,
                    resolvedImageUrl = cachedCover,
                )
                val candidate = DiscoverItem(
                    tile = tile,
                    category = cat,
                    countryCode = country,
                    isMovie = isMovie,
                    isSeries = isSeries,
                    rating10 = rating10,
                    sortTimestampMs = pr.startMs,
                    isWatched = isWatched,
                )
                val existing = byShowKey[showKey]
                if (existing == null || itemPriority(candidate) > itemPriority(existing)) {
                    byShowKey[showKey] = candidate
                }
            }

            // Zjednoczona historia („Obejrzane”) z resumes + recents + watchRecords.
            val histMap = LinkedHashMap<String, DiscoverItem>(64)
            val catalogByShow = byShowKey
            for (r in resumes) {
                val ch = repo.getChannel(r.channelId) ?: continue
                val matched = catalogByShow[NuvioShowIdentity.normalizeTitle(r.title)]
                val pr = matched?.tile?.programme ?: NuvioProgramme(
                    id = r.startMs,
                    sourceId = ch.sourceId,
                    epgChannelId = ch.epgChannelId.orEmpty(),
                    startMs = r.startMs,
                    stopMs = r.stopMs,
                    title = r.title,
                    episodeLabel = r.episodeLabel,
                    imageUrl = r.imageUrl,
                )
                val showKey = NuvioShowIdentity.normalizeTitle(pr.title).ifEmpty { "${r.channelId}|${r.startMs}" }
                val isMovie = NuvioEpgCategories.isMovie(pr.title, pr.category, pr.description)
                val isSeries = !isMovie && NuvioEpgCategories.isSeries(pr.title, pr.category, pr.episodeLabel)
                val mark = if (r.started) NuvioTileMark.RESUME else NuvioTileMark.ARCHIVE
                val tile = NuvioTile(
                    channel = ch,
                    programme = pr,
                    mark = mark,
                    progress = if (r.started) r.fraction else null,
                    series = isSeries,
                    resolvedImageUrl = coverResolver.cachedCoverOrNull(pr) ?: pr.imageUrl,
                )
                histMap[showKey] = DiscoverItem(
                    tile = tile,
                    category = matched?.category ?: NuvioEpgCategories.classifyChannelName(ch.name, ch.categoryName),
                    countryCode = NuvioCountryDetector.detect(ch.name, ch.categoryName),
                    isMovie = isMovie,
                    isSeries = isSeries,
                    rating10 = matched?.rating10 ?: parseRating10(pr.starRating),
                    sortTimestampMs = r.updatedMs,
                    isWatched = true,
                )
            }
            for (rec in recents) {
                val title = rec.programmeTitle?.takeIf { it.isNotBlank() } ?: continue
                val showKey = NuvioShowIdentity.normalizeTitle(title)
                if (showKey.isEmpty() || showKey in histMap) continue
                val ch = repo.getChannel(rec.channelId) ?: continue
                val matched = catalogByShow[showKey]
                val pr = matched?.tile?.programme ?: NuvioProgramme(
                    id = rec.startMs ?: rec.watchedAtMs,
                    sourceId = ch.sourceId,
                    epgChannelId = ch.epgChannelId.orEmpty(),
                    startMs = rec.startMs ?: rec.watchedAtMs,
                    stopMs = rec.stopMs ?: (rec.watchedAtMs + 3_600_000L),
                    title = title,
                )
                val isMovie = NuvioEpgCategories.isMovie(pr.title, pr.category, pr.description)
                val isSeries = !isMovie && NuvioEpgCategories.isSeries(pr.title, pr.category, pr.episodeLabel)
                val tile = NuvioTile(
                    channel = ch,
                    programme = pr,
                    mark = if (rec.isArchive) NuvioTileMark.ARCHIVE else NuvioTileMark.NONE,
                    series = isSeries,
                    resolvedImageUrl = coverResolver.cachedCoverOrNull(pr) ?: pr.imageUrl,
                )
                histMap[showKey] = DiscoverItem(
                    tile = tile,
                    category = matched?.category ?: NuvioEpgCategories.classifyChannelName(ch.name, ch.categoryName),
                    countryCode = NuvioCountryDetector.detect(ch.name, ch.categoryName),
                    isMovie = isMovie,
                    isSeries = isSeries,
                    rating10 = matched?.rating10 ?: parseRating10(pr.starRating),
                    sortTimestampMs = rec.watchedAtMs,
                    isWatched = true,
                )
            }

            Triple(
                byShowKey.values.toList(),
                histMap.values.sortedByDescending { it.sortTimestampMs },
                counts,
            )
        }

        catalogPool = loaded.first
        historyPool = loaded.second
        countryCounts = loaded.third
        pendingReturnKey = stateStore.consumeReturnFocus("DISCOVER")?.let { rf ->
            "${rf.channelId}|${rf.programmeStartMs}"
        }
        loading = false
    }

    // Filtry wspólne dla Odkrywaj i Historii („Obejrzane”).
    val activeSource = if (watchedOnly) historyPool else catalogPool
    val filteredItems = remember(
        activeSource,
        typeFilter,
        categoryFilter,
        countryFilter,
        yearFilter,
        ratingFilter,
        availFilter,
    ) {
        activeSource.filter { item ->
            val pr = item.tile.programme
            val typeOk = when (typeFilter) {
                DiscoverTypeFilter.ALL -> true
                DiscoverTypeFilter.MOVIE -> item.isMovie
                DiscoverTypeFilter.SERIES -> item.isSeries
                DiscoverTypeFilter.SHOW -> !item.isMovie && !item.isSeries
            }
            val catOk = categoryFilter == null || item.category == categoryFilter
            val countryOk = countryFilter == null || countryFilter == "ALL" ||
                NuvioCountryDetector.canonicalCode(item.countryCode ?: "") ==
                NuvioCountryDetector.canonicalCode(countryFilter!!)
            val yearOk = when (yearFilter) {
                DiscoverYearFilter.ALL -> true
                DiscoverYearFilter.Y2020_PLUS -> (pr?.year ?: 0) >= 2020
                DiscoverYearFilter.Y2010_2019 -> (pr?.year ?: 0) in 2010..2019
                DiscoverYearFilter.OLDER -> pr?.year != null && pr.year < 2010
            }
            val ratingOk = when (ratingFilter) {
                DiscoverRatingFilter.ALL -> true
                DiscoverRatingFilter.R7_PLUS -> (item.rating10 ?: 0.0) >= 7.0
                DiscoverRatingFilter.R8_PLUS -> (item.rating10 ?: 0.0) >= 8.0
            }
            val availOk = when (availFilter) {
                DiscoverAvailFilter.ALL -> true
                DiscoverAvailFilter.LIVE -> item.tile.mark == NuvioTileMark.LIVE
                DiscoverAvailFilter.ARCHIVE -> item.tile.mark == NuvioTileMark.ARCHIVE ||
                    item.tile.mark == NuvioTileMark.RESUME ||
                    item.tile.channel.catchup
            }
            typeOk && catOk && countryOk && yearOk && ratingOk && availOk
        }
    }

    // Rząd „Wybrane dla Ciebie na podstawie historii oglądania” — uwzględnia programy podobne
    // po kategorii, obsadzie/twórcach, słowach kluczowych tytułu/opisu i nawykach czasowych.
    val forYouItems = remember(
        watchedOnly,
        filteredItems,
        historyPool,
        followedShows,
        habitEvents,
    ) {
        if (watchedOnly) return@remember emptyList<DiscoverItem>()
        val historyShows = historyPool.mapNotNull { it.tile.programme }
        val catCounts = HashMap<NuvioEpgCategory, Int>()
        val peopleTokens = HashSet<String>()
        val topicTokens = HashSet<String>()
        val watchedKeys = HashSet<String>()
        historyPool.forEach { item ->
            item.category?.let { c -> catCounts[c] = (catCounts[c] ?: 0) + 1 }
            item.tile.programme?.let { p ->
                watchedKeys.add(NuvioShowIdentity.normalizeTitle(p.title))
                (p.directors + p.actors).forEach { person ->
                    val norm = person.trim().lowercase(plLocale)
                    if (norm.length >= 4) peopleTokens.add(norm)
                }
                extractTopicKeywords(p.title).forEach { topicTokens.add(it) }
                p.description?.let { extractTopicKeywords(it).forEach { kw -> topicTokens.add(kw) } }
            }
        }
        val followedKeys = followedShows.map { it.showKey }.toSet()
        val habitScores = NuvioHabitEngine.scoreForWindow(habitEvents, System.currentTimeMillis())
            .associate { it.showKey to it.score }

        filteredItems
            .asSequence()
            .filter { !it.isWatched }
            .mapNotNull { item ->
                val pr = item.tile.programme ?: return@mapNotNull null
                val showKey = NuvioShowIdentity.normalizeTitle(pr.title)
                var score = 0
                item.category?.let { cat -> score += (catCounts[cat] ?: 0) * 18 }
                val overlapPeople = (pr.directors + pr.actors).count {
                    it.trim().lowercase(plLocale) in peopleTokens
                }
                score += overlapPeople * 28
                val overlapTopics = (extractTopicKeywords(pr.title) + extractTopicKeywords(pr.description.orEmpty()))
                    .count { it in topicTokens }
                score += overlapTopics.coerceAtMost(3) * 14
                if (showKey in followedKeys) score += 22
                score += ((habitScores[showKey] ?: 0.0) * 18.0).toInt()
                if (showKey in watchedKeys && item.tile.mark == NuvioTileMark.LIVE) score += 16
                if ((item.rating10 ?: 0.0) >= 7.5) score += 12
                if (item.tile.mark == NuvioTileMark.LIVE) score += 8
                if (score <= 0) null else (item to score)
            }
            .sortedByDescending { it.second }
            .take(14)
            .map { it.first }
            .toList()
    }

    // Prefetch okładek dla widocznych kart Odkrywaj (półka + siatka).
    LaunchedEffect(forYouItems, filteredItems) {
        val visibleTiles = (forYouItems.map { it.tile } + filteredItems.take(30).map { it.tile })
            .distinctBy { it.key }
        if (visibleTiles.isNotEmpty()) {
            coverResolver.resolveAndPrefetchTiles(
                tiles = visibleTiles,
                widthPx = 220,
                heightPx = 310,
                viewportCount = 12,
            ) { updated ->
                updated.forEach { t ->
                    t.resolvedImageUrl?.takeIf { it.isNotBlank() }?.let { url ->
                        resolvedCovers[t.key] = url
                    }
                }
            }
        }
    }

    // Domyślny hero + 180ms debounce aktualizacji tła/opisu na podstawie fokusu (KE DiscoverScreen).
    val initialHeroCandidate = remember(forYouItems, filteredItems) {
        forYouItems.firstOrNull()?.tile ?: filteredItems.firstOrNull()?.tile
    }
    LaunchedEffect(focusedTile, initialHeroCandidate) {
        val target = focusedTile ?: initialHeroCandidate
        if (target == null) {
            heroTile = null
        } else if (heroTile == null) {
            heroTile = target
        } else {
            delay(180L)
            heroTile = target
        }
    }

    // Przywrócenie fokusu po powrocie ze szczegółów programu lub z odtwarzacza.
    LaunchedEffect(pendingReturnKey, loading, filteredItems) {
        if (pendingReturnKey != null && !loading && filteredItems.isNotEmpty()) {
            delay(50L)
            runCatching { returnFocus.requestFocus() }
        }
    }

    // Architektura D-pada KE: Back z siatki/półki wraca najpierw do paska filtrów, dopiero potem wychodzi.
    BackHandler {
        when {
            menuTile != null -> menuTile = null
            catPickerOpen -> catPickerOpen = false
            countryPickerOpen -> countryPickerOpen = false
            contentFocused -> {
                scope.launch { gridState.animateScrollToItem(0) }
                runCatching { filtersFocus.requestFocus() }
            }
            else -> onBack()
        }
    }

    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    fun activateTile(tile: NuvioTile) {
        val pr = tile.programme
        if (pr != null) {
            stateStore.saveReturnFocus("DISCOVER", tile.channel.id, pr.startMs)
            onOpenProgramme(tile.channel, pr)
        } else {
            onPlayLive(tile.channel)
        }
    }

    NuvioScreen {
        NuvioNavigation(
            activeTab = NuvioNavTab.DISCOVER,
            onSearch = onOpenSearch,
            onToday = onOpenGuide,
            onDiscover = {
                watchedOnly = false
                refreshTick++
            },
            onSettings = onOpenSettings,
        )

        // Hero layer (stała wysokość 148dp -> brak skakania layoutu).
        val activeHero = heroTile
        if (activeHero != null) {
            val hPr = activeHero.programme
            val hImg = resolvedCovers[activeHero.key] ?: activeHero.resolvedImageUrl ?: hPr?.imageUrl
            val hStatusTag = when (activeHero.mark) {
                NuvioTileMark.LIVE -> stringResource(R.string.nuvio_status_live)
                NuvioTileMark.ARCHIVE, NuvioTileMark.RESUME -> stringResource(R.string.nuvio_status_archive)
                NuvioTileMark.NEW -> stringResource(R.string.nuvio_status_new)
                NuvioTileMark.SOON -> stringResource(R.string.nuvio_status_soon)
                NuvioTileMark.NONE -> if (watchedOnly) stringResource(R.string.nuvio_discover_watched) else null
            }
            val hStatusKind = when (activeHero.mark) {
                NuvioTileMark.LIVE -> NuvioTagKind.Live
                NuvioTileMark.ARCHIVE, NuvioTileMark.RESUME, NuvioTileMark.NEW -> NuvioTagKind.Archive
                else -> NuvioTagKind.Chip
            }
            val hTime = hPr?.let { "${timeFmt.format(Date(it.startMs))}–${timeFmt.format(Date(it.stopMs))}" }
            val hExtras = buildList {
                hPr?.year?.let { add(it.toString()) }
                hPr?.category?.takeIf { it.isNotBlank() }?.let { add(it) }
                hPr?.episodeLabel?.takeIf {
                    it.isNotBlank() && !NuvioEpgCategories.isMovie(hPr.title, hPr.category, hPr.description)
                }?.let { add(it) }
            }
            NuvioDiscoverHero(
                title = hPr?.title ?: activeHero.channel.displayName,
                subtitle = activeHero.channel.displayName,
                statusTag = hStatusTag,
                statusKind = hStatusKind,
                metaTrailing = hTime,
                description = hPr?.description,
                backdropUrl = hImg,
                logoUrl = activeHero.channel.logoUrl,
                rating10 = parseRating10(hPr?.starRating),
                extraTags = hExtras,
            )
        } else {
            Spacer(Modifier.height(148.dp))
        }

        // Pasek filtrów KE na chipach Niuni (`NuvioChipRow`).
        val allLabel = stringResource(R.string.nuvio_filter_all)
        val typeValue = when (typeFilter) {
            DiscoverTypeFilter.ALL -> allLabel
            DiscoverTypeFilter.MOVIE -> stringResource(R.string.nuvio_detail_type_film)
            DiscoverTypeFilter.SERIES -> stringResource(R.string.nuvio_detail_type_series)
            DiscoverTypeFilter.SHOW -> stringResource(R.string.nuvio_detail_type_show)
        }
        val catValue = categoryFilter?.labelPl ?: allLabel
        val countryValue = if (countryFilter == null || countryFilter == "ALL") {
            allLabel
        } else {
            val canon = NuvioCountryDetector.canonicalCode(countryFilter!!)
            Locale("", canon).getDisplayCountry(plLocale).takeIf { it.isNotBlank() } ?: canon
        }
        val yearValue = when (yearFilter) {
            DiscoverYearFilter.ALL -> allLabel
            DiscoverYearFilter.Y2020_PLUS -> "2020+"
            DiscoverYearFilter.Y2010_2019 -> "2010–2019"
            DiscoverYearFilter.OLDER -> "<2010"
        }
        val ratingValue = when (ratingFilter) {
            DiscoverRatingFilter.ALL -> allLabel
            DiscoverRatingFilter.R7_PLUS -> "7.0+"
            DiscoverRatingFilter.R8_PLUS -> "8.0+"
        }
        val availValue = when (availFilter) {
            DiscoverAvailFilter.ALL -> allLabel
            DiscoverAvailFilter.LIVE -> stringResource(R.string.nuvio_status_live)
            DiscoverAvailFilter.ARCHIVE -> stringResource(R.string.nuvio_status_archive)
        }

        NuvioChipRow(
            modifier = Modifier.onFocusChanged { if (it.hasFocus) contentFocused = false },
        ) {
            item(key = "f_watched") {
                NuvioButton(
                    label = stringResource(R.string.nuvio_discover_watched),
                    icon = "history",
                    kind = NuvioButtonKind.Chip,
                    selected = watchedOnly,
                    focusRequester = filtersFocus,
                    onClick = { watchedOnly = !watchedOnly },
                )
            }
            item(key = "f_type") {
                NuvioButton(
                    label = "${stringResource(R.string.nuvio_discover_filter_type)}: $typeValue",
                    kind = NuvioButtonKind.Chip,
                    selected = typeFilter != DiscoverTypeFilter.ALL,
                    onClick = {
                        val vals = DiscoverTypeFilter.entries
                        typeFilter = vals[(vals.indexOf(typeFilter) + 1) % vals.size]
                    },
                )
            }
            item(key = "f_cat") {
                NuvioButton(
                    label = "${stringResource(R.string.nuvio_discover_filter_cat)}: $catValue",
                    kind = NuvioButtonKind.Chip,
                    selected = categoryFilter != null,
                    onClick = { catPickerOpen = true },
                )
            }
            item(key = "f_country") {
                NuvioButton(
                    label = "${stringResource(R.string.nuvio_discover_filter_country)}: $countryValue",
                    kind = NuvioButtonKind.Chip,
                    selected = countryFilter != null && countryFilter != "ALL",
                    onClick = { countryPickerOpen = true },
                )
            }
            item(key = "f_year") {
                NuvioButton(
                    label = "${stringResource(R.string.nuvio_discover_filter_year)}: $yearValue",
                    kind = NuvioButtonKind.Chip,
                    selected = yearFilter != DiscoverYearFilter.ALL,
                    onClick = {
                        val vals = DiscoverYearFilter.entries
                        yearFilter = vals[(vals.indexOf(yearFilter) + 1) % vals.size]
                    },
                )
            }
            item(key = "f_rating") {
                NuvioButton(
                    label = "${stringResource(R.string.nuvio_discover_filter_rating)}: $ratingValue",
                    kind = NuvioButtonKind.Chip,
                    selected = ratingFilter != DiscoverRatingFilter.ALL,
                    onClick = {
                        val vals = DiscoverRatingFilter.entries
                        ratingFilter = vals[(vals.indexOf(ratingFilter) + 1) % vals.size]
                    },
                )
            }
            item(key = "f_avail") {
                NuvioButton(
                    label = "${stringResource(R.string.nuvio_discover_filter_avail)}: $availValue",
                    kind = NuvioButtonKind.Chip,
                    selected = availFilter != DiscoverAvailFilter.ALL,
                    onClick = {
                        val vals = DiscoverAvailFilter.entries
                        availFilter = vals[(vals.indexOf(availFilter) + 1) % vals.size]
                    },
                )
            }
        }

        // Główna zawartość: skeleton -> półka „Wybrane dla Ciebie...” -> siatka 6-kolumnowa plakatów Niuni.
        if (loading && activeSource.isEmpty()) {
            NuvioDiscoverSkeleton(Modifier.weight(1f))
        } else {
            val gridRows = remember(filteredItems) { filteredItems.chunked(6) }
            LazyColumn(
                state = gridState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = NuvioSpacing.Space24),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space16),
            ) {
                if (!watchedOnly && forYouItems.isNotEmpty()) {
                    item(key = "for_you_shelf") {
                        NuvioCollection(title = stringResource(R.string.nuvio_discover_foryou_history)) {
                            items(forYouItems, key = { "fy_${it.tile.key}" }) { item ->
                                val tile = item.tile
                                val pr = tile.programme
                                val img = resolvedCovers[tile.key] ?: tile.resolvedImageUrl ?: pr?.imageUrl
                                val subtitle = buildTileSubtitle(tile, timeFmt)
                                NuvioPosterCard(
                                    image = img,
                                    title = pr?.title ?: tile.channel.displayName,
                                    subtitle = subtitle,
                                    status = tileStatusDot(tile.mark),
                                    badge = tileBadgeText(tile.mark),
                                    badgeStrong = tile.mark == NuvioTileMark.LIVE,
                                    rating10 = item.rating10,
                                    progress = tile.progress,
                                    series = item.isSeries,
                                    logoUrl = tile.channel.logoUrl,
                                    channelFallbackLabel = tile.channel.displayName,
                                    onFocus = { hasFocus ->
                                        if (hasFocus) {
                                            contentFocused = true
                                            focusedTile = tile
                                        }
                                    },
                                    onLongClick = { menuTile = tile },
                                    onClick = { activateTile(tile) },
                                )
                            }
                        }
                    }
                }

                if (gridRows.isEmpty()) {
                    item(key = "empty_grid") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            NuvioText(
                                text = stringResource(R.string.nuvio_rail_empty),
                                variant = NuvioTextVariant.BodySmall,
                                tone = NuvioTone.Secondary,
                            )
                        }
                    }
                } else {
                    itemsIndexed(gridRows, key = { idx, row -> "row_${idx}_${row.first().tile.key}" }) { _, rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
                        ) {
                            rowItems.forEach { item ->
                                val tile = item.tile
                                val pr = tile.programme
                                val img = resolvedCovers[tile.key] ?: tile.resolvedImageUrl ?: pr?.imageUrl
                                val wantsReturn = pendingReturnKey == tile.key
                                NuvioPosterCard(
                                    image = img,
                                    title = pr?.title ?: tile.channel.displayName,
                                    subtitle = buildTileSubtitle(tile, timeFmt),
                                    status = tileStatusDot(tile.mark),
                                    badge = tileBadgeText(tile.mark),
                                    badgeStrong = tile.mark == NuvioTileMark.LIVE,
                                    rating10 = item.rating10,
                                    progress = tile.progress,
                                    series = item.isSeries,
                                    logoUrl = tile.channel.logoUrl,
                                    channelFallbackLabel = tile.channel.displayName,
                                    focusRequester = if (wantsReturn) returnFocus else null,
                                    onFocus = { hasFocus ->
                                        if (hasFocus) {
                                            contentFocused = true
                                            focusedTile = tile
                                        }
                                    },
                                    onLongClick = { menuTile = tile },
                                    onClick = { activateTile(tile) },
                                )
                            }
                            repeat(6 - rowItems.size) {
                                Spacer(Modifier.size(NuvioSize.PosterW, NuvioSize.PosterH))
                            }
                        }
                    }
                }
            }
        }
    }

    // Nakładka wyboru kategorii EPG.
    if (catPickerOpen) {
        val firstCatFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            delay(40L)
            runCatching { firstCatFocus.requestFocus() }
        }
        NuvioOverlay(
            onDismiss = { catPickerOpen = false },
            title = stringResource(R.string.nuvio_discover_filter_cat),
        ) {
            NuvioListRow(
                label = stringResource(R.string.nuvio_filter_all),
                kind = NuvioRowKind.Track,
                selected = categoryFilter == null,
                trailing = if (categoryFilter == null) NuvioTrailing.Check else NuvioTrailing.None,
                focusRequester = firstCatFocus,
                onClick = {
                    categoryFilter = null
                    catPickerOpen = false
                },
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4),
            ) {
                items(NuvioEpgCategory.entries, key = { it.id }) { cat ->
                    NuvioListRow(
                        label = cat.labelPl,
                        kind = NuvioRowKind.Track,
                        selected = categoryFilter == cat,
                        trailing = if (categoryFilter == cat) NuvioTrailing.Check else NuvioTrailing.None,
                        onClick = {
                            categoryFilter = cat
                            catPickerOpen = false
                        },
                    )
                }
            }
        }
    }

    // Nakładka wyboru kraju ze świata (z liczbą kanałów i historią wyborów).
    if (countryPickerOpen) {
        NuvioCountryPanel(
            preferredCountry = countryFilter ?: "ALL",
            onlyPreferred = false,
            channelCounts = countryCounts,
            recentCountries = recentCountries,
            onSelectCountry = { code ->
                countryFilter = if (code.equals("ALL", true)) null else code
                if (!code.equals("ALL", true)) stateStore.recordCountryPick(code)
                countryPickerOpen = false
            },
            onToggleOnly = { countryPickerOpen = false },
            onDismiss = { countryPickerOpen = false },
        )
    }

    // Menu kontekstowe po długim przyciśnięciu OK.
    val activeMenu = menuTile
    if (activeMenu != null) {
        val mPr = activeMenu.programme
        val showKey = mPr?.title?.let { NuvioShowIdentity.normalizeTitle(it) }.orEmpty()
        val isFollowed = showKey.isNotEmpty() && followedShows.any { it.showKey == showKey }
        NuvioTileActionPanel(
            tile = activeMenu,
            isFollowed = isFollowed,
            onPlay = {
                if (mPr != null && activeMenu.mark == NuvioTileMark.ARCHIVE) {
                    onPlayArchive(activeMenu.channel, mPr, 0L)
                } else {
                    onPlayLive(activeMenu.channel)
                }
            },
            onOpenDetail = if (mPr != null) {
                {
                    stateStore.saveReturnFocus("DISCOVER", activeMenu.channel.id, mPr.startMs)
                    onOpenProgramme(activeMenu.channel, mPr)
                }
            } else null,
            onToggleFollow = if (mPr != null) {
                { stateStore.toggleFollowShow(mPr.title) }
            } else null,
            onDismiss = { menuTile = null },
        )
    }
}

private fun itemPriority(item: DiscoverItem): Int {
    val pr = item.tile.programme
    var score = when (item.tile.mark) {
        NuvioTileMark.LIVE -> 300
        NuvioTileMark.ARCHIVE, NuvioTileMark.RESUME -> 200
        else -> 100
    }
    if (!item.tile.resolvedImageUrl.isNullOrBlank()) score += 40
    if (item.rating10 != null) score += 20
    if (!pr?.description.isNullOrBlank()) score += 10
    if (pr?.year != null) score += 5
    return score
}

private fun parseRating10(raw: String?): Double? {
    val clean = raw?.trim()?.replace(',', '.') ?: return null
    val numPart = clean.substringBefore('/').trim().toDoubleOrNull() ?: return null
    val denomPart = clean.substringAfter('/', "").trim().toDoubleOrNull()
    val v10 = when {
        denomPart != null && denomPart > 0.0 -> (numPart / denomPart) * 10.0
        numPart <= 5.0 -> numPart * 2.0
        else -> numPart
    }
    return v10.takeIf { it > 0.0 && it <= 10.0 }
}

private fun extractTopicKeywords(text: String): Set<String> {
    if (text.isBlank()) return emptySet()
    return text.lowercase(Locale("pl"))
        .split(Regex("[^\\p{L}0-9]+"))
        .asSequence()
        .filter { it.length >= 5 }
        .toSet()
}

private fun tileStatusDot(mark: NuvioTileMark): NuvioCardStatus? = when (mark) {
    NuvioTileMark.LIVE -> NuvioCardStatus.Live
    NuvioTileMark.ARCHIVE, NuvioTileMark.RESUME -> NuvioCardStatus.Archive
    else -> null
}

@Composable
private fun tileBadgeText(mark: NuvioTileMark): String? = when (mark) {
    NuvioTileMark.LIVE -> stringResource(R.string.nuvio_status_live)
    NuvioTileMark.ARCHIVE -> stringResource(R.string.nuvio_status_archive)
    NuvioTileMark.RESUME -> stringResource(R.string.nuvio_status_resume)
    NuvioTileMark.NEW -> stringResource(R.string.nuvio_status_new)
    NuvioTileMark.SOON -> stringResource(R.string.nuvio_status_soon)
    NuvioTileMark.NONE -> null
}

private fun buildTileSubtitle(tile: NuvioTile, timeFmt: SimpleDateFormat): String {
    val pr = tile.programme ?: return tile.channel.displayName
    return "${tile.channel.displayName} · ${timeFmt.format(Date(pr.startMs))}"
}
