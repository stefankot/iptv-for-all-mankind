package pl.iptv.owntv.ext.paging

import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.room.useReaderConnection
import tv.own.owntv.core.database.OwnTVDatabase
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.ext.ExtHooks
import java.util.concurrent.ConcurrentHashMap

/**
 * Keyset-based PagingSource `(sort_key, id)` (P1, strix Apache-2.0 pattern), eliminating SQL
 * `OFFSET` linear scans across 50k–200k catalogs, with optional Tidy View deduplication and Adult
 * category PIN protection.
 */
data class CatalogKeyset(
    val sortKey: String,
    val id: Long,
)

data class CatalogPageRow(
    val id: Long,
    val sourceId: Long,
    val categoryId: Long?,
    val name: String,
    val nameKey: String,
    val subtitle: String?,
)

class KeysetCatalogPagingSource(
    private val db: OwnTVDatabase,
    private val mediaType: String, // LIVE / MOVIE / SERIES
    private val table: String,     // channels / movies / series
    private val categoryId: Long? = null,
    private val catalogFilter: ExtHooks.CatalogFilterHook = ExtHooks.catalog,
) : PagingSource<CatalogKeyset, CatalogPageRow>() {

    override fun getRefreshKey(state: PagingState<CatalogKeyset, CatalogPageRow>): CatalogKeyset? = null

    override suspend fun load(params: LoadParams<CatalogKeyset>): LoadResult<CatalogKeyset, CatalogPageRow> {
        return try {
            val rows = queryKeysetPage(
                db = db,
                mediaType = mediaType,
                table = table,
                categoryId = categoryId,
                cursor = params.key,
                limit = params.loadSize,
                tidyView = catalogFilter.isTidyViewEnabled(),
                includeAdult = catalogFilter.isAdultUnlocked(),
            )
            val nextKey = if (rows.size < params.loadSize) null else rows.last().let { CatalogKeyset(it.nameKey, it.id) }
            LoadResult.Page(data = rows, prevKey = null, nextKey = nextKey)
        } catch (t: Throwable) {
            LoadResult.Error(t)
        }
    }

    companion object {
        private val ALLOWED_TABLES = setOf("channels", "movies", "series")
        private val ADULT_KEYWORDS = listOf("adult", "xxx", "18+", "erotic", "porn")

        private fun isAdultCategoryName(name: String?): Boolean {
            val lower = name?.lowercase() ?: return false
            return ADULT_KEYWORDS.any { it in lower }
        }

        suspend fun queryKeysetPage(
            db: OwnTVDatabase,
            mediaType: String,
            table: String,
            categoryId: Long?,
            cursor: CatalogKeyset?,
            limit: Int,
            tidyView: Boolean,
            includeAdult: Boolean,
        ): List<CatalogPageRow> {
            require(table in ALLOWED_TABLES) { "Unsupported catalog table: $table" }
            val result = ArrayList<CatalogPageRow>(limit)
            db.useReaderConnection { conn ->
                val sql = buildString {
                    append("SELECT t.id, t.sourceId, t.categoryId, t.name, t.nameKey FROM `")
                    append(table)
                    append("` t ")
                    if (!includeAdult) {
                        append("LEFT JOIN categories c ON c.id = t.categoryId ")
                    }
                    append("WHERE 1=1 ")
                    if (categoryId != null) {
                        append("AND t.categoryId = ? ")
                    }
                    if (!includeAdult) {
                        append("AND (c.name IS NULL OR (LOWER(c.name) NOT LIKE '%xxx%' AND LOWER(c.name) NOT LIKE '%18+%' AND LOWER(c.name) NOT LIKE '%adult%')) ")
                    }
                    if (tidyView) {
                        append(
                            """
                            AND NOT EXISTS (
                                SELECT 1 FROM ext_member em
                                JOIN ext_group eg ON eg.group_id = em.group_id
                                WHERE em.media_type = ? AND em.item_id = t.id AND eg.primary_item_id != t.id
                            ) 
                            """.trimIndent(),
                        )
                    }
                    if (cursor != null) {
                        append("AND (t.nameKey > ? OR (t.nameKey = ? AND t.id > ?)) ")
                    }
                    append("ORDER BY t.nameKey ASC, t.id ASC LIMIT ?")
                }

                conn.usePrepared(sql) { stmt ->
                    var argIdx = 1
                    if (categoryId != null) stmt.bindLong(argIdx++, categoryId)
                    if (tidyView) stmt.bindText(argIdx++, mediaType)
                    if (cursor != null) {
                        stmt.bindText(argIdx++, cursor.sortKey)
                        stmt.bindText(argIdx++, cursor.sortKey)
                        stmt.bindLong(argIdx++, cursor.id)
                    }
                    stmt.bindLong(argIdx, limit.toLong())
                    while (stmt.step()) {
                        result.add(
                            CatalogPageRow(
                                id = stmt.getLong(0),
                                sourceId = stmt.getLong(1),
                                categoryId = if (stmt.isNull(2)) null else stmt.getLong(2),
                                name = stmt.getText(3),
                                nameKey = stmt.getText(4),
                                subtitle = null,
                            ),
                        )
                    }
                }
            }
            return result
        }
    }
}

