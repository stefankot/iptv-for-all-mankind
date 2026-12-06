package pl.iptv.owntv.ext.merge

import androidx.room.execSQL
import androidx.room.immediateTransaction
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import tv.own.owntv.core.database.OwnTVDatabase
import java.text.Normalizer

/**
 * Low-heap streaming SQLite VOD dedup/merge (P5).
 * Streams rows ordered inside SQLite without keeping singleton rows or full `Row` string arrays
 * on the Java heap, discarding per-row strings as soon as each group boundary passes.
 */
class VodSqlStreamMerger(
    private val dbProvider: () -> OwnTVDatabase?,
) {
    data class VodMergeStats(
        val mediaType: String,
        val scannedRows: Int,
        val mergedGroups: Int,
        val elapsedMs: Long,
    )

    private data class Row(
        val id: Long,
        val sourceId: Long,
        val name: String,
        val sig: String,
        val year: Int?,
        val score: Int,
    )

    private class CompactVodGroup(
        val gid: Long,
        val key: String,
        val anchorId: Long,
        val anchorName: String,
        val memberIds: LongArray,
        val memberSourceIds: LongArray,
        val memberScores: IntArray,
    )

    suspend fun rebuildVodGroups(): Pair<VodMergeStats, VodMergeStats> {
        val movies = mergeTable(table = "movies", mediaType = "MOVIE")
        val series = mergeTable(table = "series", mediaType = "SERIES")
        return movies to series
    }

    private suspend fun mergeTable(table: String, mediaType: String): VodMergeStats {
        val db = dbProvider() ?: return VodMergeStats(mediaType, 0, 0, 0L)
        val start = System.currentTimeMillis()
        val now = start
        var scanned = 0

        val baseGid = if (mediaType == "MOVIE") 1_000_000L else 2_000_000L
        var groupOffset = 1L
        val groups = ArrayList<CompactVodGroup>(4096)
        val currentBucket = ArrayList<Row>(8)
        var currentAnchor: Row? = null

        fun finalizeBucket() {
            val size = currentBucket.size
            if (size > 1) {
                val anchor = currentBucket.maxBy { it.score }
                val gid = baseGid + groupOffset++
                val key = "${anchor.sig}:${anchor.year ?: 0}"
                val ids = LongArray(size)
                val sids = LongArray(size)
                val scores = IntArray(size)
                for (k in 0 until size) {
                    val m = currentBucket[k]
                    ids[k] = m.id
                    sids[k] = m.sourceId
                    scores[k] = m.score
                }
                groups.add(CompactVodGroup(gid, key, anchor.id, anchor.name, ids, sids, scores))
            }
            currentBucket.clear()
            currentAnchor = null
        }

        db.useReaderConnection { conn ->
            val sql = """
                SELECT id, sourceId, name, titleSignature, COALESCE(parsedYear, year), qualityRank
                FROM `$table`
                ORDER BY COALESCE(NULLIF(titleSignature, ''), nameKey) ASC, COALESCE(parsedYear, year, 0) ASC, qualityRank DESC, id ASC
            """.trimIndent()
            conn.usePrepared(sql) { stmt ->
                while (stmt.step()) {
                    val id = stmt.getLong(0)
                    val sourceId = stmt.getLong(1)
                    val name = stmt.getText(2)
                    val rawSig = stmt.getText(3)
                    val year = if (stmt.isNull(4)) null else stmt.getLong(4).toInt().takeIf { it > 1880 }
                    val qRank = stmt.getLong(5).toInt()
                    val sig = normalizeVodSignature(if (rawSig.isNotBlank()) rawSig else name)
                    val row = Row(id, sourceId, name, sig, year, qRank)
                    scanned++

                    val anchor = currentAnchor
                    if (anchor != null && canMergeVod(anchor.sig, anchor.year, row.sig, row.year)) {
                        currentBucket.add(row)
                    } else {
                        finalizeBucket()
                        currentAnchor = row
                        currentBucket.add(row)
                    }
                }
            }
        }
        finalizeBucket()

        db.useWriterConnection { conn ->
            conn.immediateTransaction {
                execSQL("DELETE FROM ext_group WHERE media_type = '$mediaType'")
                execSQL("DELETE FROM ext_member WHERE media_type = '$mediaType'")

                usePrepared(
                    """
                    INSERT OR REPLACE INTO ext_group(group_id, media_type, norm_key, display_title, primary_item_id, member_count, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                ) { insGroup ->
                    groups.forEach { g ->
                        insGroup.bindLong(1, g.gid)
                        insGroup.bindText(2, mediaType)
                        insGroup.bindText(3, g.key)
                        insGroup.bindText(4, g.anchorName)
                        insGroup.bindLong(5, g.anchorId)
                        insGroup.bindLong(6, g.memberIds.size.toLong())
                        insGroup.bindLong(7, now)
                        insGroup.step(); insGroup.reset()
                    }
                }

                usePrepared(
                    """
                    INSERT OR REPLACE INTO ext_member(media_type, item_id, group_id, source_id, quality_score, has_catchup, is_hlsgd)
                    VALUES (?, ?, ?, ?, ?, 0, 0)
                    """.trimIndent(),
                ) { insMember ->
                    groups.forEach { g ->
                        val ids = g.memberIds
                        val sids = g.memberSourceIds
                        val sc = g.memberScores
                        for (k in ids.indices) {
                            insMember.bindText(1, mediaType)
                            insMember.bindLong(2, ids[k])
                            insMember.bindLong(3, g.gid)
                            insMember.bindLong(4, sids[k])
                            insMember.bindLong(5, sc[k].toLong())
                            insMember.step(); insMember.reset()
                        }
                    }
                }
            }
        }
        return VodMergeStats(mediaType, scanned, groups.size, System.currentTimeMillis() - start)
    }

    companion object {
        private val PREFIX_TAG_RX = Regex("""^(?:[A-Z]{2,3}\s*[-:|]\s*)+""")
        private val YEAR_PAREN_RX = Regex("""\(\d{4}\)|\b(?:19\d{2}|20\d{2})\b""")
        private val NOISE_RX = Regex("""\b(?:4K|UHD|FHD|HD|SD|MULTI|SUB|PL|ENG|DUB|LEKTOR)\b""", RegexOption.IGNORE_CASE)
        private val ALNUM_RX = Regex("""[^\p{L}\p{N}]+""")

        fun normalizeVodSignature(title: String): String {
            var s = PREFIX_TAG_RX.replace(title.trim(), "")
            s = YEAR_PAREN_RX.replace(s, " ")
            s = NOISE_RX.replace(s, " ")
            s = Normalizer.normalize(s, Normalizer.Form.NFKD)
                .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
            return ALNUM_RX.replace(s.lowercase(), "")
        }

        fun canMergeVod(sigA: String, yearA: Int?, sigB: String, yearB: Int?): Boolean {
            if (sigA != sigB) return false
            if (sigA.length < 4) return false
            if (yearA == null && yearB == null && sigA.length < 7) return false
            if (yearA != null && yearB != null && yearA != yearB) return false
            return true
        }
    }
}
