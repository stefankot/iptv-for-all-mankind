package pl.iptv.owntv.uinuvio.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay
import pl.iptv.owntv.uinuvio.R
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

@Composable
fun NuvioRecentsScreen(
    repo: NuvioEngineRepository,
    stateStore: NuvioStateStore,
    onBack: () -> Unit,
    onOpenGuide: () -> Unit,
    onOpenDiscover: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onPlayLive: (NuvioChannel) -> Unit,
    onPlayArchive: (NuvioChannel, NuvioProgramme, Long) -> Unit,
    onOpenProgramme: (NuvioChannel, NuvioProgramme) -> Unit,
) {
    val p = NuvioColor
    BackHandler(onBack = onBack)

    var loading by remember { mutableStateOf(true) }
    var recentTiles by remember { mutableStateOf<List<NuvioTile>>(emptyList()) }
    var resumeTiles by remember { mutableStateOf<List<NuvioTile>>(emptyList()) }
    var myListTiles by remember { mutableStateOf<List<NuvioTile>>(emptyList()) }
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        loading = true
        stateStore.ensureLoaded()
        val nowMs = System.currentTimeMillis()
        recentTiles = stateStore.recents.value.take(20).mapNotNull { rec ->
            val ch = repo.getChannel(rec.channelId) ?: return@mapNotNull null
            val pr = if (rec.programmeTitle != null && rec.startMs != null && rec.stopMs != null) {
                NuvioProgramme(
                    id = 0L,
                    sourceId = ch.sourceId,
                    epgChannelId = ch.epgChannelId ?: "",
                    startMs = rec.startMs,
                    stopMs = rec.stopMs,
                    title = rec.programmeTitle,
                )
            } else null
            val mark = if (rec.isArchive && ch.catchup) NuvioTileMark.ARCHIVE else NuvioTileMark.LIVE
            NuvioTile(ch, pr, mark)
        }
        resumeTiles = stateStore.resumes.value.filter { it.started }.take(15).mapNotNull { res ->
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
        myListTiles = stateStore.myList.value.take(20).mapNotNull { item ->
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
            NuvioButton(label = stringResource(R.string.nuvio_nav_discover), icon = "discover", kind = NuvioButtonKind.Chip, onClick = onOpenDiscover)
            NuvioButton(label = stringResource(R.string.nuvio_nav_search), icon = "search", kind = NuvioButtonKind.Chip, onClick = onOpenSearch)
            NuvioButton(
                label = stringResource(R.string.nuvio_nav_recents),
                icon = "history",
                kind = NuvioButtonKind.Chip,
                selected = true,
                focusRequester = firstFocus,
                onClick = {},
            )
            NuvioButton(label = stringResource(R.string.nuvio_nav_settings), icon = "settings", kind = NuvioButtonKind.Chip, onClick = onOpenSettings)
            Spacer(Modifier.weight(1f))
            NuvioClock()
        }

        if (loading) {
            NuvioRowStatus(message = stringResource(R.string.nuvio_rail_loading), loading = true)
        } else if (recentTiles.isEmpty() && resumeTiles.isEmpty() && myListTiles.isEmpty()) {
            NuvioRowStatus(message = stringResource(R.string.nuvio_recents_empty))
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space20),
                contentPadding = PaddingValues(bottom = NuvioSpacing.Space24),
            ) {
                if (resumeTiles.isNotEmpty()) {
                    item {
                        RecentsShelf(
                            title = stringResource(R.string.nuvio_recents_archive),
                            tiles = resumeTiles,
                            onTileClick = { t ->
                                val pr = t.programme ?: return@RecentsShelf
                                val res = stateStore.resumeFor(t.channel.id, pr.startMs)
                                val offset = ((res?.positionMs ?: pr.startMs) - pr.startMs - 10_000L).coerceAtLeast(0L)
                                if (pr.isLiveAt(System.currentTimeMillis())) onPlayLive(t.channel)
                                else onPlayArchive(t.channel, pr, offset)
                            },
                            onTileLongClick = { t -> t.programme?.let { onOpenProgramme(t.channel, it) } },
                        )
                    }
                }
                if (recentTiles.isNotEmpty()) {
                    item {
                        RecentsShelf(
                            title = stringResource(R.string.nuvio_recents_channels),
                            tiles = recentTiles,
                            onTileClick = { t ->
                                val pr = t.programme
                                if (t.mark == NuvioTileMark.ARCHIVE && pr != null && t.channel.catchup) {
                                    onPlayArchive(t.channel, pr, 0L)
                                } else {
                                    onPlayLive(t.channel)
                                }
                            },
                            onTileLongClick = { t -> t.programme?.let { onOpenProgramme(t.channel, it) } },
                        )
                    }
                }
                if (myListTiles.isNotEmpty()) {
                    item {
                        RecentsShelf(
                            title = stringResource(R.string.nuvio_recents_mylist),
                            tiles = myListTiles,
                            onTileClick = { t ->
                                val pr = t.programme ?: return@RecentsShelf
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
private fun RecentsShelf(
    title: String,
    tiles: List<NuvioTile>,
    onTileClick: (NuvioTile) -> Unit,
    onTileLongClick: (NuvioTile) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
        NuvioText(text = title, variant = NuvioTextVariant.TitleShelf, lines = 1)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12)) {
            itemsIndexed(tiles, key = { idx, it -> "${it.key}_${it.mark}_$idx" }) { _, tile ->
                val pr = tile.programme
                val status = when (tile.mark) {
                    NuvioTileMark.LIVE -> NuvioCardStatus.Live
                    NuvioTileMark.ARCHIVE, NuvioTileMark.RESUME -> NuvioCardStatus.Archive
                    else -> null
                }
                NuvioMediaCard(
                    image = pr?.imageUrl,
                    title = pr?.title ?: tile.channel.displayName,
                    subtitle = tile.channel.displayName,
                    width = NuvioSize.StillW,
                    height = NuvioSize.StillH,
                    status = status,
                    progress = tile.progress,
                    logoUrl = tile.channel.logoUrl,
                    channelFallbackLabel = tile.channel.displayName,
                    onClick = { onTileClick(tile) },
                    onLongClick = { onTileLongClick(tile) },
                )
            }
        }
    }
}
