package pl.iptv.owntv.uinuvio.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import pl.iptv.owntv.uinuvio.R
import pl.iptv.owntv.uinuvio.catchup.NuvioCatchupDepth
import pl.iptv.owntv.uinuvio.catchup.NuvioCoverResolver
import pl.iptv.owntv.uinuvio.catchup.NuvioEpisodeMeta
import pl.iptv.owntv.uinuvio.catchup.NuvioPerson
import pl.iptv.owntv.uinuvio.catchup.NuvioProgrammeMeta
import pl.iptv.owntv.uinuvio.catchup.NuvioProgrammeMetaResolver
import pl.iptv.owntv.uinuvio.ds.NuvioButton
import pl.iptv.owntv.uinuvio.ds.NuvioButtonKind
import pl.iptv.owntv.uinuvio.ds.NuvioCardStatus
import pl.iptv.owntv.uinuvio.ds.NuvioClock
import pl.iptv.owntv.uinuvio.ds.NuvioColor
import pl.iptv.owntv.uinuvio.ds.NuvioMedia
import pl.iptv.owntv.uinuvio.ds.NuvioMediaCard
import pl.iptv.owntv.uinuvio.ds.NuvioRadius
import pl.iptv.owntv.uinuvio.ds.NuvioRatingAverage
import pl.iptv.owntv.uinuvio.ds.NuvioRatingsRow
import pl.iptv.owntv.uinuvio.ds.NuvioRowStatus
import pl.iptv.owntv.uinuvio.ds.NuvioScore
import pl.iptv.owntv.uinuvio.ds.NuvioSkeletonBox
import pl.iptv.owntv.uinuvio.ds.NuvioSize
import pl.iptv.owntv.uinuvio.ds.NuvioSpacing
import pl.iptv.owntv.uinuvio.ds.NuvioSurface
import pl.iptv.owntv.uinuvio.ds.NuvioSurfaceKind
import pl.iptv.owntv.uinuvio.ds.NuvioTag
import pl.iptv.owntv.uinuvio.ds.NuvioTagKind
import pl.iptv.owntv.uinuvio.ds.NuvioText
import pl.iptv.owntv.uinuvio.ds.NuvioTextVariant
import pl.iptv.owntv.uinuvio.ds.NuvioTone
import pl.iptv.owntv.uinuvio.engine.NuvioAiringKind
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioDetailedAiring
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioEpgCategories
import pl.iptv.owntv.uinuvio.engine.NuvioMyListEntry
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioShowIdentity
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import pl.iptv.owntv.uinuvio.engine.NuvioWatchStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NuvioProgrammeDetailScreen(
    channel: NuvioChannel,
    programme: NuvioProgramme,
    repo: NuvioEngineRepository,
    stateStore: NuvioStateStore,
    catchupDepth: NuvioCatchupDepth,
    coverResolver: NuvioCoverResolver,
    metaResolver: NuvioProgrammeMetaResolver,
    fallbackBackdropBitmap: Bitmap? = null,
    onPlayLive: (NuvioChannel) -> Unit,
    onPlayArchive: (NuvioChannel, NuvioProgramme, Long) -> Unit,
    onBack: () -> Unit,
) {
    val p = NuvioColor
    BackHandler(onBack = onBack)

    val nowMs = remember(channel.id, programme.startMs) { System.currentTimeMillis() }
    val showTitle = remember(programme.title) { NuvioShowIdentity.showDisplayTitle(programme.title) }
    val showKey = remember(programme.title) { NuvioShowIdentity.normalizeTitle(programme.title) }
    val epKey = remember(programme.title, programme.description, programme.episodeLabel) {
        NuvioShowIdentity.episodeKey(programme.title, programme.description, programme.episodeLabel).ifEmpty { showKey }
    }

    val followedShows by stateStore.followedShows.collectAsStateWithLifecycle()
    val reminders by stateStore.reminders.collectAsStateWithLifecycle()
    val watchRecords by stateStore.watchRecords.collectAsStateWithLifecycle()

    var airings by remember(channel.id, programme.startMs) { mutableStateOf<List<NuvioDetailedAiring>>(emptyList()) }
    var loadingAirings by remember(channel.id, programme.startMs) { mutableStateOf(true) }
    var meta by remember(channel.id, programme.startMs) { mutableStateOf<NuvioProgrammeMeta?>(null) }
    var coverUrl by remember(channel.id, programme.startMs) { mutableStateOf(coverResolver.cachedCoverOrNull(programme) ?: programme.imageUrl) }
    val epMetas = remember(channel.id, programme.startMs) { mutableStateMapOf<String, NuvioEpisodeMeta>() }
    var selectedSeason by remember(channel.id, programme.startMs) { mutableStateOf<Int?>(null) }

    val primaryFocus = remember { FocusRequester() }
    val detailListState = rememberLazyListState()
    LaunchedEffect(channel.id, programme.startMs) {
        detailListState.scrollToItem(0)
        delay(60L)
        runCatching { primaryFocus.requestFocus() }
        delay(40L)
        detailListState.scrollToItem(0)
    }

    LaunchedEffect(channel.id, programme.startMs) {
        loadingAirings = true
        val loadedAirings = repo.loadShowAirings(programme, channel, nowMs)
        airings = loadedAirings
        loadingAirings = false

        val isSeriesHint = loadedAirings.size > 1 || programme.episodeLabel != null
        val resolvedMeta = metaResolver.resolveProgramme(showTitle, isSeriesHint = isSeriesHint)
        meta = resolvedMeta
        val hqCandidate = resolvedMeta?.backdropUrl
            ?: resolvedMeta?.posterUrl
            ?: coverResolver.resolveCover(channel, programme)
        if (!hqCandidate.isNullOrBlank()) {
            coverUrl = hqCandidate
        }
    }

    val episodes = remember(airings) { airings.filter { it.kind != NuvioAiringKind.SOON } }
    val upcoming = remember(airings) { airings.filter { it.kind == NuvioAiringKind.SOON } }

    LaunchedEffect(episodes, showTitle) {
        var resolvedCount = 0
        for (ep in episodes) {
            if (resolvedCount >= 16) break
            val s = ep.season
            val e = ep.episode ?: continue
            val mapKey = "${s ?: 0}x$e"
            if (mapKey in epMetas) continue
            val epMeta = metaResolver.resolveEpisode(showTitle, s, e)
            if (epMeta != null) {
                epMetas[mapKey] = epMeta
                resolvedCount++
            }
        }
    }

    val watchByKey = remember(watchRecords) { watchRecords.associateBy { it.key } }
    val currentWatchStatus = remember(watchByKey, showKey, epKey) {
        if (showKey.isEmpty()) NuvioWatchStatus.UNWATCHED
        else watchByKey["$showKey|$epKey"]?.status ?: NuvioWatchStatus.UNWATCHED
    }
    val isFollowing = remember(followedShows, showKey) {
        showKey.isNotEmpty() && followedShows.any { it.showKey == showKey }
    }

    val remindTarget = remember(programme, upcoming, nowMs, channel) {
        if (programme.isFutureAt(nowMs)) channel to programme
        else upcoming.firstOrNull()?.let { it.channel to it.programme }
    }
    val isReminded = remindTarget != null && reminders.any {
        it.channelId == remindTarget.first.id && it.startMs == remindTarget.second.startMs
    }

    val seasons = remember(episodes) { episodes.mapNotNull { it.season }.distinct().sorted() }
    val filteredEpisodes = remember(episodes, selectedSeason) {
        if (selectedSeason == null) episodes
        else episodes.filter { it.season == selectedSeason }
    }

    val dateTimeFmt = remember { SimpleDateFormat("EEE dd.MM · HH:mm", Locale("pl")) }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    val backdropSrc = meta?.backdropUrl ?: coverUrl
    val isLiveNow = programme.isLiveAt(nowMs)
    val isPastCatchup = programme.isPastAt(nowMs) && channel.catchup
    val playableEpisode = remember(isLiveNow, isPastCatchup, episodes) {
        when {
            isLiveNow || isPastCatchup -> null
            else -> episodes.firstOrNull()
        }
    }
    val archiveDays = remember(channel.id) {
        if (channel.catchup) catchupDepth.realDaysFor(channel).coerceAtLeast(1) else 0
    }

    Box(Modifier.fillMaxSize().background(p.bg)) {
        if (!backdropSrc.isNullOrBlank()) {
            NuvioMedia(
                src = backdropSrc,
                alt = showTitle,
                modifier = Modifier.fillMaxSize().alpha(0.32f),
                contentScale = ContentScale.Crop,
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to p.bg.copy(alpha = 0.55f),
                            0.45f to p.bg.copy(alpha = 0.85f),
                            1f to p.bg,
                        ),
                    ),
            )
        } else if (fallbackBackdropBitmap != null && !fallbackBackdropBitmap.isRecycled) {
            Image(
                bitmap = fallbackBackdropBitmap.asImageBitmap(),
                contentDescription = showTitle,
                modifier = Modifier.fillMaxSize().alpha(0.50f),
                contentScale = ContentScale.Crop,
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to p.bg.copy(alpha = 0.45f),
                            0.5f to p.bg.copy(alpha = 0.85f),
                            1f to p.bg,
                        ),
                    ),
            )
        }

        LazyColumn(
            state = detailListState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space20),
            contentPadding = PaddingValues(
                start = NuvioSpacing.Space40,
                end = NuvioSpacing.Space40,
                top = NuvioSpacing.Space24,
                bottom = NuvioSpacing.Space40,
            ),
        ) {
            // 1-3. Gorny pasek + Naglowek + Pasek akcji w jednym bloku (brak ucinania przy fokusie)
            item(key = "hero_block") {
                Column(verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space16)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                    NuvioButton(
                        label = stringResource(R.string.nuvio_nav_guide),
                        icon = "chevron-left",
                        kind = NuvioButtonKind.Chip,
                        onClick = onBack,
                    )
                    channel.logoUrl?.takeIf { it.isNotBlank() }?.let { logo ->
                        NuvioMedia(
                            src = logo,
                            alt = channel.displayName,
                            modifier = Modifier.height(24.dp).width(48.dp),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    NuvioText(channel.displayName, variant = NuvioTextVariant.LabelSmall, tone = NuvioTone.Secondary, lines = 1)
                    Spacer(Modifier.weight(1f))
                        NuvioClock()
                    }

                    // 2. Naglowek: Plakat + Tytul + Tagi + Opis
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space24),
                        verticalAlignment = Alignment.Top,
                    ) {
                    val posterSrc = meta?.posterUrl ?: coverUrl
                    if (!posterSrc.isNullOrBlank()) {
                        NuvioMedia(
                            src = posterSrc,
                            alt = showTitle,
                            modifier = Modifier
                                .width(172.dp)
                                .height(254.dp)
                                .clip(RoundedCornerShape(NuvioRadius.Radius16)),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    Column(
                        Modifier.weight(1f).padding(top = NuvioSpacing.Space4),
                        verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
                    ) {
                        val isMovieFlag = NuvioEpgCategories.isMovie(programme.title, programme.category, programme.description) ||
                            meta?.isSeries == false
                        val isSeries = !isMovieFlag && (meta?.isSeries == true || episodes.size > 1 || programme.episodeLabel != null)
                        val typeLabel = when {
                            isSeries -> stringResource(R.string.nuvio_detail_type_series)
                            isMovieFlag -> stringResource(R.string.nuvio_detail_type_film)
                            else -> stringResource(R.string.nuvio_detail_type_show)
                        }
                        val scores = remember(meta?.rating, programme.starRating) {
                            buildList {
                                val epgStar = programme.starRating
                                    ?.replace(',', '.')
                                    ?.substringBefore('/')
                                    ?.trim()
                                    ?.toDoubleOrNull()
                                    ?.let { raw -> if (raw > 10.0) raw / 10.0 else raw }
                                val metaRate = meta?.rating?.takeIf { it > 0.0 }
                                if (metaRate != null) {
                                    val lbl = meta?.sourceLabel?.takeIf { it.isNotBlank() && it != "EPG" } ?: "TMDB"
                                    add(NuvioScore(lbl, metaRate, "%.1f".format(Locale.US, metaRate)))
                                }
                                if (epgStar != null && epgStar > 0.0) {
                                    add(NuvioScore("EPG", epgStar, "%.1f".format(Locale.US, epgStar)))
                                }
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            when {
                                isLiveNow -> NuvioTag(stringResource(R.string.nuvio_status_live), NuvioTagKind.Live)
                                isPastCatchup -> NuvioTag(stringResource(R.string.nuvio_status_archive), NuvioTagKind.Archive)
                            }
                            NuvioTag(typeLabel, NuvioTagKind.Chip)
                            if (!isMovieFlag) {
                                programme.episodeLabel?.let { NuvioTag(it, NuvioTagKind.Badge) }
                            }
                            (meta?.year ?: programme.year)?.let { NuvioTag(it.toString(), NuvioTagKind.Chip) }
                            programme.ageRating?.takeIf { it.isNotBlank() }?.let { NuvioTag(it, NuvioTagKind.Chip) }
                            if (scores.isNotEmpty()) {
                                NuvioRatingAverage(scores = scores)
                            }
                        }

                        NuvioText(
                            text = showTitle,
                            variant = NuvioTextVariant.Display,
                            lines = 2,
                        )
                        if (!programme.subTitle.isNullOrBlank()) {
                            NuvioText(
                                text = programme.subTitle,
                                variant = NuvioTextVariant.TitleShelf,
                                tone = NuvioTone.Secondary,
                                lines = 1,
                            )
                        }

                        val airLine = "${dateTimeFmt.format(Date(programme.startMs))} – ${timeFmt.format(Date(programme.stopMs))}"
                        val genresLine = meta?.genres?.takeIf { it.isNotEmpty() }?.take(4)?.joinToString(" · ")
                        val metaSub = listOfNotNull(
                            airLine,
                            genresLine,
                            programme.category ?: channel.categoryName,
                            programme.country?.takeIf { it.isNotBlank() },
                            programme.lengthMin?.let { stringResource(R.string.nuvio_detail_runtime_min, it) },
                        ).joinToString(" · ")
                        NuvioText(
                            text = metaSub,
                            variant = NuvioTextVariant.Label,
                            tone = NuvioTone.Secondary,
                            lines = 2,
                        )
                        if (scores.size > 1) {
                            NuvioRatingsRow(scores = scores)
                        }

                        val overviewText = meta?.overview?.takeIf { it.isNotBlank() } ?: programme.description
                        if (!overviewText.isNullOrBlank()) {
                            NuvioText(
                                text = overviewText,
                                variant = NuvioTextVariant.Body,
                                tone = NuvioTone.Primary,
                                lines = 5,
                            )
                        }
                    }
                }
                }

                    // 3. Pasek akcji
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
                    ) {
                    if (isLiveNow) {
                        item {
                            NuvioButton(
                                label = stringResource(R.string.nuvio_detail_watch_live),
                                icon = "play",
                                kind = NuvioButtonKind.Action,
                                focusRequester = primaryFocus,
                                onClick = { onPlayLive(channel) },
                            )
                        }
                    } else if (isPastCatchup) {
                        item {
                            NuvioButton(
                                label = stringResource(R.string.nuvio_detail_watch_archive),
                                icon = "play",
                                kind = NuvioButtonKind.Action,
                                focusRequester = primaryFocus,
                                onClick = { onPlayArchive(channel, programme, 0L) },
                            )
                        }
                    } else if (playableEpisode != null) {
                        item {
                            NuvioButton(
                                label = stringResource(
                                    if (playableEpisode.kind == NuvioAiringKind.LIVE) R.string.nuvio_detail_watch_live
                                    else R.string.nuvio_detail_watch_archive,
                                ),
                                icon = "play",
                                kind = NuvioButtonKind.Action,
                                focusRequester = primaryFocus,
                                onClick = {
                                    if (playableEpisode.kind == NuvioAiringKind.LIVE) onPlayLive(playableEpisode.channel)
                                    else onPlayArchive(playableEpisode.channel, playableEpisode.programme, 0L)
                                },
                            )
                        }
                    }

                    val firstNeedsFocus = !isLiveNow && !isPastCatchup && playableEpisode == null
                    item {
                        NuvioButton(
                            label = stringResource(if (isFollowing) R.string.nuvio_detail_fav_added else R.string.nuvio_detail_fav_add),
                            icon = if (isFollowing) "check" else "heart",
                            kind = NuvioButtonKind.Standard,
                            selected = isFollowing,
                            focusRequester = if (firstNeedsFocus) primaryFocus else null,
                            onClick = { stateStore.toggleFollowShow(showTitle) },
                        )
                    }

                    if (remindTarget != null) {
                        item {
                            NuvioButton(
                                label = stringResource(if (isReminded) R.string.nuvio_detail_reminded else R.string.nuvio_detail_remind),
                                icon = "bell",
                                kind = NuvioButtonKind.Standard,
                                selected = isReminded,
                                onClick = { stateStore.toggleReminder(remindTarget.first, remindTarget.second) },
                            )
                        }
                    }

                    val watchedNow = currentWatchStatus == NuvioWatchStatus.WATCHED
                    item {
                        NuvioButton(
                            label = stringResource(if (watchedNow) R.string.nuvio_detail_mark_unwatched else R.string.nuvio_detail_mark_watched),
                            icon = "check",
                            kind = NuvioButtonKind.Standard,
                            selected = watchedNow,
                            onClick = { stateStore.markEpisodeWatched(showTitle, epKey, !watchedNow) },
                        )
                    }
                    }
                }
            }

            // 4. Odcinki (Na zywo + Archiwum) z opcjonalnym filtrem sezonow i danymi TVDB
            if (loadingAirings) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
                        items(4) {
                            NuvioSkeletonBox(Modifier.width(NuvioSize.LandscapeW).height(NuvioSize.LandscapeH))
                        }
                    }
                }
            } else if (episodes.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
                        val sectionTitle = selectedSeason?.let { stringResource(R.string.nuvio_detail_episodes_season, it) }
                            ?: stringResource(R.string.nuvio_detail_episodes)
                        NuvioText(sectionTitle, variant = NuvioTextVariant.TitleSection, lines = 1)

                        if (seasons.size > 1) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8)) {
                                item {
                                    NuvioButton(
                                        label = stringResource(R.string.nuvio_detail_season_all),
                                        kind = NuvioButtonKind.Chip,
                                        selected = selectedSeason == null,
                                        onClick = { selectedSeason = null },
                                    )
                                }
                                items(seasons) { s ->
                                    NuvioButton(
                                        label = stringResource(R.string.nuvio_detail_season_n, s),
                                        kind = NuvioButtonKind.Chip,
                                        selected = selectedSeason == s,
                                        onClick = { selectedSeason = s },
                                    )
                                }
                            }
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
                            itemsIndexed(
                                filteredEpisodes,
                                key = { idx, item -> "${item.channel.id}_${item.programme.startMs}_$idx" },
                            ) { _, airing ->
                                val epMapKey = "${airing.season ?: 0}x${airing.episode ?: 0}"
                                val epMeta = epMetas[epMapKey]
                                val epRecKey = "$showKey|${airing.episodeKey.ifEmpty { showKey }}"
                                val rec = watchByKey[epRecKey]
                                val watched = rec?.status == NuvioWatchStatus.WATCHED
                                val progress = if (rec != null && rec.durationMs > 0L && rec.status == NuvioWatchStatus.IN_PROGRESS) {
                                    (rec.watchedMs.toFloat() / rec.durationMs.toFloat()).coerceIn(0.03f, 0.98f)
                                } else null
                                val epTitle = listOfNotNull(
                                    airing.programme.episodeLabel ?: airing.episode?.let { e ->
                                        airing.season?.let { s -> "S${s}E${e}" } ?: "O${e}"
                                    },
                                    epMeta?.name,
                                ).joinToString(" · ").ifEmpty {
                                    dateTimeFmt.format(Date(airing.programme.startMs))
                                }
                                NuvioMediaCard(
                                    image = epMeta?.stillUrl ?: coverUrl ?: airing.programme.imageUrl,
                                    title = epTitle,
                                    subtitle = "${airing.channel.displayName} · ${timeFmt.format(Date(airing.programme.startMs))}",
                                    width = NuvioSize.StillW,
                                    height = NuvioSize.StillH,
                                    status = if (airing.kind == NuvioAiringKind.LIVE) NuvioCardStatus.Live else NuvioCardStatus.Archive,
                                    badge = if (watched) stringResource(R.string.nuvio_detail_watched_badge) else airing.tagLabel,
                                    badgeStrong = watched,
                                    progress = progress,
                                    logoUrl = airing.channel.logoUrl,
                                    channelFallbackLabel = airing.channel.displayName,
                                    onClick = {
                                        if (airing.kind == NuvioAiringKind.LIVE) onPlayLive(airing.channel)
                                        else onPlayArchive(airing.channel, airing.programme, 0L)
                                    },
                                    onLongClick = {
                                        stateStore.markEpisodeWatched(
                                            showTitle,
                                            airing.episodeKey.ifEmpty { epKey },
                                            !watched,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // 5. Najblizsze emisje (SOON + przypomnienia)
            if (upcoming.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
                        NuvioText(stringResource(R.string.nuvio_player_details_upcoming), variant = NuvioTextVariant.TitleSection, lines = 1)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
                            itemsIndexed(
                                upcoming,
                                key = { idx, item -> "soon_${item.channel.id}_${item.programme.startMs}_$idx" },
                            ) { _, airing ->
                                val rem = reminders.any {
                                    it.channelId == airing.channel.id && it.startMs == airing.programme.startMs
                                }
                                NuvioMediaCard(
                                    image = coverUrl ?: airing.programme.imageUrl,
                                    title = dateTimeFmt.format(Date(airing.programme.startMs)),
                                    subtitle = airing.channel.displayName,
                                    width = NuvioSize.NextW,
                                    height = NuvioSize.NextH,
                                    badge = if (rem) stringResource(R.string.nuvio_detail_reminded) else airing.tagLabel,
                                    badgeStrong = rem,
                                    logoUrl = airing.channel.logoUrl,
                                    channelFallbackLabel = airing.channel.displayName,
                                    onClick = { stateStore.toggleReminder(airing.channel, airing.programme) },
                                )
                            }
                        }
                    }
                }
            }

            // 6. Obsada i tworcy (TMDB/TVDB + EPG.OVH credits)
            val castList = meta?.cast?.takeIf { it.isNotEmpty() }
                ?: programme.actors.map { NuvioPerson(it, "") }
            val dirs = meta?.directors?.takeIf { it.isNotEmpty() }
                ?: programme.directors
            if (castList.isNotEmpty() || dirs.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8)) {
                        NuvioText(stringResource(R.string.nuvio_detail_cast), variant = NuvioTextVariant.TitleSection, lines = 1)
                        if (dirs.isNotEmpty()) {
                            NuvioText(
                                text = stringResource(R.string.nuvio_detail_director, dirs.joinToString(", ")),
                                variant = NuvioTextVariant.Label,
                                tone = NuvioTone.Secondary,
                                lines = 1,
                            )
                        }
                        if (castList.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8)) {
                                items(castList.take(12), key = { "${it.name}_${it.role}" }) { person ->
                                    NuvioSurface(
                                        kind = NuvioSurfaceKind.Surface,
                                        shape = RoundedCornerShape(NuvioRadius.Radius16),
                                        modifier = Modifier.padding(vertical = NuvioSpacing.Space4),
                                    ) {
                                        Column(
                                            Modifier.padding(horizontal = NuvioSpacing.Space12, vertical = NuvioSpacing.Space8),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            NuvioText(person.name, variant = NuvioTextVariant.LabelSmall, lines = 1)
                                            if (person.role.isNotBlank()) {
                                                NuvioText(person.role, variant = NuvioTextVariant.CaptionRegular, tone = NuvioTone.Secondary, lines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 7. Sekcja informacji technicznych
            item {
                Column(verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8)) {
                    NuvioText(stringResource(R.string.nuvio_detail_info), variant = NuvioTextVariant.TitleSection, lines = 1)
                    DetailInfoRow(stringResource(R.string.nuvio_detail_channel), channel.displayName)
                    val cat = programme.category ?: channel.categoryName
                    if (!cat.isNullOrBlank()) {
                        DetailInfoRow(stringResource(R.string.nuvio_detail_category), cat)
                    }
                    programme.country?.takeIf { it.isNotBlank() }?.let {
                        DetailInfoRow(stringResource(R.string.nuvio_detail_country), it)
                    }
                    programme.ageRating?.takeIf { it.isNotBlank() }?.let {
                        DetailInfoRow(stringResource(R.string.nuvio_detail_age), it)
                    }
                    programme.lengthMin?.let {
                        DetailInfoRow(stringResource(R.string.nuvio_detail_runtime), stringResource(R.string.nuvio_detail_runtime_min, it))
                    }
                    DetailInfoRow(
                        stringResource(R.string.nuvio_detail_airing),
                        "${dateTimeFmt.format(Date(programme.startMs))} – ${timeFmt.format(Date(programme.stopMs))}",
                    )
                    if (archiveDays > 0) {
                        DetailInfoRow(
                            stringResource(R.string.nuvio_detail_archive),
                            stringResource(R.string.nuvio_catchup_archive_days, archiveDays),
                        )
                    }
                    DetailInfoRow(stringResource(R.string.nuvio_detail_source), meta?.sourceLabel ?: "EPG")
                }
            }
        }
    }
}

@Composable
private fun DetailInfoRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space16),
    ) {
        NuvioText(label, variant = NuvioTextVariant.LabelSmall, tone = NuvioTone.Secondary, modifier = Modifier.width(150.dp), lines = 1)
        NuvioText(value, variant = NuvioTextVariant.BodySmall, tone = NuvioTone.Primary, modifier = Modifier.weight(1f), lines = 2)
    }
}
