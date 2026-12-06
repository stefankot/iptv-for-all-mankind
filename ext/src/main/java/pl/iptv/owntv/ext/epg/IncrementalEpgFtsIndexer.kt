package pl.iptv.owntv.ext.epg

import androidx.room.immediateTransaction
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import tv.own.owntv.core.database.OwnTVDatabase
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.ext.ExtHooks
import kotlin.math.max

/**
 * Incremental FTS4 indexer (`ext_epg_fts`, ReSeq GPL-3.0 pattern, P7) that indexes EPG titles in
 * delta batches without executing full FTS4 `rebuild`, while stripping boilerplate placeholders
 * (acceptance filter targeting ~55%+ noise reduction where applicable).
 */
class IncrementalEpgFtsIndexer(
    private val dbProvider: () -> OwnTVDatabase?,
) {
    data class IndexDeltaResult(
        val sourceId: Long,
        val addedRows: Int,
        val skippedPlaceholders: Int,
        val elapsedMs: Long,
    )

    suspend fun indexDeltaForSource(sourceId: Long): IndexDeltaResult {
        val db = dbProvider() ?: return IndexDeltaResult(sourceId, 0, 0, 0L)
        val start = System.currentTimeMillis()
        var prevMaxId = 0L
        db.useReaderConnection { conn ->
            conn.usePrepared("SELECT max_programme_id FROM ext_epg_fts_state WHERE source_id = ?") { stmt ->
                stmt.bindLong(1, sourceId)
                if (stmt.step()) prevMaxId = stmt.getLong(0)
            }
        }

        val batch = ArrayList<EpgProgrammeEntity>(1000)
        var maxSeenId = prevMaxId
        var added = 0
        var skipped = 0

        db.useReaderConnection { conn ->
            conn.usePrepared(
                """
                SELECT id, sourceId, epgChannelId, startMs, stopMs, title
                FROM epg_programmes
                WHERE sourceId = ? AND id > ?
                ORDER BY id ASC
                """.trimIndent(),
            ) { stmt ->
                stmt.bindLong(1, sourceId)
                stmt.bindLong(2, prevMaxId)
                while (stmt.step()) {
                    val id = stmt.getLong(0)
                    maxSeenId = max(maxSeenId, id)
                    val title = stmt.getText(5)
                    if (!isAcceptableTitle(title)) {
                        skipped++
                        continue
                    }
                    batch.add(
                        EpgProgrammeEntity(
                            id = id,
                            sourceId = stmt.getLong(1),
                            epgChannelId = stmt.getText(2),
                            startMs = stmt.getLong(3),
                            stopMs = stmt.getLong(4),
                            title = title,
                        ),
                    )
                }
            }
        }

        if (batch.isNotEmpty() || skipped > 0) {
            db.useWriterConnection { conn ->
                conn.immediateTransaction {
                    usePrepared(
                        """
                        INSERT INTO ext_epg_fts(programme_id, source_id, epg_channel_id, start_ms, stop_ms, title)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """.trimIndent(),
                    ) { ins ->
                        batch.forEach { p ->
                            ins.bindLong(1, p.id)
                            ins.bindLong(2, p.sourceId)
                            ins.bindText(3, p.epgChannelId)
                            ins.bindLong(4, p.startMs)
                            ins.bindLong(5, p.stopMs)
                            ins.bindText(6, p.title)
                            ins.step()
                            ins.reset()
                            added++
                        }
                    }
                    usePrepared(
                        """
                        INSERT INTO ext_epg_fts_state(source_id, last_synced_ms, max_programme_id, indexed_rows, filtered_placeholders)
                        VALUES (?, ?, ?, ?, ?)
                        ON CONFLICT(source_id) DO UPDATE SET
                            last_synced_ms = excluded.last_synced_ms,
                            max_programme_id = excluded.max_programme_id,
                            indexed_rows = indexed_rows + excluded.indexed_rows,
                            filtered_placeholders = filtered_placeholders + excluded.filtered_placeholders
                        """.trimIndent(),
                    ) { st ->
                        st.bindLong(1, sourceId)
                        st.bindLong(2, System.currentTimeMillis())
                        st.bindLong(3, maxSeenId)
                        st.bindLong(4, added.toLong())
                        st.bindLong(5, skipped.toLong())
                        st.step()
                    }
                }
            }
        }
        return IndexDeltaResult(sourceId, added, skipped, System.currentTimeMillis() - start)
    }

    suspend fun deleteProgrammesFromFts(programmeIds: List<Long>): Int {
        val db = dbProvider() ?: return 0
        if (programmeIds.isEmpty()) return 0
        var removed = 0
        db.useWriterConnection { conn ->
            conn.immediateTransaction {
                usePrepared("DELETE FROM ext_epg_fts WHERE programme_id = ?") { stmt ->
                    programmeIds.forEach { pid ->
                        stmt.bindLong(1, pid)
                        stmt.step()
                        stmt.reset()
                        removed++
                    }
                }
            }
        }
        return removed
    }

    suspend fun search(query: String, fromMs: Long, toMs: Long, limit: Int): List<EpgProgrammeEntity>? {
        val db = dbProvider() ?: return null
        val matchExpr = toFtsMatchQuery(query) ?: return emptyList()
        val hasIndexed = db.useReaderConnection { conn ->
            conn.usePrepared("SELECT EXISTS(SELECT 1 FROM ext_epg_fts LIMIT 1)") {
                it.step() && it.getLong(0) == 1L
            }
        }
        if (!hasIndexed) return null // fallback gracefully to Room epgDao until first delta runs

        val fetchLimit = (limit * 4).coerceAtMost(200)
        val results = ArrayList<EpgProgrammeEntity>(fetchLimit)
        db.useReaderConnection { conn ->
            conn.usePrepared(
                """
                SELECT programme_id, source_id, epg_channel_id, start_ms, stop_ms, title
                FROM ext_epg_fts
                WHERE title MATCH ? AND stop_ms > ? AND start_ms < ?
                LIMIT ?
                """.trimIndent(),
            ) { stmt ->
                stmt.bindText(1, matchExpr)
                stmt.bindLong(2, fromMs)
                stmt.bindLong(3, toMs)
                stmt.bindLong(4, fetchLimit.toLong())
                while (stmt.step()) {
                    results.add(
                        EpgProgrammeEntity(
                            id = stmt.getLong(0),
                            sourceId = stmt.getLong(1),
                            epgChannelId = stmt.getText(2),
                            startMs = stmt.getLong(3),
                            stopMs = stmt.getLong(4),
                            title = stmt.getText(5),
                        ),
                    )
                }
            }
        }
        results.sortBy { it.startMs }
        return if (results.size > limit) results.subList(0, limit) else results
    }

    companion object {
        private val PLACEHOLDERS = setOf(
            "no program guide available",
            "no programme guide available",
            "no information",
            "no information available",
            "brak danych",
            "brak programu",
            "brak informacji",
            "to be announced",
            "tba",
            "off air",
            "no data",
            "-",
            "n/a",
        )

        fun isAcceptableTitle(title: String?): Boolean {
            val clean = title?.trim() ?: return false
            if (clean.length < 2) return false
            return clean.lowercase() !in PLACEHOLDERS
        }

        fun toFtsMatchQuery(rawQuery: String): String? {
            val tokens = rawQuery.trim()
                .split(Regex("""\s+"""))
                .map { token -> token.replace(Regex("""[^\p{L}\p{N}]"""), "") }
                .filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return null
            return tokens.joinToString(" ") { "$it*" }
        }
    }
}
