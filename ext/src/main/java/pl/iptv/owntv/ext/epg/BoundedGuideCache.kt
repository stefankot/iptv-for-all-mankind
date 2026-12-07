package pl.iptv.owntv.ext.epg

import android.content.ComponentCallbacks2
import android.util.LruCache
import androidx.room.useReaderConnection
import pl.iptv.owntv.ext.memory.PhysicalMemoryRegulator
import tv.own.owntv.core.database.OwnTVDatabase
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.ext.ExtHooks

/**
 * Bounded EPG row cache (`<= 8 MiB` on low/mid RAM TV boxes, P4, NuvioPlusIPTV GPL-3.0 pattern) +
 * `+1` / `+2` hour channel schedule borrowing (ultra-tv MIT pattern) when a timeshifted channel lacks
 * its own XMLTV rows.
 */
class BoundedGuideCache(
    private val memoryRegulator: PhysicalMemoryRegulator,
    private val dbProvider: () -> OwnTVDatabase?,
    private val ftsIndexer: IncrementalEpgFtsIndexer,
    private val extraStore: ExtEpgExtraStore = ExtEpgExtraStore(dbProvider),
) : ExtHooks.EpgExtHook {

    private data class Key(
        val channelId: Long,
        val epgKey: String?,
        val bucketFrom: Long,
        val bucketTo: Long,
        val withText: Boolean,
    )

    private val maxBytes: Int = memoryRegulator.snapshot().guideCacheBytes.toInt().coerceAtMost(8 * 1024 * 1024)

    private val cache = object : LruCache<Key, List<EpgProgrammeEntity>>(maxBytes) {
        override fun sizeOf(key: Key, value: List<EpgProgrammeEntity>): Int {
            var bytes = 96
            for (i in value.indices) {
                val p = value[i]
                bytes += 80 + (p.title.length * 2) + ((p.description?.length ?: 0) * 2)
            }
            return bytes.coerceAtLeast(64)
        }
    }

    override fun acceptProgrammeTitle(title: String): Boolean =
        IncrementalEpgFtsIndexer.isAcceptableTitle(title)

    override fun filterDescription(storeId: Long, description: String?): String? {
        if (description.isNullOrBlank()) return null
        return if (description.length > 2_000) description.take(2_000) else description
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            invalidateAll()
        }
    }

    override suspend fun onEpgSynced(epgSourceId: Long) {
        invalidateAll()
        ftsIndexer.indexDeltaForSource(epgSourceId)
    }

    override suspend fun hasExtrasForSource(sourceId: Long): Boolean =
        extraStore.hasForSource(sourceId)

    override suspend fun storeProgrammeExtras(records: List<ExtHooks.EpgExtraRecord>) =
        extraStore.store(records)

    override suspend fun loadProgrammeExtras(
        pairs: List<Triple<Long, String, Long>>,
    ): Map<String, ExtHooks.EpgExtraRecord> =
        extraStore.load(pairs)

    override suspend fun clearSourceExtras(sourceId: Long) =
        extraStore.clearSource(sourceId)

    override suspend fun searchEpgFts(query: String, fromMs: Long, toMs: Long, limit: Int): List<EpgProgrammeEntity>? =
        ftsIndexer.search(query, fromMs, toMs, limit)

    override suspend fun cachedGuideRow(
        channel: ChannelEntity,
        epgKey: String?,
        from: Long,
        to: Long,
        withText: Boolean,
        loader: suspend () -> List<EpgProgrammeEntity>,
    ): List<EpgProgrammeEntity> {
        // Bucket timestamps to 5-minute grid windows for high cache hit ratio while scrolling EPG.
        val bucketFrom = (from / 300_000L) * 300_000L
        val bucketTo = ((to + 299_999L) / 300_000L) * 300_000L
        val key = Key(channel.id, epgKey, bucketFrom, bucketTo, withText)
        cache.get(key)?.let { cached ->
            return cached.filter { it.stopMs > from && it.startMs < to }
        }
        var loaded = loader()
        if (loaded.isEmpty()) {
            loaded = borrowPlusShiftProgrammes(channel, from, to)
        }
        if (loaded.isNotEmpty()) {
            cache.put(key, loaded)
        }
        return loaded.filter { it.stopMs > from && it.startMs < to }
    }

    suspend fun borrowPlusShiftProgrammes(
        channel: ChannelEntity,
        from: Long,
        to: Long,
    ): List<EpgProgrammeEntity> {
        val shiftHours = extractPlusShiftHours(channel.name) ?: return emptyList()
        val shiftMs = shiftHours * 3_600_000L
        val db = dbProvider() ?: return emptyList()
        val baseKeyCandidate = channel.name.replace(PLUS_RX, "").trim().lowercase()
        val baseEpgKey = channel.epgChannelId?.replace(Regex("""\+[12]"""), "")?.trim()?.lowercase()
        val out = ArrayList<EpgProgrammeEntity>()
        db.useReaderConnection { conn ->
            val lookupKey = baseEpgKey?.takeIf { it.isNotBlank() } ?: conn.usePrepared(
                "SELECT epgChannelId FROM channels WHERE LOWER(name) = ? AND epgChannelId IS NOT NULL LIMIT 1",
            ) { s ->
                s.bindText(1, baseKeyCandidate)
                if (s.step()) s.getText(0).lowercase() else null
            } ?: return@useReaderConnection

            conn.usePrepared(
                """
                SELECT id, sourceId, epgChannelId, startMs, stopMs, title, description,
                       categories, year, rating, lengthMin, episode
                FROM epg_programmes
                WHERE epgChannelId = ? AND stopMs > ? AND startMs < ?
                ORDER BY startMs ASC
                LIMIT 100
                """.trimIndent(),
            ) { stmt ->
                stmt.bindText(1, lookupKey)
                stmt.bindLong(2, from - shiftMs)
                stmt.bindLong(3, to - shiftMs)
                while (stmt.step()) {
                    out.add(
                        EpgProgrammeEntity(
                            id = stmt.getLong(0),
                            sourceId = stmt.getLong(1),
                            epgChannelId = stmt.getText(2),
                            startMs = stmt.getLong(3) + shiftMs,
                            stopMs = stmt.getLong(4) + shiftMs,
                            title = stmt.getText(5),
                            description = if (stmt.isNull(6)) null else stmt.getText(6),
                            categories = if (stmt.isNull(7)) null else stmt.getText(7),
                            year = if (stmt.isNull(8)) null else stmt.getLong(8).toInt(),
                            rating = if (stmt.isNull(9)) null else stmt.getText(9),
                            lengthMin = if (stmt.isNull(10)) null else stmt.getLong(10).toInt(),
                            episode = if (stmt.isNull(11)) null else stmt.getText(11),
                        ),
                    )
                }
            }
        }
        return out
    }

    fun invalidateAll() {
        cache.evictAll()
    }

    fun currentCacheBytes(): Int = cache.size()

    companion object {
        private val PLUS_RX = Regex("""\s*\+\s*([12])\b""")

        fun extractPlusShiftHours(channelName: String): Int? =
            PLUS_RX.find(channelName)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }
}
