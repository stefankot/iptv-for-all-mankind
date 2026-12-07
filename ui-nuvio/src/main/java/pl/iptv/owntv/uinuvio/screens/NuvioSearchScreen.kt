package pl.iptv.owntv.uinuvio.screens

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pl.iptv.owntv.ext.automation.ExtUiBenchBus
import pl.iptv.owntv.uinuvio.R
import pl.iptv.owntv.uinuvio.catchup.NuvioCatchupDepth
import pl.iptv.owntv.uinuvio.catchup.NuvioCoverResolver
import pl.iptv.owntv.uinuvio.ds.NuvioButton
import pl.iptv.owntv.uinuvio.ds.NuvioButtonKind
import pl.iptv.owntv.uinuvio.ds.NuvioCardStatus
import pl.iptv.owntv.uinuvio.ds.NuvioClock
import pl.iptv.owntv.uinuvio.ds.NuvioColor
import pl.iptv.owntv.uinuvio.ds.NuvioListRow
import pl.iptv.owntv.uinuvio.ds.NuvioResultCard
import pl.iptv.owntv.uinuvio.ds.NuvioRowKind
import pl.iptv.owntv.uinuvio.ds.NuvioRowStatus
import pl.iptv.owntv.uinuvio.ds.NuvioScreen
import pl.iptv.owntv.uinuvio.ds.NuvioSearchSkeleton
import pl.iptv.owntv.uinuvio.ds.NuvioSize
import pl.iptv.owntv.uinuvio.ds.NuvioSpacing
import pl.iptv.owntv.uinuvio.ds.NuvioSurface
import pl.iptv.owntv.uinuvio.ds.NuvioSurfaceKind
import pl.iptv.owntv.uinuvio.ds.NuvioText
import pl.iptv.owntv.uinuvio.ds.NuvioTextVariant
import pl.iptv.owntv.uinuvio.ds.NuvioTone
import pl.iptv.owntv.uinuvio.engine.NuvioAiringKind
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioDetailedAiring
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioEpgCategories
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioShowIdentity
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import pl.iptv.owntv.uinuvio.engine.NuvioTile
import pl.iptv.owntv.uinuvio.engine.NuvioTileMark
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val LETTERS_ROWS = listOf(
    listOf("A", "B", "C", "D", "E", "F"),
    listOf("G", "H", "I", "J", "K", "L"),
    listOf("M", "N", "O", "P", "Q", "R"),
    listOf("S", "T", "U", "V", "W", "X"),
    listOf("Y", "Z", "Ą", "Ć", "Ę", "Ł"),
)
private val DIGITS_ROWS = listOf(
    listOf("1", "2", "3", "4", "5", "6"),
    listOf("7", "8", "9", "0", "Ń", "Ó"),
    listOf("Ś", "Ź", "Ż", "-", ":", "."),
)

