package pl.iptv.owntv.ext.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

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

/**
 * Minimal Compose TV diagnostics card with stable `@Immutable` state and zero redundant
 * recompositions (M3UAndroid PR #404 pattern). Strings stay inside `:ext`.
 */
@Composable
fun ExtDiagnosticsScreen(
    state: ExtDiagnosticsState,
    onToggleTidyView: (Boolean) -> Unit,
    onTriggerMerge: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "OwnTV+:Ext Diagnostics",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = "RAM: ${state.ramTierLabel} (${state.availableRamMb}/${state.totalRamMb} MB) | PSI: ${state.psiSummary}",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = "SQLite DB: ${"%.2f".format(state.dbSizeMb)} MB | WAL: ${"%.2f".format(state.walSizeMb)} MB",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = "EPG FTS4 rows: ${state.epgFtsRows} | Live groups: ${state.liveGroups} | VOD groups: ${state.vodGroups}",
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Button(onClick = { onToggleTidyView(!state.tidyViewEnabled) }) {
                Text(text = if (state.tidyViewEnabled) "Tidy View: ON" else "Tidy View: OFF")
            }
            Button(onClick = onTriggerMerge) {
                Text(text = "Rebuild Merge & FTS")
            }
        }
    }
}
