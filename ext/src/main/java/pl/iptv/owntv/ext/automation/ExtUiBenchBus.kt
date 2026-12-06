package pl.iptv.owntv.ext.automation

import android.util.Log
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Lekka szyna telemetrii i sterowania ekranami UI dla automatycznej weryfikacji ADB
 * (bez cyklicznej zaleznosci miedzy `:ext` i `:ui-nuvio`).
 */
object ExtUiBenchBus {
    const val TAG = "EXT_UI_BENCH"

    data class UiCommand(
        val type: String,
        val screen: String = "",
        val query: String = "",
        val channelId: Long = -1L,
        val emittedAtMs: Long = System.currentTimeMillis(),
    )

    private val _commands = MutableSharedFlow<UiCommand>(extraBufferCapacity = 16)
    val commands: SharedFlow<UiCommand> = _commands.asSharedFlow()

    private val metrics = ConcurrentHashMap<String, Long>()

    fun dispatch(command: UiCommand) {
        Log.i(TAG, "CMD=${command.type} screen=${command.screen} ch=${command.channelId} q=${command.query}")
        _commands.tryEmit(command)
    }

    fun recordMetric(name: String, durationMs: Long, extra: String = "") {
        metrics[name] = durationMs
        val suffix = if (extra.isNotBlank()) " $extra" else ""
        Log.i(TAG, "METRIC $name=${durationMs}ms$suffix")
    }

    fun dumpSummary(): String = buildString {
        appendLine("STATUS=OK")
        metrics.entries.sortedBy { it.key }.forEach { (k, v) ->
            appendLine("$k=${v}ms")
        }
    }
}
