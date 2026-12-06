package pl.iptv.owntv.ext.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.room.useReaderConnection
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import pl.iptv.owntv.ext.memory.PhysicalMemoryRegulator
import pl.iptv.owntv.ext.merge.LiveUnionFindMerger
import pl.iptv.owntv.ext.merge.VodSqlStreamMerger
import pl.iptv.owntv.ext.player.FailoverAndArchiveRouter
import pl.iptv.owntv.ext.sync.SequentialSyncCoordinator
import tv.own.owntv.core.database.OwnTVDatabase
import java.io.File

@Immutable
data class ExtDiagnosticsState(
    val ramTierLabel: String,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val psiSummary: String,
    val dbSizeMb: Double,
    val walSizeMb: Double,
    val epgFtsRows: Long,
    val liveGroups: Long,
    val vodGroups: Long,
    val tidyViewEnabled: Boolean,
)

@Composable
fun ExtDiagnosticsHostScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val koin = remember { GlobalContext.get() }
    val memReg = remember { koin.get<PhysicalMemoryRegulator>() }
    val db = remember { koin.get<OwnTVDatabase>() }
    val router = remember { koin.get<FailoverAndArchiveRouter>() }
    val syncCoord = remember { koin.get<SequentialSyncCoordinator>() }
    val liveMerger = remember { koin.get<LiveUnionFindMerger>() }
    val vodMerger = remember { koin.get<VodSqlStreamMerger>() }

    var refreshTick by remember { mutableIntStateOf(0) }
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var uiState by remember {
        mutableStateOf(
            ExtDiagnosticsState(
                ramTierLabel = "...",
                totalRamMb = 0L,
                availableRamMb = 0L,
                psiSummary = "...",
                dbSizeMb = 0.0,
                walSizeMb = 0.0,
                epgFtsRows = 0L,
                liveGroups = 0L,
                vodGroups = 0L,
                tidyViewEnabled = router.isTidyViewEnabled(),
            ),
        )
    }

    LaunchedEffect(refreshTick) {
        val snap = memReg.snapshot(context)
        val dbFile = context.getDatabasePath(OwnTVDatabase.NAME)
        val walFile = File("${dbFile.absolutePath}-wal")
        var fts = 0L
        var liveGrp = 0L
        var vodGrp = 0L
        runCatching {
            db.useReaderConnection { conn ->
                suspend fun q(sql: String): Long = conn.usePrepared(sql) { if (it.step()) it.getLong(0) else 0L }
                fts = q("SELECT COALESCE(SUM(indexed_rows), 0) FROM ext_epg_fts_state")
                liveGrp = q("SELECT COUNT(*) FROM ext_group WHERE media_type='LIVE'")
                vodGrp = q("SELECT COUNT(*) FROM ext_group WHERE media_type!='LIVE'")
            }
        }
        val psiText = if (snap.psi.fromProcPsi) "some=${snap.psi.someAvg10 ?: 0.0}" else "fallback-avail"
        uiState = ExtDiagnosticsState(
            ramTierLabel = snap.tier.name,
            totalRamMb = snap.totalBytes / 1048576L,
            availableRamMb = snap.availableBytes / 1048576L,
            psiSummary = psiText,
            dbSizeMb = dbFile.length() / (1024.0 * 1024.0),
            walSizeMb = walFile.length() / (1024.0 * 1024.0),
            epgFtsRows = fts,
            liveGroups = liveGrp,
            vodGroups = vodGrp,
            tidyViewEnabled = router.isTidyViewEnabled(),
        )
    }

    ExtDiagnosticsScreen(
        state = uiState,
        busyLabel = busyLabel,
        onToggleTidyView = { enabled ->
            router.setTidyViewEnabled(enabled)
            refreshTick++
        },
        onTriggerMerge = {
            scope.launch {
                busyLabel = "Scalanie i FTS..."
                runCatching {
                    liveMerger.rebuildGroups()
                    vodMerger.rebuildVodGroups()
                }
                busyLabel = null
                refreshTick++
            }
        },
        onCheckpointWal = {
            scope.launch {
                busyLabel = "Czyszczenie WAL..."
                syncCoord.checkpointWalIfIdle()
                busyLabel = null
                refreshTick++
            }
        },
        onBack = onBack,
        modifier = modifier,
    )
}

/**
 * Minimal Compose TV diagnostics card with stable `@Immutable` state and zero redundant
 * recompositions (M3UAndroid PR #404 pattern). Strings stay inside `:ext`.
 */
@Composable
fun ExtDiagnosticsScreen(
    state: ExtDiagnosticsState,
    onToggleTidyView: (Boolean) -> Unit,
    onTriggerMerge: () -> Unit,
    busyLabel: String? = null,
    onCheckpointWal: () -> Unit = {},
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "OwnTV+ Optymalizacja (:ext)",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = "Pamięć: ${state.ramTierLabel} (${state.availableRamMb}/${state.totalRamMb} MB) | PSI: ${state.psiSummary}",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = "Baza danych: ${"%.2f".format(state.dbSizeMb)} MB | Dziennik WAL: ${"%.2f".format(state.walSizeMb)} MB",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = "Indeks EPG: ${state.epgFtsRows} | Grupy Live: ${state.liveGroups} | Grupy VOD: ${state.vodGroups}",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (busyLabel != null) {
            Text(text = busyLabel, style = MaterialTheme.typography.bodyMedium)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(onClick = { onToggleTidyView(!state.tidyViewEnabled) }) {
                Text(text = if (state.tidyViewEnabled) "Tidy View: WŁ" else "Tidy View: WYŁ")
            }
            Button(onClick = onTriggerMerge, enabled = busyLabel == null) {
                Text(text = "Przelicz duplikaty")
            }
            Button(onClick = onCheckpointWal, enabled = busyLabel == null) {
                Text(text = "Opróżnij WAL")
            }
            Button(onClick = onBack) {
                Text(text = "Wróć")
            }
        }
    }
}
