package pl.iptv.owntv.uinuvio.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import kotlinx.coroutines.delay
import pl.iptv.owntv.uinuvio.R
import pl.iptv.owntv.uinuvio.catchup.NuvioCoverResolver
import pl.iptv.owntv.uinuvio.ds.NuvioButton
import pl.iptv.owntv.uinuvio.ds.NuvioButtonKind
import pl.iptv.owntv.uinuvio.ds.NuvioCardStatus
import pl.iptv.owntv.uinuvio.ds.NuvioClock
import pl.iptv.owntv.uinuvio.ds.NuvioColor
import pl.iptv.owntv.uinuvio.ds.NuvioMediaCard
import pl.iptv.owntv.uinuvio.ds.NuvioRowStatus
import pl.iptv.owntv.uinuvio.ds.NuvioSize
import pl.iptv.owntv.uinuvio.ds.NuvioSpacing
import pl.iptv.owntv.uinuvio.ds.NuvioText
import pl.iptv.owntv.uinuvio.ds.NuvioTextVariant
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import pl.iptv.owntv.uinuvio.engine.NuvioTile
import pl.iptv.owntv.uinuvio.engine.NuvioTileMark
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NuvioDiscoverScreen(
    repo: NuvioEngineRepository,
    stateStore: NuvioStateStore,
    coverResolver: NuvioCoverResolver,
    favoriteIds: Set<Long>,
    onBack: () -> Unit,
    onOpenGuide: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenRecents: () -> Unit,
    onOpenSettings: () -> Unit,
    onPlayLive: (NuvioChannel) -> Unit,
    onPlayArchive: (NuvioChannel, NuvioProgramme, Long) -> Unit,
    onOpenProgramme: (NuvioChannel, NuvioProgramme) -> Unit,
) {
    val p = NuvioColor
    BackHandler(onBack = onBack)

    var loading by remember { mutableStateOf(true) }
    var favTiles by remember { mutableStateOf<List<NuvioTile>>(emptyList()) }
    var liveTiles by remember { mutableStateOf<List<NuvioTile>>(emptyList()) }
    var archiveTiles by remember { mutableStateOf<List<NuvioTile>>(emptyList()) }
    var resumeTiles by remember { mutableStateOf<List<NuvioTile>>(emptyList()) }
    var myListTiles by remember { mutableStateOf<List<NuvioTile>>(emptyList()) }
    val resolvedCovers = remember { mutableStateMapOf<String, String>() }
    val firstFocus = remember { FocusRequester() }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    LaunchedEffect(favoriteIds) {
        loading = true
        stateStore.ensureLoaded()
        val nowMs = System.currentTimeMillis()
        val sources = repo.activeSources().map { it.id }
        val baseChannels = repo.loadChannelsWindow(sources, limit = 36)
        val favChannels = if (favoriteIds.isNotEmpty()) {
            repo.loadChannelsWindow(sources, onlyChannelIds = favoriteIds.take(20), limit = 20)
        } else emptyList()

        favTiles = favChannels.mapNotNull { ch ->
            val pr = repo.loadGuideRow(ch, nowMs - 300_000L, nowMs + 600_000L, withDescription = false)
                .firstOrNull { it.isLiveAt(nowMs) }
            NuvioTile(ch, pr, NuvioTileMark.LIVE, pr?.progressAt(nowMs))
        }
        liveTiles = baseChannels.take(18).mapNotNull { ch ->
            val pr = repo.loadGuideRow(ch, nowMs - 300_000L, nowMs + 600_000L, withDescription = false)
                .firstOrNull { it.isLiveAt(nowMs) } ?: return@mapNotNull null
            NuvioTile(ch, pr, NuvioTileMark.LIVE, pr.progressAt(nowMs))
        }
        archiveTiles = baseChannels.filter { it.catchup }.take(16).mapNotNull { ch ->
            val pr = repo.loadGuideRow(ch, nowMs - 12L * 3_600_000L, nowMs, withDescription = false)
                .lastOrNull { it.isPastAt(nowMs) } ?: return@mapNotNull null
            NuvioTile(ch, pr, NuvioTileMark.ARCHIVE)
        }
        resumeTiles = stateStore.resumes.value.filter { it.started }.take(12).mapNotNull { res ->
            val ch = repo.getChannel(res.channelId) ?: return@mapNotNull null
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
            val watchable = pr.isLiveAt(nowMs) || (pr.isPastAt(nowMs) && ch.catchup)
            if (!watchable) return@mapNotNull null
            NuvioTile(ch, pr, NuvioTileMark.RESUME, progress = res.fraction)
        }
        myListTiles = stateStore.myList.value.take(14).mapNotNull { item ->
            val ch = repo.getChannel(item.channelId) ?: return@mapNotNull null
            val pr = NuvioProgramme(
                id = 0L,
                sourceId = ch.sourceId,
                epgChannelId = ch.epgChannelId ?: "",
                startMs = item.startMs,
                stopMs = item.stopMs,
                title = item.title,
                episodeLabel = item.episodeLabel,
            )
            val mark = when {
                pr.isLiveAt(nowMs) -> NuvioTileMark.LIVE
                pr.isPastAt(nowMs) && ch.catchup -> NuvioTileMark.ARCHIVE
                else -> NuvioTileMark.SOON
            }
            NuvioTile(ch, pr, mark)
        }
        loading = false
        delay(50L)
        runCatching { firstFocus.requestFocus() }

        // Do-uzupelnienie okladek w tle (Semaphore(3) wewnatrz CoverResolvera).
        val allVisible = (resumeTiles + favTiles + liveTiles + archiveTiles).take(24)
        for (t in allVisible) {
            val pr = t.programme ?: continue
            val url = coverResolver.resolveCover(t.channel, pr)
            if (!url.isNullOrBlank()) resolvedCovers[t.key] = url
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(p.bg)
            .padding(horizontal = NuvioSpacing.Space40, vertical = NuvioSpacing.Space24),
        verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space16),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NuvioButton(label = stringResource(R.string.nuvio_nav_guide), icon = "tv", kind = NuvioButtonKind.Chip, onClick = onOpenGuide)
            NuvioButton(
                label = stringResource(R.string.nuvio_nav_discover),
                icon = "discover",
                kind = NuvioButtonKind.Chip,
                selected = true,
                focusRequester = firstFocus,
                onClick = {},
            )
            NuvioButton(label = stringResource(R.string.nuvio_nav_search), icon = "search", kind = NuvioButtonKind.Chip, onClick = onOpenSearch)
            NuvioButton(label = stringResource(R.string.nuvio_nav_recents), icon = "history", kind = NuvioButtonKind.Chip, onClick = onOpenRecents)
            NuvioButton(label = stringResource(R.string.nuvio_nav_settings), icon = "settings", kind = NuvioButtonKind.Chip, onClick = onOpenSettings)
            Spacer(Modifier.weight(1f))
            NuvioClock()
        }

        if (loading) {
            NuvioRowStatus(message = stringResource(R.string.nuvio_rail_loading), loading = true)
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space20),
                contentPadding = PaddingValues(bottom = NuvioSpacing.Space24),
            ) {
                if (resumeTiles.isNotEmpty()) {
                    item {
                        DiscoverShelf(
                            title = stringResource(R.string.nuvio_discover_resume),
                            tiles = resumeTiles,
                            resolvedCovers = resolvedCovers,
                            timeFmt = timeFmt,
                            onTileClick = { t ->
                                val pr = t.programme ?: return@DiscoverShelf
                                val res = stateStore.resumeFor(t.channel.id, pr.startMs)
                                val offset = ((res?.positionMs ?: pr.startMs) - pr.startMs - 10_000L).coerceAtLeast(0L)
                                if (pr.isLiveAt(System.currentTimeMillis())) onPlayLive(t.channel)
                                else onPlayArchive(t.channel, pr, offset)
                            },
                            onTileLongClick = { t -> t.programme?.let { onOpenProgramme(t.channel, it) } },
                        )
                    }
                }
                if (favTiles.isNotEmpty()) {
                    item {
                        DiscoverShelf(
                            title = stringResource(R.string.nuvio_discover_fav),
                            tiles = favTiles,
                            resolvedCovers = resolvedCovers,
                            timeFmt = timeFmt,
                            onTileClick = { onPlayLive(it.channel) },
                            onTileLongClick = { t -> t.programme?.let { onOpenProgramme(t.channel, it) } },
                        )
                    }
                }
                if (liveTiles.isNotEmpty()) {
                    item {
                        DiscoverShelf(
                            title = stringResource(R.string.nuvio_discover_live),
                            tiles = liveTiles,
                            resolvedCovers = resolvedCovers,
                            timeFmt = timeFmt,
                            onTileClick = { onPlayLive(it.channel) },
                            onTileLongClick = { t -> t.programme?.let { onOpenProgramme(t.channel, it) } },
                        )
                    }
                }
                if (archiveTiles.isNotEmpty()) {
                    item {
                        DiscoverShelf(
                            title = stringResource(R.string.nuvio_discover_archive),
                            tiles = archiveTiles,
                            resolvedCovers = resolvedCovers,
                            timeFmt = timeFmt,
                            onTileClick = { t -> t.programme?.let { onPlayArchive(t.channel, it, 0L) } },
                            onTileLongClick = { t -> t.programme?.let { onOpenProgramme(t.channel, it) } },
                        )
                    }
                }
                if (myListTiles.isNotEmpty()) {
                    item {
                        DiscoverShelf(
                            title = stringResource(R.string.nuvio_discover_mylist),
                            tiles = myListTiles,
                            resolvedCovers = resolvedCovers,
                            timeFmt = timeFmt,
                            onTileClick = { t ->
                                val pr = t.programme ?: return@DiscoverShelf
                                val now = System.currentTimeMillis()
                                when {
                                    pr.isLiveAt(now) -> onPlayLive(t.channel)
                                    pr.isPastAt(now) && t.channel.catchup -> onPlayArchive(t.channel, pr, 0L)
                                    else -> onOpenProgramme(t.channel, pr)
                                }
                            },
                            onTileLongClick = { t -> t.programme?.let { onOpenProgramme(t.channel, it) } },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverShelf(
    title: String,
    tiles: List<NuvioTile>,
    resolvedCovers: Map<String, String>,
    timeFmt: SimpleDateFormat,
    onTileClick: (NuvioTile) -> Unit,
    onTileLongClick: (NuvioTile) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
        NuvioText(text = title, variant = NuvioTextVariant.TitleShelf, lines = 1)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
            itemsIndexed(tiles, key = { idx, it -> "${it.key}_$idx" }) { _, tile ->
                val pr = tile.programme
                val status = when (tile.mark) {
                    NuvioTileMark.LIVE -> NuvioCardStatus.Live
                    NuvioTileMark.ARCHIVE, NuvioTileMark.RESUME -> NuvioCardStatus.Archive
                    else -> null
                }
                val img = resolvedCovers[tile.key] ?: tile.resolvedImageUrl ?: pr?.imageUrl
                val sub = listOfNotNull(
                    tile.channel.displayName,
                    pr?.startMs?.let { timeFmt.format(Date(it)) },
                ).joinToString(" · ")
                NuvioMediaCard(
                    image = img,
                    title = pr?.title ?: tile.channel.displayName,
                    subtitle = sub,
                    width = NuvioSize.StillW,
                    height = NuvioSize.StillH,
                    status = status,
                    progress = tile.progress,
                    series = tile.series,
                    logoUrl = tile.channel.logoUrl,
                    channelFallbackLabel = tile.channel.displayName,
                    onClick = { onTileClick(tile) },
                    onLongClick = { onTileLongClick(tile) },
                )
            }
        }
    }
}