/**
 * Room-compatible `PagingSource<Int, ChannelEntity>` backed by keyset cursor `(nameKey, id)`
 * with zero SQL `OFFSET`, Tidy View deduplication, and Adult category filtering.
 */
class ExtKeysetChannelPagingSource(
    private val db: OwnTVDatabase,
    private val sourceIds: List<Long>,
    private val categoryId: Long?,
    private val catalogFilter: ExtHooks.CatalogFilterHook = ExtHooks.catalog,
) : PagingSource<Int, ChannelEntity>() {

    private val cursors = ConcurrentHashMap<Int, CatalogKeyset>()

    override fun getRefreshKey(state: PagingState<Int, ChannelEntity>): Int? = null

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, ChannelEntity> {
        val page = params.key ?: 0
        if (page < 0) return LoadResult.Page(emptyList(), prevKey = null, nextKey = null)
        val cursor = if (page == 0) null else cursors[page]
        if (page > 0 && cursor == null) {
            return LoadResult.Page(emptyList(), prevKey = null, nextKey = null)
        }
        return try {
            val tidy = catalogFilter.isTidyViewEnabled()
            val adult = catalogFilter.isAdultUnlocked()
            val idsPlaceholder = sourceIds.joinToString(",")
            val rows = ArrayList<ChannelEntity>(params.loadSize)
            db.useReaderConnection { conn ->
                val sql = buildString {
                    append(
                        """
                        SELECT t.id, t.sourceId, t.categoryId, t.name, t.logoUrl, t.streamUrl,
                               t.epgChannelId, t.number, t.remoteId, t.sortOrder, t.catchup, t.catchupDays,
                               t.catchupSource, t.catchupType, t.httpHeaders, t.drmConfig, t.manifestType,
                               t.directSource, t.contentHash, t.catchupCorrectionMin, t.providerName, t.nameKey
                        FROM channels t
                        """.trimIndent(),
                    )
                    if (!adult) append(" LEFT JOIN categories c ON c.id = t.categoryId")
                    append(" WHERE t.sourceId IN (").append(idsPlaceholder).append(")")
                    if (categoryId != null) append(" AND t.categoryId = ?")
                    if (!adult) {
                        append(" AND (c.name IS NULL OR (LOWER(c.name) NOT LIKE '%xxx%' AND LOWER(c.name) NOT LIKE '%18+%' AND LOWER(c.name) NOT LIKE '%adult%'))")
                    }
                    if (tidy) {
                        append(
                            """
                             AND NOT EXISTS (
                                SELECT 1 FROM ext_member em
                                JOIN ext_group eg ON eg.group_id = em.group_id
                                WHERE em.media_type = 'LIVE' AND em.item_id = t.id AND eg.primary_item_id != t.id
                            )
                            """.trimIndent(),
                        )
                    }
                    if (cursor != null) append(" AND (t.nameKey > ? OR (t.nameKey = ? AND t.id > ?))")
                    append(" ORDER BY t.nameKey ASC, t.id ASC LIMIT ?")
                }
                conn.usePrepared(sql) { s ->
                    var idx = 1
                    if (categoryId != null) s.bindLong(idx++, categoryId)
                    if (cursor != null) {
                        s.bindText(idx++, cursor.sortKey)
                        s.bindText(idx++, cursor.sortKey)
                        s.bindLong(idx++, cursor.id)
                    }
                    s.bindLong(idx, params.loadSize.toLong())
                    while (s.step()) {
                        rows.add(
                            ChannelEntity(
                                id = s.getLong(0),
                                sourceId = s.getLong(1),
                                categoryId = if (s.isNull(2)) null else s.getLong(2),
                                name = s.getText(3),
                                logoUrl = if (s.isNull(4)) null else s.getText(4),
                                streamUrl = s.getText(5),
                                epgChannelId = if (s.isNull(6)) null else s.getText(6),
                                number = if (s.isNull(7)) null else s.getLong(7).toInt(),
                                remoteId = if (s.isNull(8)) null else s.getText(8),
                                sortOrder = s.getLong(9).toInt(),
                                catchup = s.getLong(10) != 0L,
                                catchupDays = s.getLong(11).toInt(),
                                catchupSource = if (s.isNull(12)) null else s.getText(12),
                                catchupType = if (s.isNull(13)) null else s.getText(13),
                                httpHeaders = if (s.isNull(14)) null else s.getText(14),
                                drmConfig = if (s.isNull(15)) null else s.getText(15),
                                manifestType = if (s.isNull(16)) null else s.getText(16),
                                directSource = if (s.isNull(17)) null else s.getText(17),
                                contentHash = s.getLong(18).toInt(),
                                catchupCorrectionMin = s.getLong(19).toInt(),
                                providerName = if (s.isNull(20)) null else s.getText(20),
                            ),
                        )
                    }
                }
            }
            val nextPage = if (rows.size < params.loadSize) null else (page + 1).also {
                val last = rows.last()
                cursors[it] = CatalogKeyset(last.nameKey, last.id)
            }
            LoadResult.Page(data = rows, prevKey = if (page > 0) page - 1 else null, nextKey = nextPage)
        } catch (t: Throwable) {
            LoadResult.Error(t)
        }
    }
}

