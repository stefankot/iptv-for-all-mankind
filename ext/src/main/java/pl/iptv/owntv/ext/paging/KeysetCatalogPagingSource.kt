package pl.iptv.owntv.ext.paging

import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.room.useReaderConnection
import tv.own.owntv.core.database.OwnTVDatabase
import tv.own.owntv.core.ext.ExtHooks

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

        fun isAdultCategoryName(name: String?): Boolean {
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
