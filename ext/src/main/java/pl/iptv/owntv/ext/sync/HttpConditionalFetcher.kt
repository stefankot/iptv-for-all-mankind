package pl.iptv.owntv.ext.sync

import android.content.Context
import androidx.room.useWriterConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Request
import pl.iptv.owntv.ext.memory.PhysicalMemoryRegulator
import tv.own.owntv.core.database.OwnTVDatabase
import tv.own.owntv.core.ext.ExtHooks
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Conditional HTTP cache (`If-None-Match` / `If-Modified-Since` -> `304 Not Modified`,
 * ultra-tv pattern) + HTTP 404/405/501/502 abort guard (ottplay-android pattern) + skip
 * 155 MB uncompressed EPG TeeInputStream write on low/mid RAM TV boxes.
 */
class HttpConditionalFetcher(
    private val memoryRegulator: PhysicalMemoryRegulator,
    private val dbProvider: () -> OwnTVDatabase?,
) : ExtHooks.HttpConditionalHook {

    data class Entry(
        val etag: String?,
        val lastModified: String?,
        val lastStatus: Int,
        val lastCheckedMs: Long,
    )

    private val cache = ConcurrentHashMap<String, Entry>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val notModifiedCount = AtomicInteger(0)
    val guardedErrorCount = AtomicInteger(0)

    override fun beforeRequest(url: String, builder: Request.Builder) {
        val entry = cache[url] ?: return
        entry.etag?.takeIf { it.isNotBlank() }?.let { builder.header("If-None-Match", it) }
        entry.lastModified?.takeIf { it.isNotBlank() }?.let { builder.header("If-Modified-Since", it) }
    }

    override fun onResponse(url: String, code: Int, etag: String?, lastModified: String?) {
        val now = System.currentTimeMillis()
        when {
            code == 304 -> {
                notModifiedCount.incrementAndGet()
                val prev = cache[url]
                if (prev != null) {
                    val updated = prev.copy(lastStatus = 304, lastCheckedMs = now)
                    cache[url] = updated
                    persistEntry(url, updated)
                }
            }
            code in 200..299 && (!etag.isNullOrBlank() || !lastModified.isNullOrBlank()) -> {
                val updated = Entry(etag, lastModified, code, now)
                cache[url] = updated
                persistEntry(url, updated)
            }
            shouldAbortRefreshOnStatus(code) -> {
                guardedErrorCount.incrementAndGet()
            }
        }
    }

    override fun skipUncompressedEpgCache(context: Context): Boolean =
        memoryRegulator.snapshot(context).tier != PhysicalMemoryRegulator.RamTier.HIGH_RAM

    fun getCachedEntry(url: String): Entry? = cache[url]

    fun seedForTest(url: String, etag: String?, lastModified: String? = null) {
        cache[url] = Entry(etag, lastModified, 200, System.currentTimeMillis())
    }

    private fun persistEntry(url: String, entry: Entry) {
        val db = dbProvider() ?: return
        scope.launch {
            runCatching {
                db.useWriterConnection { conn ->
                    conn.usePrepared(
                        """
                        INSERT OR REPLACE INTO ext_etag_cache(url, etag, last_modified, last_status, last_checked_ms)
                        VALUES (?, ?, ?, ?, ?)
                        """.trimIndent(),
                    ) { stmt ->
                        stmt.bindText(1, url)
                        if (entry.etag != null) stmt.bindText(2, entry.etag) else stmt.bindNull(2)
                        if (entry.lastModified != null) stmt.bindText(3, entry.lastModified) else stmt.bindNull(3)
                        stmt.bindLong(4, entry.lastStatus.toLong())
                        stmt.bindLong(5, entry.lastCheckedMs)
                        stmt.step()
                    }
                }
            }
        }
    }
}