/**
 * Room-compatible `PagingSource<Int, MovieEntity>` backed by keyset cursor `(nameKey, id)`
 * with zero SQL `OFFSET`, Tidy View deduplication, and Adult category filtering.
 */
class ExtKeysetMoviePagingSource(
    private val db: OwnTVDatabase,
    private val sourceIds: List<Long>,
    private val categoryId: Long?,
    private val catalogFilter: ExtHooks.CatalogFilterHook = ExtHooks.catalog,
) : PagingSource<Int, MovieEntity>() {

    private val cursors = ConcurrentHashMap<Int, CatalogKeyset>()

    override fun getRefreshKey(state: PagingState<Int, MovieEntity>): Int? = null

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, MovieEntity> {
        val page = params.key ?: 0
        if (page < 0) return LoadResult.Page(emptyList(), prevKey = null, nextKey = null)
        val cursor = if (page == 0) null else cursors[page]
        if (page > 0 && cursor == null) {
            return LoadResult.Page(emptyList(), prevKey = null, nextKey = null)
        }
        return try {
            val tidy = catalogFilter.isTidyViewEnabled()
            val adult = catalogFilter.isAdultUnlocked()
            val idsPlaceholder = sourceIds.joinToString(",")
            val rows = ArrayList<MovieEntity>(params.loadSize)
            db.useReaderConnection { conn ->
                val sql = buildString {
                    append(
                        """
                        SELECT t.id, t.sourceId, t.categoryId, t.name, t.posterUrl, t.backdropUrl,
                               t.year, t.rating, t.durationSecs, t.plot, t.streamUrl, t.containerExt,
                               t.remoteId, t.addedAt, t.sortOrder, t.httpHeaders, t.drmConfig, t.manifestType,
                               t.contentHash, t.canonicalTitle, t.titleSignature, t.parsedYear,
                               t.providerLanguage, t.qualityRank, t.advertisedCapabilities, t.nameKey
                        FROM movies t
                        """.trimIndent(),
                    )
                    if (!adult) append(" LEFT JOIN categories c ON c.id = t.categoryId")
                    append(" WHERE t.sourceId IN (").append(idsPlaceholder).append(")")
                    if (categoryId != null) append(" AND t.categoryId = ?")
                    if (!adult) {
                        append(" AND (c.name IS NULL OR (LOWER(c.name) NOT LIKE '%xxx%' AND LOWER(c.name) NOT LIKE '%18+%' AND LOWER(c.name) NOT LIKE '%adult%'))")
                    }
                    if (tidy) {
                        append(
                            """
                             AND NOT EXISTS (
                                SELECT 1 FROM ext_member em
                                JOIN ext_group eg ON eg.group_id = em.group_id
                                WHERE em.media_type = 'MOVIE' AND em.item_id = t.id AND eg.primary_item_id != t.id
                            )
                            """.trimIndent(),
                        )
                    }
                    if (cursor != null) append(" AND (t.nameKey > ? OR (t.nameKey = ? AND t.id > ?))")
                    append(" ORDER BY t.nameKey ASC, t.id ASC LIMIT ?")
                }
                conn.usePrepared(sql) { s ->
                    var idx = 1
                    if (categoryId != null) s.bindLong(idx++, categoryId)
                    if (cursor != null) {
                        s.bindText(idx++, cursor.sortKey)
                        s.bindText(idx++, cursor.sortKey)
                        s.bindLong(idx++, cursor.id)
                    }
                    s.bindLong(idx, params.loadSize.toLong())
                    while (s.step()) {
                        rows.add(
                            MovieEntity(
                                id = s.getLong(0),
                                sourceId = s.getLong(1),
                                categoryId = if (s.isNull(2)) null else s.getLong(2),
                                name = s.getText(3),
                                posterUrl = if (s.isNull(4)) null else s.getText(4),
                                backdropUrl = if (s.isNull(5)) null else s.getText(5),
                                year = if (s.isNull(6)) null else s.getLong(6).toInt(),
                                rating = if (s.isNull(7)) null else s.getDouble(7),
                                durationSecs = if (s.isNull(8)) null else s.getLong(8).toInt(),
                                plot = if (s.isNull(9)) null else s.getText(9),
                                streamUrl = s.getText(10),
                                containerExt = if (s.isNull(11)) null else s.getText(11),
                                remoteId = if (s.isNull(12)) null else s.getText(12),
                                addedAt = if (s.isNull(13)) null else s.getLong(13),
                                sortOrder = s.getLong(14).toInt(),
                                httpHeaders = if (s.isNull(15)) null else s.getText(15),
                                drmConfig = if (s.isNull(16)) null else s.getText(16),
                                manifestType = if (s.isNull(17)) null else s.getText(17),
                                contentHash = s.getLong(18).toInt(),
                                canonicalTitle = s.getText(19),
                                titleSignature = s.getText(20),
                                parsedYear = if (s.isNull(21)) null else s.getLong(21).toInt(),
                                providerLanguage = if (s.isNull(22)) null else s.getText(22),
                                qualityRank = s.getLong(23).toInt(),
                                advertisedCapabilities = if (s.isNull(24)) null else s.getText(24),
                            ),
                        )
                    }
                }
            }
            val nextPage = if (rows.size < params.loadSize) null else (page + 1).also {
                val last = rows.last()
                cursors[it] = CatalogKeyset(last.nameKey, last.id)
            }
            LoadResult.Page(data = rows, prevKey = if (page > 0) page - 1 else null, nextKey = nextPage)
        } catch (t: Throwable) {
            LoadResult.Error(t)
        }
    }
}
