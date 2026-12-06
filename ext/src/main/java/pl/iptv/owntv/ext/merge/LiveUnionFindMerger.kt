package pl.iptv.owntv.ext.merge

import androidx.room.execSQL
import androidx.room.immediateTransaction
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import tv.own.owntv.core.database.OwnTVDatabase
import java.text.Normalizer

/**
 * High-speed Live channel deduplication and logical grouping (P5) using primitive [IntArray]
 * Union-Find (zero boxed per-channel collections in RAM) + ProviderTags/ChannelVersionRules/
 * NuvioPlusIPTV normalization + `epg.ovh` aliases + `ext_failover_groups`.
 */
class LiveUnionFindMerger(
    private val dbProvider: () -> OwnTVDatabase?,
) {
    data class LiveCandidate(
        val id: Long,
        val sourceId: Long,
        val name: String,
        val epgChannelId: String?,
        val streamUrl: String,
        val catchup: Boolean,
        val catchupDays: Int,
    )

    data class LiveMergeStats(
        val inputChannels: Int,
        val mergedGroups: Int,
        val failoverGroups: Int,
        val elapsedMs: Long,
    )

    class PrimitiveUnionFind(size: Int) {
        private val parent = IntArray(size) { it }
        private val rank = ByteArray(size)

        fun find(x: Int): Int {
            var cur = x
            while (parent[cur] != cur) {
                parent[cur] = parent[parent[cur]] // path halving
                cur = parent[cur]
            }
            return cur
        }

        fun union(a: Int, b: Int) {
            var ra = find(a)
            var rb = find(b)
            if (ra == rb) return
            if (rank[ra] < rank[rb]) {
                val tmp = ra; ra = rb; rb = tmp
            }
            parent[rb] = ra
            if (rank[ra] == rank[rb]) rank[ra] = (rank[ra] + 1).toByte()
        }
    }

    private class PendingGroup(
        val gid: Long,
        val key: String,
        val primary: LiveCandidate,
        val memberCount: Int,
        val memberIndices: IntArray,
    )

    suspend fun rebuildGroups(): LiveMergeStats {
        val db = dbProvider() ?: return LiveMergeStats(0, 0, 0, 0L)
        val start = System.currentTimeMillis()
        val aliases = loadAliases(db)
        val candidates = ArrayList<LiveCandidate>(1024)
        db.useReaderConnection { conn ->
            conn.usePrepared(
                "SELECT id, sourceId, name, epgChannelId, streamUrl, catchup, catchupDays FROM channels",
            ) { stmt ->
                while (stmt.step()) {
                    candidates.add(
                        LiveCandidate(
                            id = stmt.getLong(0),
                            sourceId = stmt.getLong(1),
                            name = stmt.getText(2),
                            epgChannelId = if (stmt.isNull(3)) null else stmt.getText(3),
                            streamUrl = stmt.getText(4),
                            catchup = stmt.getLong(5) != 0L,
                            catchupDays = stmt.getLong(6).toInt(),
                        ),
                    )
                }
            }
        }
        val n = candidates.size
        if (n == 0) return LiveMergeStats(0, 0, 0, System.currentTimeMillis() - start)

        val keys = Array(n) { i -> normalizeLiveKey(candidates[i].name, aliases) }
        val scores = IntArray(n) { i ->
            val c = candidates[i]
            computeQualityScore(c.name, c.streamUrl, c.catchup, c.catchupDays)
        }
        val order = IntArray(n) { it }.sortedArrayWith(compareBy { keys[it] })
        val uf = PrimitiveUnionFind(n)

        var idx = 0
        while (idx < n) {
            val baseIdx = order[idx]
            val key = keys[baseIdx]
            var next = idx + 1
            while (next < n && keys[order[next]] == key) {
                if (key.length >= 2) {
                    uf.union(baseIdx, order[next])
                }
                next++
            }
            idx = next
        }

        val groups = ArrayList<PendingGroup>(1024)
        var groupIdCounter = 1L
        var i = 0
        while (i < n) {
            val key = keys[order[i]]
            var j = i + 1
            while (j < n && uf.find(order[j]) == uf.find(order[i])) {
                j++
            }
            val count = j - i
            if (count > 1 && key.isNotBlank()) {
                val slice = IntArray(count) { offset -> order[i + offset] }
                    .sortedArrayWith(compareByDescending { scores[it] })
                val gid = groupIdCounter++
                groups.add(PendingGroup(gid, key, candidates[slice[0]], count, slice))
            }
            i = j
        }

        val now = System.currentTimeMillis()
        db.useWriterConnection { conn ->
            conn.immediateTransaction {
                execSQL("DELETE FROM ext_group WHERE media_type = 'LIVE'")
                execSQL("DELETE FROM ext_member WHERE media_type = 'LIVE'")
                execSQL("DELETE FROM ext_failover_groups")
                execSQL("DELETE FROM ext_failover_group_channels")

                usePrepared(
                    """
                    INSERT OR REPLACE INTO ext_group(group_id, media_type, norm_key, display_title, primary_item_id, member_count, updated_at)
                    VALUES (?, 'LIVE', ?, ?, ?, ?, ?)
                    """.trimIndent(),
                ) { insGroup ->
                    groups.forEach { g ->
                        insGroup.bindLong(1, g.gid)
                        insGroup.bindText(2, g.key)
                        insGroup.bindText(3, g.primary.name)
                        insGroup.bindLong(4, g.primary.id)
                        insGroup.bindLong(5, g.memberCount.toLong())
                        insGroup.bindLong(6, now)
                        insGroup.step(); insGroup.reset()
                    }
                }

                usePrepared(
                    "INSERT OR REPLACE INTO ext_failover_groups(group_id, group_name, primary_channel_id, updated_at) VALUES (?, ?, ?, ?)",
                ) { insFoGroup ->
                    groups.forEach { g ->
                        insFoGroup.bindLong(1, g.gid)
                        insFoGroup.bindText(2, g.primary.name)
                        insFoGroup.bindLong(3, g.primary.id)
                        insFoGroup.bindLong(4, now)
                        insFoGroup.step(); insFoGroup.reset()
                    }
                }

                usePrepared(
                    """
                    INSERT OR REPLACE INTO ext_member(media_type, item_id, group_id, source_id, quality_score, has_catchup, is_hlsgd)
                    VALUES ('LIVE', ?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                ) { insMember ->
                    groups.forEach { g ->
                        g.memberIndices.forEach { ci ->
                            val c = candidates[ci]
                            val hlsgd = if (isHlsGd(c.streamUrl)) 1L else 0L
                            val catchupFlag = if (c.catchup || c.catchupDays > 0) 1L else 0L
                            insMember.bindLong(1, c.id)
                            insMember.bindLong(2, g.gid)
                            insMember.bindLong(3, c.sourceId)
                            insMember.bindLong(4, scores[ci].toLong())
                            insMember.bindLong(5, catchupFlag)
                            insMember.bindLong(6, hlsgd)
                            insMember.step(); insMember.reset()
                        }
                    }
                }

                usePrepared(
                    """
                    INSERT OR REPLACE INTO ext_failover_group_channels(
                        group_id, channel_id, source_id, priority, is_hlsgd, has_catchup, catchup_days, stream_url
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                ) { insFoChan ->
                    groups.forEach { g ->
                        g.memberIndices.forEachIndexed { prio, ci ->
                            val c = candidates[ci]
                            val hlsgd = if (isHlsGd(c.streamUrl)) 1L else 0L
                            val catchupFlag = if (c.catchup || c.catchupDays > 0) 1L else 0L
                            insFoChan.bindLong(1, g.gid)
                            insFoChan.bindLong(2, c.id)
                            insFoChan.bindLong(3, c.sourceId)
                            insFoChan.bindLong(4, prio.toLong())
                            insFoChan.bindLong(5, hlsgd)
                            insFoChan.bindLong(6, catchupFlag)
                            insFoChan.bindLong(7, c.catchupDays.toLong())
                            insFoChan.bindText(8, c.streamUrl)
                            insFoChan.step(); insFoChan.reset()
                        }
                    }
                }
            }
        }
        return LiveMergeStats(n, groups.size, groups.size, System.currentTimeMillis() - start)
    }

    private suspend fun loadAliases(db: OwnTVDatabase): Map<String, String> {
        val map = HashMap<String, String>(64)
        runCatching {
            db.useReaderConnection { conn ->
                conn.usePrepared("SELECT alias_key, target_key FROM ext_alias") { stmt ->
                    while (stmt.step()) {
                        map[stmt.getText(0)] = stmt.getText(1)
                    }
                }
            }
        }
        return map
    }

    companion object {
        private val PROVIDER_HEAD_RX = Regex(
            """^\s*(?:(?:DINO|DREAM|STRONG|TREX|CLOUD|FLIXNEST|PLUS|GOLD|MEGA|ULTRA|VIP|PL|UK|US|DE|FR|EU|INT)(?:[\s\-–]+(?:IPTV|4K|8K|UHD|FHD|HD|VIP|RAW|PRO|PLUS|TV|PL))*\s*[:|·•]+\s*|[\p{L}\p{N}+._\-\s]{2,28}?[:|·•\-–]\s*(?=\|?[A-Za-z]{2,3}\s*[:|\-\]]))""",
            RegexOption.IGNORE_CASE,
        )
        private val COUNTRY_PREFIX_RX = Regex("""^(?:[\[|(]?(?:PL|UK|US|DE|FR|ES|IT|NL|VIP|EU|INT)(?:[\s\-]+(?:VIP|RAW|4K|FHD|HD))?[\]|)]?\s*[:|\-/·•]?\s*)+""", RegexOption.IGNORE_CASE)
        private val QUALITY_TAG_RX = Regex("""\b(?:4K|8K|UHD|FHD|Full\s*HD|HD|SD|HQ|LQ|HEVC|H\.?265|H\.?264|50FPS|60FPS|25FPS|RAW|VIP|BACKUP|BK|MULTI|PL|ENG)\b""", RegexOption.IGNORE_CASE)
        private val BRACKET_TAG_RX = Regex("""[\[(](?:4K|8K|UHD|FHD|HD|SD|HEVC|VIP|BACKUP|LOW|50FPS|H265|PL)[\])]""", RegexOption.IGNORE_CASE)
        private val PLUS_SHIFT_RX = Regex("""(\s*\+\s*[12])\b""")
        private val NON_ALNUM_RX = Regex("""[^\p{L}\p{N}+]+""")

        private fun stripPrefix(rawName: String): String {
            var s = rawName.trim()
            repeat(4) {
                val prev = s
                s = PROVIDER_HEAD_RX.replace(s, "")
                s = COUNTRY_PREFIX_RX.replace(s, "")
                s = s.trimStart(' ', '|', ':', '-', '–', '·', '•', '/')
                if (s == prev || s.isEmpty()) return@repeat
            }
            return s
        }

        fun normalizeLiveKey(rawName: String, aliases: Map<String, String> = emptyMap()): String {
            val plusShift = PLUS_SHIFT_RX.find(rawName)?.groupValues?.getOrNull(1)?.replace(" ", "") ?: ""
            var s = stripPrefix(rawName)
            s = BRACKET_TAG_RX.replace(s, " ")
            s = QUALITY_TAG_RX.replace(s, " ")
            s = Normalizer.normalize(s, Normalizer.Form.NFKD)
                .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
            s = s.lowercase()
                .replace("+", "plus")
            s = NON_ALNUM_RX.replace(s, "")
            val full = if (plusShift.isNotEmpty() && !s.endsWith(plusShift.replace("+", "plus"))) {
                s + plusShift
            } else {
                s
            }
            return aliases[full] ?: full
        }

        fun computeQualityScore(name: String, streamUrl: String, catchup: Boolean, catchupDays: Int): Int {
            var score = 0
            val upper = stripPrefix(name).uppercase()
            score += when {
                "4K" in upper || "UHD" in upper || "2160" in upper -> 4000
                "FHD" in upper || "FULL HD" in upper || "1080" in upper || "RAW" in upper -> 3000
                "HD" in upper || "720" in upper -> 2000
                "SD" in upper || "LOW" in upper -> 1000
                else -> 1500
            }
            if ("HEVC" in upper || "H265" in upper || "H.265" in upper) score += 25
            if ("50FPS" in upper || "60FPS" in upper) score += 30
            if ("BACKUP" in upper || "LOW" in upper) score -= 500
            if (catchup || catchupDays > 0) score += 40
            if (isHlsGd(streamUrl)) score += 60
            return score
        }

        fun isHlsGd(streamUrl: String): Boolean =
            streamUrl.contains("hls.gd", ignoreCase = true) || streamUrl.contains("/hlsgd/", ignoreCase = true)

        private fun IntArray.sortedArrayWith(comp: Comparator<Int>): IntArray {
            val boxed = this.toTypedArray()
            java.util.Arrays.sort(boxed, comp)
            val out = IntArray(boxed.size)
            for (i in boxed.indices) out[i] = boxed[i]
            return out
        }
    }
}
