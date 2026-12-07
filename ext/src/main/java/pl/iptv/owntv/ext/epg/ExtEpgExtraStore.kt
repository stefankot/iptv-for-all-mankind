package pl.iptv.owntv.ext.epg

import android.util.LruCache
import androidx.room.immediateTransaction
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import tv.own.owntv.core.database.OwnTVDatabase
import tv.own.owntv.core.ext.ExtHooks

/**
 * Bezpieczne dla Room v57 przechowywanie i odczyt rozszerzonych metadanych EPG.OVH
 * (`<icon>`, `<star-rating>`, `<country>`, `<credits>`, `<sub-title>`) w tabeli `ext_epg_extra`
 * z podrecznym buforem LRU w pamieci.
 */
class ExtEpgExtraStore(
    private val dbProvider: () -> OwnTVDatabase?,
) {
    private val cache = LruCache<String, ExtHooks.EpgExtraRecord>(4096)

    suspend fun hasForSource(sourceId: Long): Boolean {
        val db = dbProvider() ?: return true
        return runCatching {
            db.useReaderConnection { conn ->
                conn.usePrepared("SELECT EXISTS(SELECT 1 FROM ext_epg_extra WHERE source_id = ? LIMIT 1)") { stmt ->
                    stmt.bindLong(1, sourceId)
                    stmt.step() && stmt.getLong(0) == 1L
                }
            }
        }.getOrDefault(false)
    }

    suspend fun store(records: List<ExtHooks.EpgExtraRecord>) {
        if (records.isEmpty()) return
        val db = dbProvider() ?: return
        records.forEach { r -> cache.put(keyOf(r.sourceId, r.epgChannelId, r.startMs), r) }
        runCatching {
            db.useWriterConnection { conn ->
                conn.immediateTransaction {
                    usePrepared(
                        """
                        INSERT OR REPLACE INTO ext_epg_extra(
                            source_id, epg_channel_id, start_ms, icon_url, star_rating, country, directors, actors, sub_title
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """.trimIndent(),
                    ) { stmt ->
                        for (r in records) {
                            stmt.bindLong(1, r.sourceId)
                            stmt.bindText(2, r.epgChannelId)
                            stmt.bindLong(3, r.startMs)
                            bindNullableText(stmt, 4, r.iconUrl)
                            bindNullableText(stmt, 5, r.starRating)
                            bindNullableText(stmt, 6, r.country)
                            bindNullableText(stmt, 7, r.directors)
                            bindNullableText(stmt, 8, r.actors)
                            bindNullableText(stmt, 9, r.subTitle)
                            stmt.step()
                            stmt.reset()
                        }
                    }
                }
            }
        }
    }

    suspend fun load(pairs: List<Triple<Long, String, Long>>): Map<String, ExtHooks.EpgExtraRecord> {
        if (pairs.isEmpty()) return emptyMap()
        val out = HashMap<String, ExtHooks.EpgExtraRecord>(pairs.size)
        val missingByChannel = LinkedHashMap<String, MutableList<Pair<Long, Long>>>()
        for ((sid, chId, startMs) in pairs) {
            val k = keyOf(sid, chId, startMs)
            val cached = cache.get(k)
            if (cached != null) {
                out[k] = cached
            } else {
                missingByChannel.getOrPut(chId) { ArrayList() }.add(sid to startMs)
            }
        }
        if (missingByChannel.isEmpty()) return out
        val db = dbProvider() ?: return out
        runCatching {
            db.useReaderConnection { conn ->
                for ((chId, items) in missingByChannel) {
                    items.chunked(200).forEach { chunk ->
                        val minStart = chunk.minOf { it.second }
                        val maxStart = chunk.maxOf { it.second }
                        val wanted = chunk.mapTo(HashSet(chunk.size)) { it }
                        conn.usePrepared(
                            """
                            SELECT source_id, epg_channel_id, start_ms, icon_url, star_rating, country, directors, actors, sub_title
                            FROM ext_epg_extra
                            WHERE epg_channel_id = ? AND start_ms BETWEEN ? AND ?
                            """.trimIndent(),
                        ) { stmt ->
                            stmt.bindText(1, chId)
                            stmt.bindLong(2, minStart)
                            stmt.bindLong(3, maxStart)
                            while (stmt.step()) {
                                val sid = stmt.getLong(0)
                                val st = stmt.getLong(2)
                                if ((sid to st) in wanted) {
                                    val rec = ExtHooks.EpgExtraRecord(
                                        sourceId = sid,
                                        epgChannelId = stmt.getText(1),
                                        startMs = st,
                                        iconUrl = if (stmt.isNull(3)) null else stmt.getText(3),
                                        starRating = if (stmt.isNull(4)) null else stmt.getText(4),
                                        country = if (stmt.isNull(5)) null else stmt.getText(5),
                                        directors = if (stmt.isNull(6)) null else stmt.getText(6),
                                        actors = if (stmt.isNull(7)) null else stmt.getText(7),
                                        subTitle = if (stmt.isNull(8)) null else stmt.getText(8),
                                    )
                                    val key = keyOf(sid, rec.epgChannelId, st)
                                    cache.put(key, rec)
                                    out[key] = rec
                                }
                            }
                        }
                    }
                }
            }
        }
        return out
    }

    suspend fun clearSource(sourceId: Long) {
        val db = dbProvider() ?: return
        cache.evictAll()
        runCatching {
            db.useWriterConnection { conn ->
                conn.usePrepared("DELETE FROM ext_epg_extra WHERE source_id = ?") { stmt ->
                    stmt.bindLong(1, sourceId)
                    stmt.step()
                }
            }
        }
    }

    private fun bindNullableText(stmt: androidx.sqlite.SQLiteStatement, index: Int, value: String?) {
        if (value == null) stmt.bindNull(index) else stmt.bindText(index, value)
    }

    companion object {
        fun keyOf(sourceId: Long, epgChannelId: String, startMs: Long): String =
            "$sourceId|$epgChannelId|$startMs"
    }
}
