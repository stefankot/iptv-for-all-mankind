package pl.iptv.owntv.ext.sync

import android.util.Log
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import androidx.room.execSQL
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pl.iptv.owntv.ext.memory.PhysicalMemoryRegulator
import tv.own.owntv.core.database.OwnTVDatabase
import tv.own.owntv.core.ext.ExtHooks
import java.util.concurrent.ConcurrentHashMap

/**
 * Serializes catalog imports (fijerena sequential SQLite staging + ReSeq Live-first) with
 * F0-calibrated batch sizes (1000 rows/tx on JMGO eMMC) and active-playback yielding.
 */
class SequentialSyncCoordinator(
    private val memoryRegulator: PhysicalMemoryRegulator,
    private val dbProvider: () -> OwnTVDatabase?,
) : ExtHooks.SyncCoordinatorHook {

    private val syncMutex = Mutex()
    private val selectedCategoryIdsBySource = ConcurrentHashMap<Long, Set<String>>()
    var onPostSyncHook: (suspend (Long) -> Unit)? = null

    override suspend fun <T> withSerializedSync(sourceId: Long, block: suspend () -> T): T =
        syncMutex.withLock {
            // Brief yield if active playback just started, avoiding CPU/eMMC contention on start.
            if (memoryRegulator.isPlaybackActive()) {
                delay(250L)
            }
            val start = System.currentTimeMillis()
            Log.i(TAG, "Serialized sync lock acquired sourceId=$sourceId batch=$CALIBRATED_BATCH_SIZE")
            try {
                stagePrepareSource(sourceId)
                block()
            } finally {
                Log.i(TAG, "Serialized sync lock released sourceId=$sourceId ms=${System.currentTimeMillis() - start}")
            }
        }

    override fun phaseConcurrency(): Int = 1 // Live -> Series -> Movies sequentially

    override fun batchSize(fresh: Boolean, defaultSize: Int): Int = CALIBRATED_BATCH_SIZE

    override fun allowNonEmptyBulkDrop(): Boolean = true

    override suspend fun onSourceSynced(sourceId: Long) {
        onPostSyncHook?.invoke(sourceId)
    }

    override suspend fun checkpointWalIfIdle() {
        if (memoryRegulator.isPlaybackActive()) return
        val db = dbProvider() ?: return
        runCatching {
            db.useWriterConnection { conn ->
                conn.execSQL("PRAGMA wal_checkpoint(TRUNCATE)")
            }
            Log.i(TAG, "WAL checkpoint(TRUNCATE) completed")
        }
    }

    fun setSelectedCategories(sourceId: Long, remoteCategoryIds: Set<String>) {
        if (remoteCategoryIds.isEmpty()) selectedCategoryIdsBySource.remove(sourceId)
        else selectedCategoryIdsBySource[sourceId] = remoteCategoryIds
    }

    fun isCategoryIncluded(sourceId: Long, remoteCategoryId: String?): Boolean {
        val selected = selectedCategoryIdsBySource[sourceId] ?: return true
        return remoteCategoryId != null && remoteCategoryId in selected
    }

    private suspend fun stagePrepareSource(sourceId: Long) {
        val db = dbProvider() ?: return
        runCatching {
            return db.useWriterConnection { conn ->
                conn.usePrepared("DELETE FROM ext_stage_channels WHERE source_id = ?") {
                    it.bindLong(1, sourceId); it.step()
                }
                conn.usePrepared("DELETE FROM ext_stage_movies WHERE source_id = ?") {
                    it.bindLong(1, sourceId); it.step()
                }
                conn.usePrepared("DELETE FROM ext_stage_series WHERE source_id = ?") {
                    it.bindLong(1, sourceId); it.step()
                }
            }
        }
    }

    /**
     * Stages a source's remote IDs + hashes into `ext_stage_*` inside SQLite and computes SQL-side
     * delta counts without retaining large HashSet/HashMap structures on the Java heap.
     */
    suspend fun stageLiveChannelHashes(
        sourceId: Long,
        rows: Sequence<Triple<String, Int, String>>,
    ): StageDiffSummary {
        val db = dbProvider() ?: return StageDiffSummary(0, 0, 0)
        var staged = 0
        return db.useWriterConnection { conn ->
            conn.execSQL("DELETE FROM ext_stage_channels WHERE source_id = $sourceId")
            conn.immediateTransaction {
                usePrepared(
                    "INSERT INTO ext_stage_channels(source_id, remote_id, content_hash, norm_key) VALUES (?, ?, ?, ?)",
                ) { stmt ->
                    rows.forEach { (remoteId, hash, normKey) ->
                        stmt.bindLong(1, sourceId)
                        stmt.bindText(2, remoteId)
                        stmt.bindLong(3, hash.toLong())
                        stmt.bindText(4, normKey)
                        stmt.step()
                        stmt.reset()
                        staged++
                    }
                }
            }
            val toDelete = conn.usePrepared(
                """
                SELECT COUNT(*) FROM channels c
                WHERE c.sourceId = ? AND c.remoteId IS NOT NULL
                  AND NOT EXISTS (
                    SELECT 1 FROM ext_stage_channels s WHERE s.source_id = c.sourceId AND s.remote_id = c.remoteId
                  )
                """.trimIndent(),
            ) { stmt ->
                stmt.bindLong(1, sourceId)
                if (stmt.step()) stmt.getLong(0).toInt() else 0
            }
            val unchanged = conn.usePrepared(
                """
                SELECT COUNT(*) FROM channels c
                JOIN ext_stage_channels s ON s.source_id = c.sourceId AND s.remote_id = c.remoteId
                WHERE c.sourceId = ? AND c.contentHash = s.content_hash
                """.trimIndent(),
            ) { stmt ->
                stmt.bindLong(1, sourceId)
                if (stmt.step()) stmt.getLong(0).toInt() else 0
            }
            conn.execSQL("DELETE FROM ext_stage_channels WHERE source_id = $sourceId")
            StageDiffSummary(staged, unchanged, toDelete)
        }
    }

    data class StageDiffSummary(
        val stagedCount: Int,
        val unchangedCount: Int,
        val staleCount: Int,
    )

    companion object {
        private const val TAG = "ExtSyncCoord"
        // Calibrated in F0 on JMGO eMMC: 1000 rows/tx took 572 ms / 20k rows vs 1091 ms at 128 rows/tx.
        const val CALIBRATED_BATCH_SIZE = 1000
    }
}