@Composable
fun NuvioSearchScreen(
    repo: NuvioEngineRepository,
    stateStore: NuvioStateStore,
    coverResolver: NuvioCoverResolver,
    catchupDepth: NuvioCatchupDepth,
    initialQuery: String = "",
    onBack: () -> Unit,
    onPlayLive: (NuvioChannel) -> Unit,
    onPlayArchive: (NuvioChannel, NuvioProgramme) -> Unit,
    onOpenProgramme: (NuvioChannel, NuvioProgramme) -> Unit,
) {
    val p = NuvioColor
    BackHandler(onBack = onBack)

    var query by remember(initialQuery) {
        mutableStateOf(initialQuery.ifBlank { stateStore.lastSearchQuery.value })
    }
    var selectedCatIdx by remember { mutableStateOf<Int?>(null) }
    var categoryHits by remember { mutableStateOf<List<NuvioDetailedAiring>>(emptyList()) }
    var digitsMode by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var channelHits by remember { mutableStateOf<List<NuvioChannel>>(emptyList()) }
    var progHits by remember { mutableStateOf<List<NuvioDetailedAiring>>(emptyList()) }
    val resolvedCovers = remember { mutableStateMapOf<String, String>() }
    val history by stateStore.searchHistory.collectAsStateWithLifecycle()
    val followedShows by stateStore.followedShows.collectAsStateWithLifecycle()
    val firstKeyFocus = remember { FocusRequester() }
    val timeFmt = remember { SimpleDateFormat("EEE HH:mm", Locale("pl")) }

    fun isPlayableArchive(ch: NuvioChannel, pr: NuvioProgramme, nowMs: Long): Boolean {
        val days = catchupDepth.realDaysFor(ch).coerceAtLeast(1)
        return ch.catchup && pr.startMs < nowMs && pr.startMs >= nowMs - days * 86_400_000L
    }

    suspend fun prefetchCoversFor(airings: List<NuvioDetailedAiring>) {
        if (airings.isEmpty()) return
        val tiles = airings.take(18).map { a ->
            NuvioTile(
                channel = a.channel,
                programme = a.programme,
                mark = when (a.kind) {
                    NuvioAiringKind.LIVE -> NuvioTileMark.LIVE
                    NuvioAiringKind.ARCHIVE -> NuvioTileMark.ARCHIVE
                    NuvioAiringKind.SOON -> NuvioTileMark.SOON
                },
                resolvedImageUrl = coverResolver.cachedCoverOrNull(a.programme) ?: a.programme.imageUrl,
            )
        }
        coverResolver.resolveAndPrefetchTiles(tiles) { updated ->
            updated.forEach { t ->
                val url = t.resolvedImageUrl ?: return@forEach
                resolvedCovers[t.key] = url
            }
        }
    }

    LaunchedEffect(Unit) {
        stateStore.ensureLoaded()
        if (query.isBlank() && stateStore.lastSearchQuery.value.isNotBlank()) {
            query = stateStore.lastSearchQuery.value
        }
        delay(60L)
        runCatching { firstKeyFocus.requestFocus() }
    }

    LaunchedEffect(selectedCatIdx, followedShows) {
        val idx = selectedCatIdx ?: return@LaunchedEffect
        val sources = repo.activeSources().map { it.id }
        val nowMs = System.currentTimeMillis()
        val raw = if (idx == 6) {
            followedShows.take(12).flatMap { show ->
                repo.searchProgrammesFts(show.title, nowMs - 7L * 86_400_000L, nowMs + 2L * 86_400_000L, 6)
            }
        } else {
            val kw = when (idx) {
                0 -> "film"
                1 -> "serial"
                2 -> "sport"
                3 -> "dokument"
                4 -> "wiadomosci"
                else -> "dzieci"
            }
            repo.loadEpgGenreSample(sources, kw, nowMs, limit = 36)
        }
        val merged = NuvioShowIdentity.mergeSearchResults(raw, nowMs) { ch, pr -> isPlayableArchive(ch, pr, nowMs) }
            .take(24)
        categoryHits = merged
        prefetchCoversFor(merged)
    }

    LaunchedEffect(query) {
        val q = query.trim()
        stateStore.setLastSearchQuery(q)
        if (q.length < 2) {
            channelHits = emptyList()
            progHits = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(220L)
        val t0 = SystemClock.elapsedRealtime()
        val nowMs = System.currentTimeMillis()
        val sources = repo.activeSources().map { it.id }
        var chs: List<NuvioChannel> = emptyList()
        var mergedProgs: List<NuvioDetailedAiring> = emptyList()
        coroutineScope {
            launch {
                val rawPrs = repo.searchProgrammesFts(
                    query = q,
                    fromMs = nowMs - 14L * 86_400_000L,
                    toMs = nowMs + 3L * 86_400_000L,
                    limit = 64,
                )
                mergedProgs = NuvioShowIdentity.mergeSearchResults(rawPrs, nowMs) { ch, pr ->
                    isPlayableArchive(ch, pr, nowMs)
                }
                progHits = mergedProgs
                searching = false
            }
            launch {
                chs = repo.loadChannelsWindow(sources, query = q, limit = 24)
                channelHits = chs
            }
        }
        searching = false
        stateStore.addSearchQuery(q)
        ExtUiBenchBus.recordMetric(
            "search_fts_ms",
            SystemClock.elapsedRealtime() - t0,
            "ch=${chs.size} prog=${mergedProgs.size}",
        )
        prefetchCoversFor(mergedProgs)
    }

    NuvioScreen {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NuvioButton(icon = "chevron-left", kind = NuvioButtonKind.Icon, onClick = onBack)
            NuvioText(stringResource(R.string.nuvio_nav_search), variant = NuvioTextVariant.TitleScreen, lines = 1)
            Spacer(Modifier.weight(1f))
            NuvioClock()
        }

        Row(
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space24),
        ) {
            Column(
                Modifier.width(NuvioSize.SplitRight),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
            ) {
                NuvioSurface(kind = NuvioSurfaceKind.Tray, modifier = Modifier.fillMaxWidth()) {
                    NuvioText(
                        text = query.ifBlank { stringResource(R.string.nuvio_search_hint) },
                        variant = NuvioTextVariant.TitleSection,
                        tone = if (query.isBlank()) NuvioTone.Secondary else NuvioTone.Primary,
                        lines = 1,
                        modifier = Modifier.padding(horizontal = NuvioSpacing.Space16, vertical = NuvioSpacing.Space12),
                    )
                }

                val rows = if (digitsMode) DIGITS_ROWS else LETTERS_ROWS
                Column(verticalArrangement = Arrangement.spacedBy(NuvioSize.KeyboardGap)) {
                    rows.forEachIndexed { rIdx, keys ->
                        Row(horizontalArrangement = Arrangement.spacedBy(NuvioSize.KeyboardGap)) {
                            keys.forEachIndexed { cIdx, ch ->
                                NuvioButton(
                                    label = ch,
                                    kind = NuvioButtonKind.Key,
                                    focusRequester = if (rIdx == 0 && cIdx == 0) firstKeyFocus else null,
                                    onClick = { query += ch },
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(NuvioSize.KeyboardGap)) {
                        NuvioButton(
                            label = stringResource(R.string.nuvio_search_space),
                            kind = NuvioButtonKind.KeyWide,
                            onClick = { if (query.isNotEmpty()) query += " " },
                        )
                        NuvioButton(
                            icon = "backspace",
                            kind = NuvioButtonKind.Key,
                            onClick = { if (query.isNotEmpty()) query = query.dropLast(1) },
                        )
                        NuvioButton(
                            label = stringResource(if (digitsMode) R.string.nuvio_search_letters else R.string.nuvio_search_digits),
                            kind = NuvioButtonKind.KeyWide,
                            onClick = { digitsMode = !digitsMode },
                        )
                        NuvioButton(
                            label = stringResource(R.string.nuvio_search_clear),
                            kind = NuvioButtonKind.KeyWide,
                            onClick = { query = "" },
                        )
                    }
                }

                if (history.isNotEmpty()) {
                    NuvioText(stringResource(R.string.nuvio_search_recent), variant = NuvioTextVariant.Caption, tone = NuvioTone.Tertiary, upper = true)
                    LazyColumn(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4),
                    ) {
                        items(history, key = { it }) { old ->
                            NuvioListRow(
                                label = old,
                                kind = NuvioRowKind.Suggestion,
                                icon = "history",
                                onClick = { query = old },
                                onLongClick = { stateStore.removeSearchQuery(old) },
                            )
                        }
                    }
                }
            }

            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
            ) {
                if (searching) {
                    NuvioSearchSkeleton()
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
                        contentPadding = PaddingValues(bottom = NuvioSpacing.Space24),
                    ) {
                        // Kanały: zachowany dotychczasowy wygląd chipów
                        if (channelHits.isNotEmpty()) {
                            item {
                                NuvioText(
                                    stringResource(R.string.nuvio_search_channels, channelHits.size),
                                    variant = NuvioTextVariant.TitleShelf,
                                )
                            }
                            item {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8)) {
                                    items(channelHits, key = { it.id }) { ch ->
                                        NuvioButton(
                                            label = ch.displayName,
                                            kind = NuvioButtonKind.Chip,
                                            dotColor = if (ch.catchup) p.archive else p.live,
                                            onClick = { onPlayLive(ch) },
                                        )
                                    }
                                }
                            }
                        }

                        // Wyniki programów 1:1 ze skórką Niunia (`SearchResults.dc.html`): 2-kolumnowa siatka ResultCard
                        if (progHits.isNotEmpty()) {
                            item {
                                NuvioText(
                                    stringResource(R.string.nuvio_search_programmes, progHits.size),
                                    variant = NuvioTextVariant.TitleShelf,
                                    modifier = Modifier.padding(top = NuvioSpacing.Space8),
                                )
                            }
                            val rows = progHits.chunked(2)
                            itemsIndexed(rows, key = { rIdx, pair ->
                                val f = pair.first()
                                "row_${rIdx}_${f.channel.id}_${f.programme.startMs}"
                            }) { _, pair ->
                                SearchResultGridRow(
                                    pair = pair,
                                    resolvedCovers = resolvedCovers,
                                    coverResolver = coverResolver,
                                    timeFmt = timeFmt,
                                    onPlayLive = onPlayLive,
                                    onPlayArchive = onPlayArchive,
                                    onOpenProgramme = onOpenProgramme,
                                )
                            }
                        } else if (query.trim().length >= 2 && channelHits.isEmpty()) {
                            item {
                                NuvioRowStatus(message = stringResource(R.string.nuvio_rail_empty))
                            }
                        } else if (query.trim().length < 2) {
                            item {
                                NuvioText(
                                    text = stringResource(R.string.nuvio_search_cat_title),
                                    variant = NuvioTextVariant.TitleShelf,
                                )
                            }
                            item {
                                val catLabels = listOf(
                                    R.string.nuvio_search_cat_film,
                                    R.string.nuvio_search_cat_series,
                                    R.string.nuvio_search_cat_sport,
                                    R.string.nuvio_search_cat_doc,
                                    R.string.nuvio_search_cat_news,
                                    R.string.nuvio_search_cat_kids,
                                    R.string.nuvio_search_cat_followed,
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8)) {
                                    itemsIndexed(catLabels) { idx, resId ->
                                        NuvioButton(
                                            label = stringResource(resId),
                                            kind = NuvioButtonKind.Chip,
                                            selected = selectedCatIdx == idx,
                                            onClick = {
                                                selectedCatIdx = if (selectedCatIdx == idx) null else idx
                                            },
                                        )
                                    }
                                }
                            }
                            if (selectedCatIdx != null && categoryHits.isNotEmpty()) {
                                val rows = categoryHits.chunked(2)
                                itemsIndexed(rows, key = { rIdx, pair ->
                                    val f = pair.first()
                                    "cat_${rIdx}_${f.channel.id}_${f.programme.startMs}"
                                }) { _, pair ->
                                    SearchResultGridRow(
                                        pair = pair,
                                        resolvedCovers = resolvedCovers,
                                        coverResolver = coverResolver,
                                        timeFmt = timeFmt,
                                        onPlayLive = onPlayLive,
                                        onPlayArchive = onPlayArchive,
                                        onOpenProgramme = onOpenProgramme,
                                    )
                                }
                            } else if (selectedCatIdx != null) {
                                item {
                                    NuvioRowStatus(message = stringResource(R.string.nuvio_rail_empty))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultGridRow(
    pair: List<NuvioDetailedAiring>,
    resolvedCovers: Map<String, String>,
    coverResolver: NuvioCoverResolver,
    timeFmt: SimpleDateFormat,
    onPlayLive: (NuvioChannel) -> Unit,
    onPlayArchive: (NuvioChannel, NuvioProgramme) -> Unit,
    onOpenProgramme: (NuvioChannel, NuvioProgramme) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
    ) {
        for (airing in pair) {
            val ch = airing.channel
            val pr = airing.programme
            val tileKey = "${ch.id}|${pr.startMs}"
            val img = resolvedCovers[tileKey] ?: coverResolver.cachedCoverOrNull(pr) ?: pr.imageUrl
            val status = when (airing.kind) {
                NuvioAiringKind.LIVE -> NuvioCardStatus.Live
                NuvioAiringKind.ARCHIVE -> NuvioCardStatus.Archive
                NuvioAiringKind.SOON -> null
            }
            val badge = when (airing.kind) {
                NuvioAiringKind.LIVE -> stringResource(R.string.nuvio_status_live)
                NuvioAiringKind.ARCHIVE -> stringResource(R.string.nuvio_status_archive)
                NuvioAiringKind.SOON -> stringResource(R.string.nuvio_status_soon)
            }
            val rating = pr.starRating
                ?.replace(',', '.')
                ?.substringBefore('/')
                ?.trim()
                ?.toDoubleOrNull()
                ?.let { raw -> if (raw > 10.0) raw / 10.0 else raw }
                ?.takeIf { it > 0.0 }
            val isMovie = NuvioEpgCategories.isMovie(pr.title, pr.category, pr.description)
            val meta = listOfNotNull(
                ch.displayName,
                timeFmt.format(Date(pr.startMs)),
                if (!isMovie) pr.episodeLabel else null,
            ).joinToString(" · ")
            NuvioResultCard(
                image = img,
                title = NuvioShowIdentity.showDisplayTitle(pr.title),
                meta = meta,
                width = null,
                modifier = Modifier.weight(1f),
                status = status,
                badge = badge,
                badgeStrong = airing.kind == NuvioAiringKind.ARCHIVE,
                rating10 = rating,
                logoUrl = ch.logoUrl,
                channelFallbackLabel = ch.displayName,
                onClick = {
                    when (airing.kind) {
                        NuvioAiringKind.LIVE -> onPlayLive(ch)
                        NuvioAiringKind.ARCHIVE -> onPlayArchive(ch, pr)
                        NuvioAiringKind.SOON -> onOpenProgramme(ch, pr)
                    }
                },
                onLongClick = { onOpenProgramme(ch, pr) },
            )
        }
        if (pair.size == 1) {
            Spacer(Modifier.weight(1f))
        }
    }
}
