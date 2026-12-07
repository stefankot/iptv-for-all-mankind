package pl.iptv.owntv.uinuvio.engine

import android.util.Log
import androidx.room.useReaderConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.iptv.owntv.ext.epg.BoundedGuideCache
import pl.iptv.owntv.ext.epg.IncrementalEpgFtsIndexer
import pl.iptv.owntv.ext.player.FailoverAndArchiveRouter
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.database.OwnTVDatabase
import tv.own.owntv.core.database.dao.ChannelDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.database.entity.nameKeyOf
import tv.own.owntv.core.epg.EpgMatcher
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.core.ext.ExtHooks
import tv.own.owntv.core.parser.EpgDetails
import tv.own.owntv.core.parser.XmltvDetailRules
import tv.own.owntv.core.settings.SettingsRepository
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Cienki adapter pomiedzy ekranami `:ui-nuvio` a silnikiem `:owntv-core` + `:ext`.
 * - Stronicowane zapytania SQL (`LIMIT` / keyset) z filtrem Tidy View i wycinaniem ukrytych grup w SQL.
 * - EPG przez [BoundedGuideCache] (`<= 8 MiB` LRU) oraz wyszukiwanie przez FTS4 ([IncrementalEpgFtsIndexer]).
 * - Zero ladowania 190k kanalow do pamieci RAM.
 */
class NuvioEngineRepository(
    private val db: OwnTVDatabase,
    private val channelDao: ChannelDao,
    private val sourceDao: SourceDao,
    private val guideCache: BoundedGuideCache,
    private val ftsIndexer: IncrementalEpgFtsIndexer,
    private val router: FailoverAndArchiveRouter,
    private val stateStore: NuvioStateStore,
    private val vodMatcher: NuvioVodMatcher,
    private val ramGuard: NuvioRamGuard,
    private val customizationStore: CustomizationStore,
    private val settingsRepository: SettingsRepository,
) {
    private val channelRamMemo = ConcurrentHashMap<Long, NuvioChannel>()
    private val sourceNamesMemo = ConcurrentHashMap<Long, String>()
    private val channelResolvedEpgId = ConcurrentHashMap<Long, String>()
    private val categoryRailCache = ConcurrentHashMap<String, Pair<Long, List<NuvioTile>>>()
    @Volatile private var countryCountsCache: Pair<String, Pair<Long, Map<String, Int>>>? = null
    @Volatile private var epgCategoriesCache: Pair<String, Pair<Long, List<NuvioEpgCategory>>>? = null
    @Volatile private var discoverCatalogCache: Pair<String, Pair<Long, List<Pair<NuvioChannel, NuvioProgramme>>>>? = null
    private val matchLogCount = AtomicInteger(0)

    init {
        ramGuard.onReleaseTvBuffers = {
            channelRamMemo.clear()
            sourceNamesMemo.clear()
            channelResolvedEpgId.clear()
            categoryRailCache.clear()
            countryCountsCache = null
            epgCategoriesCache = null
            discoverCatalogCache = null
        }
    }

    suspend fun activeSources(): List<SourceEntity> = withContext(Dispatchers.IO) {
        sourceDao.getAllOnce().filter { it.syncLive }
    }

    suspend fun sourceById(sourceId: Long): SourceEntity? = withContext(Dispatchers.IO) {
        sourceDao.getById(sourceId)
    }

    suspend fun sourceUserAgent(sourceId: Long): String? = withContext(Dispatchers.IO) {
        sourceDao.getById(sourceId)?.userAgent
    }

    private val polishCatRegex = Regex("""(^|[\s|:\-\[\(])PL([\s|:\-\]\)]|$)""")

    private suspend fun loadActiveSourcesMeta(sourceIds: List<Long>): List<SourceEntity> =
        sourceDao.getAllOnce().filter { it.id in sourceIds }

    private fun isHlsGdSource(src: SourceEntity): Boolean =
        src.name.equals("hls.gd", ignoreCase = true) || src.url.contains("hls.gd", ignoreCase = true)

    private fun isPolishCategoryName(name: String): Boolean =
        NuvioCountryDetector.matchesCategoryName(name, "PL")

    private suspend fun loadCountryCategoryIds(sourceIds: List<Long>, countryCode: String): List<Long> {
        if (sourceIds.isEmpty()) return emptyList()
        val ids = sourceIds.joinToString(",")
        val includeAdult = router.isAdultUnlocked()
        val out = ArrayList<Long>(32)
        db.useReaderConnection { conn ->
            val sql = buildString {
                append("SELECT id, name FROM categories WHERE mediaType = 'LIVE' AND sourceId IN ($ids)")
                if (!includeAdult) {
                    append(" AND LOWER(name) NOT LIKE '%xxx%' AND LOWER(name) NOT LIKE '%18+%' AND LOWER(name) NOT LIKE '%adult%'")
                }
            }
            conn.usePrepared(sql) { stmt ->
                while (stmt.step()) {
                    val id = stmt.getLong(0)
                    val name = stmt.getText(1)
                    if (countryCode.equals("ALL", ignoreCase = true) ||
                        NuvioCountryDetector.matchesCategoryName(name, countryCode)
                    ) {
                        out.add(id)
                    }
                }
            }
        }
        return out
    }

    private suspend fun loadPolishCategoryIds(sourceIds: List<Long>): List<Long> =
        loadCountryCategoryIds(sourceIds, "PL")

    private fun StringBuilder.appendChannelFilters(
        disabledCats: Set<Long>,
        hiddenChannels: Set<Long>,
        adult: Boolean,
        tidy: Boolean,
    ) {
        if (disabledCats.isNotEmpty()) {
            append(" AND (t.categoryId IS NULL OR t.categoryId NOT IN (")
                .append(disabledCats.take(300).joinToString(",")).append("))")
        }
        if (hiddenChannels.isNotEmpty()) {
            append(" AND t.id NOT IN (").append(hiddenChannels.take(300).joinToString(",")).append(")")
        }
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
    }

    suspend fun loadCategories(sourceIds: List<Long>): List<NuvioCategory> = withContext(Dispatchers.IO) {
        if (sourceIds.isEmpty()) return@withContext emptyList()
        stateStore.ensureLoaded()
        val prefs = stateStore.prefs.value
        val prefCountry = prefs.preferredCountry.ifBlank { "PL" }
        val onlyCountry = prefs.onlyPreferredCountry && !prefCountry.equals("ALL", ignoreCase = true)
        val ids = sourceIds.joinToString(",")
        val includeAdult = router.isAdultUnlocked()
        val hlsIds = loadActiveSourcesMeta(sourceIds).filter(::isHlsGdSource).mapTo(HashSet()) { it.id }
        val raw = ArrayList<NuvioCategory>(128)
        db.useReaderConnection { conn ->
            val sql = buildString {
                append("SELECT id, sourceId, name FROM categories WHERE mediaType = 'LIVE' AND sourceId IN ($ids)")
                if (!includeAdult) {
                    append(" AND LOWER(name) NOT LIKE '%xxx%' AND LOWER(name) NOT LIKE '%18+%' AND LOWER(name) NOT LIKE '%adult%'")
                }
            }
            conn.usePrepared(sql) { stmt ->
                while (stmt.step()) {
                    val cat = NuvioCategory(
                        id = stmt.getLong(0),
                        sourceId = stmt.getLong(1),
                        name = stmt.getText(2),
                        channelCount = 0,
                    )
                    if (!onlyCountry || NuvioCountryDetector.matchesCategoryName(cat.name, prefCountry)) {
                        raw.add(cat)
                    }
                }
            }
        }
        raw.sortedWith(
            compareBy<NuvioCategory>(
                { cat ->
                    val inHls = cat.sourceId in hlsIds
                    val isPref = !prefCountry.equals("ALL", ignoreCase = true) &&
                        NuvioCountryDetector.matchesCategoryName(cat.name, prefCountry)
                    val isPl = isPolishCategoryName(cat.name)
                    when {
                        inHls && isPref -> 0
                        isPref -> 1
                        inHls && isPl -> 2
                        isPl -> 3
                        inHls -> 4
                        else -> 5
                    }
                },
                { it.name.lowercase(Locale.ROOT) },
            ),
        ).take(80)
    }

    suspend fun loadAvailableEpgCategories(
        sourceIds: List<Long>,
        nowMs: Long = System.currentTimeMillis(),
    ): List<NuvioEpgCategory> = withContext(Dispatchers.IO) {
        if (sourceIds.isEmpty()) return@withContext emptyList()
        val cacheKey = sourceIds.sorted().joinToString(",")
        epgCategoriesCache?.let { (k, entry) ->
            if (k == cacheKey && nowMs - entry.first < 5 * 60_000L) return@withContext entry.second
        }
        val found = HashSet<NuvioEpgCategory>()
        val fromMs = nowMs - 3 * 3_600_000L
        val toMs = nowMs + 3 * 3_600_000L
        db.useReaderConnection { conn ->
            conn.usePrepared(
                """
                SELECT DISTINCT categories
                FROM epg_programmes
                WHERE startMs >= ? AND startMs <= ? AND stopMs > ? AND categories IS NOT NULL AND categories != ''
                LIMIT 400
                """.trimIndent(),
            ) { stmt ->
                stmt.bindLong(1, fromMs)
                stmt.bindLong(2, toMs)
                stmt.bindLong(3, nowMs - 3_600_000L)
                while (stmt.step()) {
                    val raw = stmt.getText(0)
                    raw.split(EpgDetails.CATEGORY_SEPARATOR).forEach { part ->
                        NuvioEpgCategories.classifyProgrammeCategory(part)?.let { found.add(it) }
                    }
                }
            }
        }
        if (found.size < 4) {
            loadChannelsWindow(sourceIds, limit = 120).forEach { ch ->
                NuvioEpgCategories.classifyChannelName(ch.displayName, ch.categoryName)?.let { found.add(it) }
            }
        }
        val result = NuvioEpgCategory.entries.filter { it in found }
        epgCategoriesCache = cacheKey to (nowMs to result)
        result
    }

    suspend fun loadChannelsForEpgCategory(
        sourceIds: List<Long>,
        category: NuvioEpgCategory,
        nowMs: Long = System.currentTimeMillis(),
        limit: Int = 80,
    ): List<NuvioChannel> = withContext(Dispatchers.IO) {
        if (sourceIds.isEmpty()) return@withContext emptyList()
        stateStore.ensureLoaded()
        val prefs = stateStore.prefs.value
        val prefCountry = prefs.preferredCountry.ifBlank { "PL" }
        val onlyCountry = prefs.onlyPreferredCountry && !prefCountry.equals("ALL", ignoreCase = true)
        val tidy = router.isTidyViewEnabled()
        val adult = router.isAdultUnlocked()
        val disabledCats = stateStore.disabledCategoryIds.value
        val hiddenChannels = stateStore.hiddenChannelIds.value

        val matchingEpgKeys = HashSet<String>(192)
        val winFrom = nowMs - 4 * 3_600_000L
        db.useReaderConnection { conn ->
            conn.usePrepared(
                """
                SELECT epgChannelId, title, categories
                FROM epg_programmes
                WHERE startMs >= ? AND startMs <= ? AND stopMs > ?
                LIMIT 3500
                """.trimIndent(),
            ) { stmt ->
                stmt.bindLong(1, winFrom)
                stmt.bindLong(2, nowMs)
                stmt.bindLong(3, nowMs)
                while (stmt.step()) {
                    val epgId = stmt.getText(0).trim().lowercase(Locale.ROOT)
                    if (epgId.isEmpty()) continue
                    val title = stmt.getText(1)
                    val cats = if (stmt.isNull(2)) null else stmt.getText(2)
                    val hit = cats?.split(EpgDetails.CATEGORY_SEPARATOR)
                        ?.any { NuvioEpgCategories.classifyProgrammeCategory(it, title) == category } == true ||
                        NuvioEpgCategories.classifyProgrammeCategory(cats, title) == category
                    if (hit) matchingEpgKeys.add(epgId)
                }
            }
        }

        val candidates = loadChannelsWindow(sourceIds, offset = 0, limit = 240)
        val out = ArrayList<NuvioChannel>(limit)
        val seenIds = HashSet<Long>(limit)
        fun accept(ch: NuvioChannel, matched: Boolean) {
            if (!matched) return
            if (onlyCountry && !NuvioCountryDetector.matchesCategoryName(ch.categoryName ?: ch.name, prefCountry)) return
            if (seenIds.add(ch.id)) out.add(ch)
        }

        candidates.forEach { ch ->
            val keyMatch = ch.epgChannelId?.trim()?.lowercase(Locale.ROOT)?.let { it in matchingEpgKeys } == true
            val resolvedMatch = channelResolvedEpgId[ch.id]?.lowercase(Locale.ROOT)?.let { it in matchingEpgKeys } == true
            val nameMatch = NuvioEpgCategories.classifyChannelName(ch.name, ch.categoryName) == category
            accept(ch, keyMatch || resolvedMatch || nameMatch)
        }

        if (out.size < limit && matchingEpgKeys.isNotEmpty()) {
            val resolvedMap = resolveChannelsForEpgKeys(matchingEpgKeys.take(180), sourceIds, disabledCats, hiddenChannels, adult, tidy)
            resolvedMap.values.forEach { ch -> accept(ch, true) }
        }
        val finalOut = if (tidy) dedupeBestQuality(out) else out
        finalOut.take(limit)
    }

    /**
     * Pobiera najpopularniejsze aktualnie dostepne programy ze WSZYSTKICH kanalow danej kategorii EPG
     * pojedynczym indeksowanym zapytaniem SQL + hurtowym mapowaniem kanalow (z 60s cache w RAM).
     */
    suspend fun loadCategoryTopProgrammes(
        sourceIds: List<Long>,
        category: NuvioEpgCategory?,
        nowMs: Long = System.currentTimeMillis(),
        limit: Int = 18,
    ): List<NuvioTile> = withContext(Dispatchers.IO) {
        if (sourceIds.isEmpty()) return@withContext emptyList()
        stateStore.ensureLoaded()
        val prefs = stateStore.prefs.value
        val prefCountry = prefs.preferredCountry.ifBlank { "PL" }
        val onlyCountry = prefs.onlyPreferredCountry && !prefCountry.equals("ALL", ignoreCase = true)
        val cacheKey = "${sourceIds.sorted().joinToString(",")}|${category?.id ?: "all"}|$prefCountry|$onlyCountry|${prefs.cleanChannelNames}"
        categoryRailCache[cacheKey]?.let { (ts, cached) ->
            if (nowMs - ts < 60_000L) return@withContext cached
        }

        val rows = queryIndexedEpgWindow(nowMs - 4 * 3_600_000L, nowMs, stopAfterMs = nowMs, limit = 2500)
        val epgKeys = rows.map { it.epgChannelId.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.distinct().take(240)
        val channelByKey = resolveChannelsForEpgKeys(
            epgKeys = epgKeys,
            sourceIds = sourceIds,
            disabledCats = stateStore.disabledCategoryIds.value,
            hiddenChannels = stateStore.hiddenChannelIds.value,
            adult = router.isAdultUnlocked(),
            tidy = router.isTidyViewEnabled(),
        )
        // Uzupelnij mapowanie po nazwie kanalu dla list bez epgChannelId lub z alternatywnym ID.
        if (channelByKey.size < epgKeys.size / 2) {
            for (ch in loadChannelsWindow(sourceIds, limit = 160)) {
                val resolved = channelResolvedEpgId[ch.id]?.lowercase(Locale.ROOT)
                    ?: ch.epgChannelId?.trim()?.lowercase(Locale.ROOT)
                if (!resolved.isNullOrEmpty() && !channelByKey.containsKey(resolved)) {
                    channelByKey[resolved] = ch
                }
            }
        }

        val matchingRows = if (category == null) {
            rows
        } else {
            rows.filter { row ->
                val epgKey = row.epgChannelId.trim().lowercase(Locale.ROOT)
                val ch = channelByKey[epgKey]
                val byCat = row.categories?.split(EpgDetails.CATEGORY_SEPARATOR)
                    ?.any { NuvioEpgCategories.classifyProgrammeCategory(it, row.title) == category } == true ||
                    NuvioEpgCategories.classifyProgrammeCategory(row.categories, row.title) == category
                val byCh = ch != null && NuvioEpgCategories.classifyChannelName(ch.name, ch.categoryName) == category
                byCat || byCh
            }
        }
        val poolRows = if (matchingRows.size < limit && category != null) {
            val archRows = queryIndexedEpgWindow(nowMs - 8 * 3_600_000L, nowMs - 1L, stopAfterMs = nowMs - 8 * 3_600_000L, limit = 1500)
                .filter { row ->
                    val rawCats = row.categories
                    rawCats?.split(EpgDetails.CATEGORY_SEPARATOR)
                        ?.any { NuvioEpgCategories.classifyProgrammeCategory(it, row.title) == category } == true ||
                        NuvioEpgCategories.classifyProgrammeCategory(rawCats, row.title) == category
                }
            (matchingRows + archRows).distinctBy { Triple(it.epgChannelId.lowercase(Locale.ROOT), it.startMs, it.title) }
        } else {
            matchingRows
        }

        val prefCanon = NuvioCountryDetector.canonicalCode(prefCountry)
        val matchedForExtras = ArrayList<EpgProgrammeEntity>(60)
        for (row in poolRows) {
            val epgKey = row.epgChannelId.trim().lowercase(Locale.ROOT)
            val ch = channelByKey[epgKey] ?: continue
            val isPrefCountry = NuvioCountryDetector.matchesCategoryName(ch.categoryName ?: ch.name, prefCountry) ||
                NuvioCountryDetector.detect(ch.name, ch.categoryName)?.let { NuvioCountryDetector.canonicalCode(it) == prefCanon } == true
            if (onlyCountry && !isPrefCountry) continue
            if (category != null) {
                val chMatch = NuvioEpgCategories.classifyChannelName(ch.name, ch.categoryName) == category
                val prMatch = NuvioEpgCategories.classifyProgrammeCategory(row.categories, row.title) == category
                if (!prMatch && !chMatch) continue
            }
            val isLive = nowMs in row.startMs until row.stopMs
            val isArch = !isLive && row.stopMs <= nowMs && ch.catchup
            if (!isLive && !isArch) continue
            matchedForExtras.add(row)
            if (matchedForExtras.size >= 60) break
        }
        val extrasByKey = loadExtrasFor(matchedForExtras)
        val followedKeys = stateStore.followedShows.value.map { it.showKey }.toSet()
        val habitKeys = NuvioHabitEngine.scoreForWindow(stateStore.habitEvents.value, nowMs).map { it.showKey }.toSet()
        val hideSports = prefs.hideSportsScores

        val bestByShow = LinkedHashMap<String, Pair<Int, NuvioTile>>(limit * 2)
        for (row in poolRows) {
            val epgKey = row.epgChannelId.trim().lowercase(Locale.ROOT)
            val ch = channelByKey[epgKey] ?: continue
            val isPrefCountry = NuvioCountryDetector.matchesCategoryName(ch.categoryName ?: ch.name, prefCountry) ||
                NuvioCountryDetector.detect(ch.name, ch.categoryName)?.let { NuvioCountryDetector.canonicalCode(it) == prefCanon } == true
            if (onlyCountry && !isPrefCountry) continue
            if (category != null) {
                val chMatch = NuvioEpgCategories.classifyChannelName(ch.name, ch.categoryName) == category
                val prMatch = NuvioEpgCategories.classifyProgrammeCategory(row.categories, row.title) == category
                if (!prMatch && !chMatch) continue
            }
            val isLive = nowMs in row.startMs until row.stopMs
            val isArch = !isLive && row.stopMs <= nowMs && ch.catchup
            if (!isLive && !isArch) continue

            val prog = row.toNuvioProgramme(
                channelCategory = ch.categoryName,
                channelLogo = ch.logoUrl,
                hideSportsScores = hideSports,
                extra = extrasByKey["${row.sourceId}|${row.epgChannelId}|${row.startMs}"],
            )
            val showKey = NuvioShowIdentity.normalizeTitle(prog.title).ifEmpty { "${ch.id}|${prog.startMs}" }
            var score = if (isLive) 200 else 60
            if (isPrefCountry) score += 60
            val r10 = prog.starRating?.replace(',', '.')?.substringBefore('/')?.trim()?.toDoubleOrNull() ?: 0.0
            score += (r10 * 6.0).toInt().coerceIn(0, 60)
            if (showKey in followedKeys) score += 35
            if (showKey in habitKeys) score += 30
            if (!prog.description.isNullOrBlank()) score += 14
            if (prog.year != null) score += 8
            if (!prog.imageUrl.isNullOrBlank()) score += 10
            if (ch.catchup) score += 8
            score += (NuvioChannelNames.qualityScore(ch.name, ch.catchup, ch.catchupDays, ch.streamUrl) / 100)

            val isMov = NuvioEpgCategories.isMovie(prog.title, prog.category, prog.description)
            val tile = NuvioTile(
                channel = ch,
                programme = prog,
                mark = if (isLive) NuvioTileMark.LIVE else NuvioTileMark.ARCHIVE,
                progress = if (isLive) prog.progressAt(nowMs) else null,
                series = !isMov && prog.episodeLabel != null,
                extra = if (isMov) null else prog.episodeLabel,
            )
            val cur = bestByShow[showKey]
            if (cur == null || score > cur.first) {
                bestByShow[showKey] = score to tile
            }
        }

        val result = bestByShow.values
            .sortedByDescending { it.first }
            .map { it.second }
            .take(limit)
        categoryRailCache[cacheKey] = nowMs to result
        result
    }

    /**
     * Szybki katalog dla ekranu Odkrywaj (pojedyncze zapytanie EPG + hurtowe mapowanie kanalow + 60s cache).
     */
    suspend fun loadDiscoverFastCatalog(
        sourceIds: List<Long>,
        nowMs: Long = System.currentTimeMillis(),
        limit: Int = 140,
    ): List<Pair<NuvioChannel, NuvioProgramme>> = withContext(Dispatchers.IO) {
        if (sourceIds.isEmpty()) return@withContext emptyList()
        stateStore.ensureLoaded()
        val prefs = stateStore.prefs.value
        val prefCountry = prefs.preferredCountry.ifBlank { "PL" }
        val onlyCountry = prefs.onlyPreferredCountry && !prefCountry.equals("ALL", ignoreCase = true)
        val cacheKey = "${sourceIds.sorted().joinToString(",")}|$prefCountry|$onlyCountry|${prefs.cleanChannelNames}"
        discoverCatalogCache?.let { (k, entry) ->
            if (k == cacheKey && nowMs - entry.first < 60_000L) return@withContext entry.second
        }

        val rows = queryIndexedEpgWindow(
            startFromMs = nowMs - 5 * 3_600_000L,
            startToMs = nowMs + 2 * 3_600_000L,
            stopAfterMs = nowMs - 5 * 3_600_000L,
            limit = 900,
        )
        val epgKeys = rows.map { it.epgChannelId.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.distinct().take(240)
        val channelByKey = resolveChannelsForEpgKeys(
            epgKeys = epgKeys,
            sourceIds = sourceIds,
            disabledCats = stateStore.disabledCategoryIds.value,
            hiddenChannels = stateStore.hiddenChannelIds.value,
            adult = router.isAdultUnlocked(),
            tidy = router.isTidyViewEnabled(),
        )
        val hideSports = prefs.hideSportsScores
        val selectedPairs = ArrayList<Pair<EpgProgrammeEntity, NuvioChannel>>(limit)
        val seenShows = HashSet<String>(limit * 2)
        for (row in rows) {
            val ch = channelByKey[row.epgChannelId.trim().lowercase(Locale.ROOT)] ?: continue
            if (onlyCountry && !NuvioCountryDetector.matchesCategoryName(ch.categoryName ?: ch.name, prefCountry)) continue
            val isPlayable = (nowMs in row.startMs until row.stopMs) ||
                (row.stopMs <= nowMs && ch.catchup) ||
                (row.startMs > nowMs)
            if (!isPlayable) continue
            val showKey = NuvioShowIdentity.normalizeTitle(row.title)
            if (showKey.isEmpty() || !seenShows.add(showKey)) continue
            selectedPairs.add(row to ch)
            if (selectedPairs.size >= limit) break
        }
        val extrasByKey = loadExtrasFor(selectedPairs.map { it.first })
        val out = selectedPairs.map { (row, ch) ->
            val pr = row.toNuvioProgramme(
                channelCategory = ch.categoryName,
                channelLogo = ch.logoUrl,
                hideSportsScores = hideSports,
                extra = extrasByKey["${row.sourceId}|${row.epgChannelId}|${row.startMs}"],
            )
            ch to pr
        }
        discoverCatalogCache = cacheKey to (nowMs to out)
        out
    }

    private suspend fun queryIndexedEpgWindow(
        startFromMs: Long,
        startToMs: Long,
        stopAfterMs: Long,
        limit: Int,
    ): List<EpgProgrammeEntity> {
        val list = ArrayList<EpgProgrammeEntity>(minOf(limit, 512))
        db.useReaderConnection { conn ->
            conn.usePrepared(
                """
                SELECT id, sourceId, epgChannelId, startMs, stopMs, title, description,
                       categories, year, rating, lengthMin, episode
                FROM epg_programmes
                WHERE startMs >= ? AND startMs <= ? AND stopMs > ?
                LIMIT ?
                """.trimIndent(),
            ) { stmt ->
                stmt.bindLong(1, startFromMs)
                stmt.bindLong(2, startToMs)
                stmt.bindLong(3, stopAfterMs)
                stmt.bindLong(4, limit.toLong())
                while (stmt.step()) {
                    list.add(
                        EpgProgrammeEntity(
                            id = stmt.getLong(0),
                            sourceId = stmt.getLong(1),
                            epgChannelId = stmt.getText(2),
                            startMs = stmt.getLong(3),
                            stopMs = stmt.getLong(4),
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
        return list
    }

    private suspend fun resolveChannelsForEpgKeys(
        epgKeys: List<String>,
        sourceIds: List<Long>,
        disabledCats: Set<Long>,
        hiddenChannels: Set<Long>,
        adult: Boolean,
        tidy: Boolean,
    ): HashMap<String, NuvioChannel> {
        val channelByKey = HashMap<String, NuvioChannel>(epgKeys.size)
        if (epgKeys.isEmpty() || sourceIds.isEmpty()) return channelByKey
        val srcNames = loadSourceNames()
        val exactVariants = epgKeys.flatMap { listOf(it, it.lowercase(Locale.ROOT)) }.distinct().take(240)
        val placeholders = exactVariants.joinToString(",") { "?" }
        val idsPlaceholder = sourceIds.joinToString(",")
        db.useReaderConnection { conn ->
            val sql = buildString {
                append(
                    """
                    SELECT t.id, t.sourceId, t.categoryId, t.name, t.logoUrl, t.streamUrl,
                           t.epgChannelId, t.number, t.catchup, t.catchupDays, t.catchupSource, t.catchupType,
                           c.name AS catName
                    FROM channels t
                    LEFT JOIN categories c ON c.id = t.categoryId
                    WHERE t.epgChannelId IN ($placeholders) AND t.sourceId IN ($idsPlaceholder)
                    """.trimIndent(),
                )
                appendChannelFilters(disabledCats, hiddenChannels, adult, tidy)
                append(" ORDER BY t.catchup DESC, t.catchupDays DESC, t.sortOrder ASC LIMIT 300")
            }
            conn.usePrepared(sql) { stmt ->
                exactVariants.forEachIndexed { idx, k -> stmt.bindText(idx + 1, k) }
                while (stmt.step()) {
                    val ch = mapChannelRow(stmt, srcNames)
                    channelRamMemo[ch.id] = ch
                    val gk = ch.guideKey
                    if (gk.isNotEmpty() && !channelByKey.containsKey(gk)) {
                        channelByKey[gk] = ch
                    }
                }
            }
        }
        return channelByKey
    }

    suspend fun loadCountryChannelCounts(sourceIds: List<Long>): Map<String, Int> = withContext(Dispatchers.IO) {
        if (sourceIds.isEmpty()) return@withContext emptyMap()
        val cacheKey = sourceIds.sorted().joinToString(",")
        val now = System.currentTimeMillis()
        countryCountsCache?.let { (k, entry) ->
            if (k == cacheKey && now - entry.first < 10 * 60_000L) return@withContext entry.second
        }
        val counts = HashMap<String, Int>(64)
        var total = 0
        val ids = sourceIds.joinToString(",")
        db.useReaderConnection { conn ->
            conn.usePrepared(
                """
                SELECT t.name, c.name
                FROM channels t
                LEFT JOIN categories c ON c.id = t.categoryId
                WHERE t.sourceId IN ($ids)
                """.trimIndent(),
            ) { stmt ->
                while (stmt.step()) {
                    total++
                    val chName = stmt.getText(0)
                    val catName = if (stmt.isNull(1)) null else stmt.getText(1)
                    val detected = NuvioCountryDetector.detect(chName, catName)
                    if (detected != null) {
                        val key = NuvioCountryDetector.canonicalCode(detected)
                        counts[key] = (counts[key] ?: 0) + 1
                    }
                }
            }
        }
        counts["ALL"] = total
        countryCountsCache = cacheKey to (now to counts)
        counts
    }

    suspend fun loadChannelsWindow(
        sourceIds: List<Long>,
        categoryId: Long? = null,
        onlyChannelIds: List<Long>? = null,
        query: String = "",
        offset: Int = 0,
        limit: Int = 80,
        respectDisabledCategories: Boolean = true,
    ): List<NuvioChannel> = withContext(Dispatchers.IO) {
        if (sourceIds.isEmpty()) return@withContext emptyList()
        stateStore.ensureLoaded()
        val prefs = stateStore.prefs.value
        val prefCountry = prefs.preferredCountry.ifBlank { "PL" }
        val onlyCountry = prefs.onlyPreferredCountry && !prefCountry.equals("ALL", ignoreCase = true)
        val srcNames = loadSourceNames()
        val tidy = router.isTidyViewEnabled()
        val adult = router.isAdultUnlocked()
        val disabledCats = if (respectDisabledCategories) stateStore.disabledCategoryIds.value else emptySet()
        val hiddenChannels = stateStore.hiddenChannelIds.value
        val idsPlaceholder = sourceIds.joinToString(",")
        val qNorm = query.trim().takeIf { it.isNotBlank() }?.let { nameKeyOf(it) }

        val shouldDedupe = onlyChannelIds.isNullOrEmpty() && tidy
        val rawCap = if (shouldDedupe) (limit * 3).coerceAtMost(320) else limit
        val out = ArrayList<NuvioChannel>(rawCap)
        val seenIds = HashSet<Long>(rawCap)
        if (categoryId == null && onlyChannelIds.isNullOrEmpty() && qNorm == null && offset == 0) {
            val hlsIds = loadActiveSourcesMeta(sourceIds).filter(::isHlsGdSource).map { it.id }
            val hlsPrefCatIds = if (prefCountry.equals("ALL", ignoreCase = true)) {
                loadPolishCategoryIds(hlsIds)
            } else {
                loadCountryCategoryIds(hlsIds, prefCountry)
            }.filter { it !in disabledCats }
            val hlsPrefSet = hlsPrefCatIds.toHashSet()
            val prefCatIds = if (prefCountry.equals("ALL", ignoreCase = true)) {
                loadPolishCategoryIds(sourceIds)
            } else {
                loadCountryCategoryIds(sourceIds, prefCountry)
            }.filter { it !in disabledCats && it !in hlsPrefSet }
            db.useReaderConnection { conn ->
                suspend fun fetchTier(whereClause: String, filterDisabledCats: Set<Long>) {
                    if (out.size >= rawCap) return
                    val sqlTier = buildString {
                        append(
                            """
                            SELECT t.id, t.sourceId, t.categoryId, t.name, t.logoUrl, t.streamUrl,
                                   t.epgChannelId, t.number, t.catchup, t.catchupDays, t.catchupSource, t.catchupType,
                                   c.name AS catName
                            FROM channels t
                            LEFT JOIN categories c ON c.id = t.categoryId
                            WHERE $whereClause
                            """.trimIndent(),
                        )
                        appendChannelFilters(filterDisabledCats, hiddenChannels, adult, tidy)
                        append(" ORDER BY t.catchup DESC, t.sortOrder ASC, t.name ASC LIMIT ?")
                    }
                    conn.usePrepared(sqlTier) { stmt ->
                        stmt.bindLong(1, (rawCap - out.size).toLong())
                        while (stmt.step()) {
                            val ch = mapChannelRow(stmt, srcNames)
                            channelRamMemo[ch.id] = ch
                            if (seenIds.add(ch.id)) out.add(ch)
                        }
                    }
                }
                if (hlsPrefCatIds.isNotEmpty()) {
                    fetchTier("t.categoryId IN (${hlsPrefCatIds.take(300).joinToString(",")})", emptySet())
                }
                if (out.size < rawCap && prefCatIds.isNotEmpty()) {
                    fetchTier("t.categoryId IN (${prefCatIds.take(300).joinToString(",")})", emptySet())
                }
                if (!(onlyCountry && out.isNotEmpty()) && out.size < rawCap && hlsIds.isNotEmpty() && (!onlyCountry || prefCountry == "PL")) {
                    fetchTier("t.sourceId IN (${hlsIds.joinToString(",")})", disabledCats)
                }
            }
            if (out.size >= rawCap || (onlyCountry && out.isNotEmpty())) {
                return@withContext if (shouldDedupe) dedupeBestQuality(out).take(limit) else out.take(limit)
            }
        }

        val remainingLimit = (rawCap - out.size).coerceAtLeast(1)
        db.useReaderConnection { conn ->
            val sql = buildString {
                append(
                    """
                    SELECT t.id, t.sourceId, t.categoryId, t.name, t.logoUrl, t.streamUrl,
                           t.epgChannelId, t.number, t.catchup, t.catchupDays, t.catchupSource, t.catchupType,
                           c.name AS catName
                    FROM channels t
                    LEFT JOIN categories c ON c.id = t.categoryId
                    WHERE t.sourceId IN ($idsPlaceholder)
                    """.trimIndent(),
                )
                if (categoryId != null) append(" AND t.categoryId = ?")
                if (!onlyChannelIds.isNullOrEmpty()) {
                    append(" AND t.id IN (").append(onlyChannelIds.take(150).joinToString(",")).append(")")
                }
                appendChannelFilters(
                    disabledCats = if (onlyChannelIds.isNullOrEmpty()) disabledCats else emptySet(),
                    hiddenChannels = if (onlyChannelIds.isNullOrEmpty()) hiddenChannels else emptySet(),
                    adult = adult,
                    tidy = tidy && onlyChannelIds.isNullOrEmpty(),
                )
                if (qNorm != null) {
                    append(" AND t.nameKey >= ? AND t.nameKey < ?")
                    append(" ORDER BY t.nameKey ASC LIMIT ? OFFSET ?")
                } else {
                    append(" ORDER BY t.sortOrder ASC, t.name ASC LIMIT ? OFFSET ?")
                }
            }
            conn.usePrepared(sql) { stmt ->
                var idx = 1
                if (categoryId != null) stmt.bindLong(idx++, categoryId)
                if (qNorm != null) {
                    val lastChar = qNorm.last()
                    val upper = qNorm.dropLast(1) + (lastChar + 1)
                    stmt.bindText(idx++, qNorm)
                    stmt.bindText(idx++, upper)
                }
                stmt.bindLong(idx++, remainingLimit.toLong())
                stmt.bindLong(idx, offset.toLong())
                while (stmt.step()) {
                    val ch = mapChannelRow(stmt, srcNames)
                    channelRamMemo[ch.id] = ch
                    if (seenIds.add(ch.id)) {
                        out.add(ch)
                    }
                }
            }
        }
        if (out.isEmpty() && qNorm != null && qNorm.length >= 2) {
            val fallback = loadChannelsWindowLikeFallback(sourceIds, categoryId, qNorm, offset, rawCap)
            return@withContext if (shouldDedupe) dedupeBestQuality(fallback).take(limit) else fallback.take(limit)
        }
        if (shouldDedupe) dedupeBestQuality(out).take(limit) else out.take(limit)
    }

    private fun dedupeBestQuality(list: List<NuvioChannel>): List<NuvioChannel> {
        if (list.size <= 1) return list
        val byKey = LinkedHashMap<String, Int>(list.size)
        val res = ArrayList<NuvioChannel>(list.size)
        for (ch in list) {
            val key = NuvioChannelNames.sameChannelKey(ch.name)
            if (key.isEmpty()) {
                res.add(ch)
                continue
            }
            val existingIdx = byKey[key]
            if (existingIdx == null) {
                byKey[key] = res.size
                res.add(ch)
            } else {
                val curBest = res[existingIdx]
                val curScore = NuvioChannelNames.qualityScore(curBest.name, curBest.catchup, curBest.catchupDays, curBest.streamUrl)
                val candScore = NuvioChannelNames.qualityScore(ch.name, ch.catchup, ch.catchupDays, ch.streamUrl)
                if (candScore > curScore) {
                    res[existingIdx] = ch
                }
            }
        }
        return res
    }

    /** Pobiera warianty tego samego kanalu z wielu zrodel (posortowane wg jakosci: 4K > FHD > HD > SD) do wyscigu zrodel. */
    suspend fun loadLiveVariants(channel: NuvioChannel, maxVariants: Int = 6): List<NuvioChannel> = withContext(Dispatchers.IO) {
        val targetKey = NuvioChannelNames.sameChannelKey(channel.name)
        val resolved = ArrayList<NuvioChannel>(maxVariants * 2)
        resolved.add(channel)

        val chainIds = router.loadFailoverChain(channel.id)
        for (id in chainIds) {
            if (id != channel.id) {
                getChannel(id)?.let { resolved.add(it) }
            }
        }

        if (resolved.size < 2 && targetKey.isNotEmpty()) {
            val activeIds = activeSources().map { it.id }
            if (activeIds.isNotEmpty()) {
                val cleanToken = NuvioChannelNames.clean(channel.name)
                    .split(' ')
                    .filter { it.length >= 3 }
                    .maxByOrNull { it.length }
                    ?.lowercase(Locale.ROOT)
                    ?: NuvioChannelNames.clean(channel.name).lowercase(Locale.ROOT)
                if (cleanToken.length >= 2) {
                    val srcNames = loadSourceNames()
                    val idsPlaceholder = activeIds.joinToString(",")
                    db.useReaderConnection { conn ->
                        conn.usePrepared(
                            """
                            SELECT t.id, t.sourceId, t.categoryId, t.name, t.logoUrl, t.streamUrl,
                                   t.epgChannelId, t.number, t.catchup, t.catchupDays, t.catchupSource, t.catchupType,
                                   c.name AS catName
                            FROM channels t
                            LEFT JOIN categories c ON c.id = t.categoryId
                            WHERE t.sourceId IN ($idsPlaceholder) AND LOWER(t.name) LIKE ?
                            LIMIT 48
                            """.trimIndent(),
                        ) { stmt ->
                            stmt.bindText(1, "%$cleanToken%")
                            while (stmt.step()) {
                                val cand = mapChannelRow(stmt, srcNames)
                                channelRamMemo[cand.id] = cand
                                if (NuvioChannelNames.sameChannelKey(cand.name) == targetKey) {
                                    resolved.add(cand)
                                }
                            }
                        }
                    }
                }
            }
        }

        resolved
            .distinctBy { it.streamUrl }
            .sortedByDescending { NuvioChannelNames.qualityScore(it.name, it.catchup, it.catchupDays, it.streamUrl) }
            .take(maxVariants)
    }

    private suspend fun loadChannelsWindowLikeFallback(
        sourceIds: List<Long>,
        categoryId: Long?,
        qNorm: String,
        offset: Int,
        limit: Int,
    ): List<NuvioChannel> {
        val srcNames = loadSourceNames()
        val idsPlaceholder = sourceIds.joinToString(",")
        val scopedWhere = if (categoryId == null) {
            val hlsIds = loadActiveSourcesMeta(sourceIds).filter(::isHlsGdSource).map { it.id }
            val plCatIds = loadPolishCategoryIds(sourceIds)
            val parts = ArrayList<String>(2)
            if (hlsIds.isNotEmpty()) parts.add("t.sourceId IN (${hlsIds.joinToString(",")})")
            if (plCatIds.isNotEmpty()) parts.add("t.categoryId IN (${plCatIds.take(300).joinToString(",")})")
            if (parts.isNotEmpty()) "(${parts.joinToString(" OR ")})" else "t.sourceId IN ($idsPlaceholder)"
        } else {
            "t.sourceId IN ($idsPlaceholder)"
        }
        val out = ArrayList<NuvioChannel>(limit)
        db.useReaderConnection { conn ->
            val sql = buildString {
                append(
                    """
                    SELECT t.id, t.sourceId, t.categoryId, t.name, t.logoUrl, t.streamUrl,
                           t.epgChannelId, t.number, t.catchup, t.catchupDays, t.catchupSource, t.catchupType,
                           c.name AS catName
                    FROM channels t
                    LEFT JOIN categories c ON c.id = t.categoryId
                    WHERE $scopedWhere
                    """.trimIndent(),
                )
                if (categoryId != null) append(" AND t.categoryId = ?")
                append(" AND t.nameKey LIKE ? ORDER BY t.catchup DESC, t.nameKey ASC, t.id ASC LIMIT ? OFFSET ?")
            }
            conn.usePrepared(sql) { stmt ->
                var idx = 1
                if (categoryId != null) stmt.bindLong(idx++, categoryId)
                stmt.bindText(idx++, "%$qNorm%")
                stmt.bindLong(idx++, limit.toLong())
                stmt.bindLong(idx, offset.toLong())
                while (stmt.step()) {
                    val ch = mapChannelRow(stmt, srcNames)
                    channelRamMemo[ch.id] = ch
                    out.add(ch)
                }
            }
        }
        return out
    }

    suspend fun getChannel(channelId: Long): NuvioChannel? {
        val cleanEnabled = stateStore.prefs.value.cleanChannelNames
        channelRamMemo[channelId]?.let { cached ->
            val expectedName = NuvioChannelNames.shown(cached.name, cleanEnabled)
            if (cached.displayName == expectedName) return cached
        }
        return withContext(Dispatchers.IO) {
            val entity = channelDao.getById(channelId) ?: return@withContext null
            val srcNames = loadSourceNames()
            entity.toNuvioChannel(sourceName = srcNames[entity.sourceId]).also {
                channelRamMemo[it.id] = it
            }
        }
    }

    suspend fun getChannelEntity(channelId: Long): ChannelEntity? = withContext(Dispatchers.IO) {
        channelDao.getById(channelId)
    }

    private fun asciiCompactPlId(norm: String): String {
        if (norm.isBlank()) return ""
        val folded = norm.replace('ł', 'l').replace('Ł', 'l')
        val ascii = Normalizer.normalize(folded, Normalizer.Form.NFD)
            .replace(DIACRITICS_RX, "")
            .lowercase(Locale.ROOT)
            .replace(NON_ALNUM_LOWER_RX, "")
        return if (ascii.isEmpty()) "" else "$ascii.pl"
    }

    private suspend fun lookupEpgIdsByNormName(normName: String): List<String> {
        if (normName.isBlank()) return emptyList()
        val out = ArrayList<String>(6)
        db.useReaderConnection { conn ->
            conn.usePrepared(
                """
                SELECT epgChannelId
                FROM epg_channels
                WHERE normName = ?
                ORDER BY CASE WHEN sourceId < 0 THEN 0 ELSE 1 END,
                         CASE WHEN LOWER(epgChannelId) LIKE '%.pl' THEN 0 ELSE 1 END,
                         id DESC
                LIMIT 6
                """.trimIndent(),
            ) { stmt ->
                stmt.bindText(1, normName)
                while (stmt.step()) {
                    val id = stmt.getText(0).trim()
                    if (id.isNotEmpty()) out.add(id)
                }
            }
        }
        return out
    }

    /** Pobiera programy w oknie czasowym przez BoundedGuideCache (z maskowaniem spoilerow jesli wlaczone). */
    suspend fun loadGuideRow(
        channel: NuvioChannel,
        fromMs: Long,
        toMs: Long,
        withDescription: Boolean = true,
    ): List<NuvioProgramme> = withContext(Dispatchers.IO) {
        if (stateStore.isGuideDisabled(channel.id)) return@withContext emptyList()
        val rawEntity = ChannelEntity(
            id = channel.id,
            sourceId = channel.sourceId,
            categoryId = channel.categoryId,
            name = channel.name,
            logoUrl = channel.logoUrl,
            streamUrl = channel.streamUrl,
            epgChannelId = channel.epgChannelId,
            number = channel.number,
            catchup = channel.catchup,
            catchupDays = channel.catchupDays,
            catchupSource = channel.catchupSource,
            catchupType = channel.catchupType,
        )
        val hideSports = stateStore.prefs.value.hideSportsScores
        channelResolvedEpgId[channel.id]?.let { win ->
            val winLower = win.lowercase(Locale.ROOT)
            val rows = guideCache.cachedGuideRow(rawEntity.copy(epgChannelId = winLower), winLower, fromMs, toMs, withDescription) {
                queryEpgDirect(win, winLower, fromMs, toMs, withDescription)
            }
            return@withContext rows.toNuvioProgrammes(channel.categoryName, channel.logoUrl, hideSports)
                .distinctBy { it.startMs to it.title }
        }

        val candidates = ArrayList<String>(8)
        val seenLower = HashSet<String>(8)
        fun addCandidate(raw: String?) {
            val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return
            val lower = trimmed.lowercase(Locale.ROOT)
            if (candidates.size < 8 && seenLower.add(lower)) {
                candidates.add(trimmed)
            }
        }
        addCandidate(stateStore.effectiveEpgId(channel))
        val nameNorm = EpgMatcher.normalizeForEpg(channel.name)
        if (nameNorm.isNotEmpty()) {
            lookupEpgIdsByNormName(nameNorm).forEach { addCandidate(it) }
            addCandidate(asciiCompactPlId(nameNorm))
        }

        var matchedRows: List<EpgProgrammeEntity> = emptyList()
        for (cand in candidates) {
            val candLower = cand.lowercase(Locale.ROOT)
            val rows = guideCache.cachedGuideRow(rawEntity.copy(epgChannelId = candLower), candLower, fromMs, toMs, withDescription) {
                queryEpgDirect(cand, candLower, fromMs, toMs, withDescription)
            }
            if (rows.isNotEmpty()) {
                channelResolvedEpgId[channel.id] = cand
                matchedRows = rows
                break
            }
        }
        if (matchLogCount.getAndIncrement() < 8) {
            Log.i(TAG, "EPG_MATCH ch='${channel.displayName}' own='${channel.epgChannelId}' norm='$nameNorm' cands=${candidates.take(5)} hits=${matchedRows.size}")
        }
        if (matchedRows.isEmpty()) return@withContext emptyList()
        matchedRows.toNuvioProgrammes(channel.categoryName, channel.logoUrl, hideSports)
            .distinctBy { it.startMs to it.title }
    }

    suspend fun loadCatchupChannelsWithEpg(
        sourceIds: List<Long>,
        nowMs: Long = System.currentTimeMillis(),
        limit: Int = 20,
    ): List<NuvioChannel> = withContext(Dispatchers.IO) {
        if (sourceIds.isEmpty()) return@withContext emptyList()
        stateStore.ensureLoaded()
        val srcNames = loadSourceNames()
        val tidy = router.isTidyViewEnabled()
        val adult = router.isAdultUnlocked()
        val disabledCats = stateStore.disabledCategoryIds.value
        val hiddenChannels = stateStore.hiddenChannelIds.value
        val hlsIds = loadActiveSourcesMeta(sourceIds).filter(::isHlsGdSource).map { it.id }
        val hlsPlCatIds = loadPolishCategoryIds(hlsIds).filter { it !in disabledCats }
        val hlsPlSet = hlsPlCatIds.toHashSet()
        val plCatIds = loadPolishCategoryIds(sourceIds).filter { it !in disabledCats && it !in hlsPlSet }
        val candidates = ArrayList<NuvioChannel>(60)
        val seenIds = HashSet<Long>(60)
        db.useReaderConnection { conn ->
            suspend fun collectCandidates(whereClause: String, orderByClause: String, fetchLimit: Int, filterDisabledCats: Set<Long> = disabledCats) {
                if (candidates.size >= 60) return
                val sql = buildString {
                    append(
                        """
                        SELECT t.id, t.sourceId, t.categoryId, t.name, t.logoUrl, t.streamUrl,
                               t.epgChannelId, t.number, t.catchup, t.catchupDays, t.catchupSource, t.catchupType,
                               c.name AS catName
                        FROM channels t
                        LEFT JOIN categories c ON c.id = t.categoryId
                        WHERE $whereClause AND t.catchup = 1
                        """.trimIndent(),
                    )
                    appendChannelFilters(filterDisabledCats, hiddenChannels, adult, tidy)
                    if (orderByClause.isNotBlank()) append(" ").append(orderByClause)
                    append(" LIMIT ?")
                }
                conn.usePrepared(sql) { stmt ->
                    stmt.bindLong(1, fetchLimit.toLong())
                    while (stmt.step()) {
                        val ch = mapChannelRow(stmt, srcNames)
                        channelRamMemo[ch.id] = ch
                        if (seenIds.add(ch.id)) candidates.add(ch)
                    }
                }
            }
            if (hlsPlCatIds.isNotEmpty()) {
                collectCandidates("t.categoryId IN (${hlsPlCatIds.take(300).joinToString(",")})", "ORDER BY t.sortOrder ASC, t.name ASC", 40, emptySet())
            }
            if (candidates.size < 60 && plCatIds.isNotEmpty()) {
                collectCandidates("t.categoryId IN (${plCatIds.take(300).joinToString(",")})", "ORDER BY t.sortOrder ASC, t.name ASC", 40, emptySet())
            }
            if (candidates.size < 60 && hlsIds.isNotEmpty()) {
                collectCandidates("t.sourceId IN (${hlsIds.joinToString(",")})", "ORDER BY t.sortOrder ASC, t.name ASC", 40)
            }
            if (candidates.size < 40) {
                collectCandidates("t.sourceId IN (${sourceIds.joinToString(",")})", "", 40)
            }
        }
        val out = ArrayList<NuvioChannel>(limit)
        val fromBound = nowMs - 16L * 3_600_000L
        for (ch in candidates) {
            val progs = loadGuideRow(ch, fromBound, nowMs, withDescription = false)
            if (progs.any { it.isPastAt(nowMs) }) {
                out.add(ch)
                if (out.size >= limit) break
            }
        }
        out
    }

    private suspend fun queryEpgDirect(
        epgIdRaw: String,
        epgKeyLower: String,
        fromMs: Long,
        toMs: Long,
        withDescription: Boolean,
    ): List<EpgProgrammeEntity> {
        val keys = if (epgKeyLower == epgIdRaw) listOf(epgKeyLower) else listOf(epgKeyLower, epgIdRaw)
        val lookbackStart = fromMs - 86_400_000L
        val cols = if (withDescription) {
            "id, sourceId, epgChannelId, startMs, stopMs, title, description, categories, year, rating, lengthMin, episode"
        } else {
            "id, sourceId, epgChannelId, startMs, stopMs, title, NULL, categories, year, rating, lengthMin, episode"
        }
        val list = ArrayList<EpgProgrammeEntity>(24)
        db.useReaderConnection { conn ->
            for (k in keys) {
                if (list.isNotEmpty()) break
                conn.usePrepared(
                    """
                    SELECT $cols
                    FROM epg_programmes
                    WHERE epgChannelId = ? AND startMs > ? AND stopMs > ? AND startMs < ?
                    ORDER BY startMs ASC
                    LIMIT 160
                    """.trimIndent(),
                ) { stmt ->
                    stmt.bindText(1, k)
                    stmt.bindLong(2, lookbackStart)
                    stmt.bindLong(3, fromMs)
                    stmt.bindLong(4, toMs)
                    while (stmt.step()) {
                        list.add(
                            EpgProgrammeEntity(
                                id = stmt.getLong(0),
                                sourceId = stmt.getLong(1),
                                epgChannelId = stmt.getText(2),
                                startMs = stmt.getLong(3),
                                stopMs = stmt.getLong(4),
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
        }
        return list
    }

    private suspend fun mapFtsHitsToChannels(
        hits: List<EpgProgrammeEntity>,
        activeSources: List<Long>,
        hideSports: Boolean,
    ): List<Pair<NuvioChannel, NuvioProgramme>> {
        if (hits.isEmpty() || activeSources.isEmpty()) return emptyList()
        val epgKeys = hits.map { it.epgChannelId.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.distinct().take(80)
        if (epgKeys.isEmpty()) return emptyList()
        val channelByEpg = HashMap<String, NuvioChannel>()
        val srcNames = loadSourceNames()
        val hlsIds = loadActiveSourcesMeta(activeSources).filter(::isHlsGdSource).map { it.id }
        val plCatIds = loadPolishCategoryIds(activeSources)
        db.useReaderConnection { conn ->
            val placeholders = epgKeys.joinToString(",") { "?" }
            val scopeParts = ArrayList<String>(2)
            if (hlsIds.isNotEmpty()) scopeParts.add("t.sourceId IN (${hlsIds.joinToString(",")})")
            if (plCatIds.isNotEmpty()) scopeParts.add("t.categoryId IN (${plCatIds.take(300).joinToString(",")})")
            if (scopeParts.isNotEmpty()) {
                conn.usePrepared(
                    """
                    SELECT t.id, t.sourceId, t.categoryId, t.name, t.logoUrl, t.streamUrl,
                           t.epgChannelId, t.number, t.catchup, t.catchupDays, t.catchupSource, t.catchupType,
                           c.name AS catName
                    FROM channels t
                    LEFT JOIN categories c ON c.id = t.categoryId
                    WHERE (${scopeParts.joinToString(" OR ")}) AND LOWER(t.epgChannelId) IN ($placeholders)
                    ORDER BY t.catchup DESC, t.catchupDays DESC, t.id ASC
                    LIMIT 120
                    """.trimIndent(),
                ) { stmt ->
                    epgKeys.forEachIndexed { i, k -> stmt.bindText(i + 1, k) }
                    while (stmt.step()) {
                        val ch = mapChannelRow(stmt, srcNames)
                        channelByEpg.putIfAbsent(ch.guideKey, ch)
                    }
                }
            }
            val srcs = activeSources.joinToString(",")
            conn.usePrepared(
                """
                SELECT t.id, t.sourceId, t.categoryId, t.name, t.logoUrl, t.streamUrl,
                       t.epgChannelId, t.number, t.catchup, t.catchupDays, t.catchupSource, t.catchupType,
                       c.name AS catName
                FROM channels t
                LEFT JOIN categories c ON c.id = t.categoryId
                WHERE t.epgChannelId IN ($placeholders) AND t.sourceId IN ($srcs)
                ORDER BY t.catchup DESC, t.catchupDays DESC, t.id ASC
                LIMIT 120
                """.trimIndent(),
            ) { stmt ->
                epgKeys.forEachIndexed { i, k -> stmt.bindText(i + 1, k) }
                while (stmt.step()) {
                    val ch = mapChannelRow(stmt, srcNames)
                    channelByEpg.putIfAbsent(ch.guideKey, ch)
                }
            }
        }
        val extrasByKey = loadExtrasFor(hits)
        return hits.mapNotNull { prog ->
            val ch = channelByEpg[prog.epgChannelId.trim().lowercase(Locale.ROOT)] ?: return@mapNotNull null
            ch to prog.toNuvioProgramme(
                channelCategory = ch.categoryName,
                channelLogo = ch.logoUrl,
                hideSportsScores = hideSports,
                extra = extrasByKey["${prog.sourceId}|${prog.epgChannelId}|${prog.startMs}"],
            )
        }.distinctBy { Triple(it.first.id, it.second.startMs, it.second.title) }
    }

    suspend fun searchProgrammesFts(
        query: String,
        fromMs: Long,
        toMs: Long,
        limit: Int = 50,
    ): List<Pair<NuvioChannel, NuvioProgramme>> = withContext(Dispatchers.IO) {
        val hits = ftsIndexer.search(query, fromMs, toMs, limit).orEmpty()
        if (hits.isEmpty()) return@withContext emptyList()
        val active = activeSources().map { it.id }
        mapFtsHitsToChannels(hits, active, stateStore.prefs.value.hideSportsScores)
    }

    suspend fun loadShowAirings(
        programme: NuvioProgramme,
        anchorChannel: NuvioChannel,
        nowMs: Long = System.currentTimeMillis(),
        pastDays: Int = 7,
        futureDays: Int = 4,
    ): List<NuvioDetailedAiring> = withContext(Dispatchers.IO) {
        val fromMs = nowMs - pastDays * 86_400_000L
        val toMs = nowMs + futureDays * 86_400_000L
        val targetShowKey = NuvioShowIdentity.normalizeTitle(programme.title)
        val searchTitle = NuvioShowIdentity.showDisplayTitle(programme.title)
        val raw = ArrayList<Pair<NuvioChannel, NuvioProgramme>>(48)
        raw.add(anchorChannel to programme)
        loadGuideRow(anchorChannel, fromMs, toMs, withDescription = true)
            .filter { NuvioShowIdentity.normalizeTitle(it.title) == targetShowKey }
            .forEach { raw.add(anchorChannel to it) }
        if (searchTitle.length >= 2) {
            val hits = ftsIndexer.search(searchTitle, fromMs, toMs, 120).orEmpty()
            val mapped = mapFtsHitsToChannels(
                hits = hits,
                activeSources = activeSources().map { it.id },
                hideSports = stateStore.prefs.value.hideSportsScores,
            )
            mapped.filter { (_, p) ->
                val norm = NuvioShowIdentity.normalizeTitle(p.title)
                norm == targetShowKey || (targetShowKey.length >= 4 && norm.contains(targetShowKey))
            }.forEach { raw.add(it) }
        }
        NuvioShowIdentity.dedupeAndOrderAirings(
            raw = raw,
            nowMs = nowMs,
            isPlayableArchive = { ch, p ->
                ch.catchup && p.stopMs <= nowMs && p.startMs >= nowMs - (ch.catchupDays.coerceAtLeast(7) * 86_400_000L)
            },
        )
    }

    suspend fun loadEveningProgrammes(
        sourceIds: List<Long>,
        nowMs: Long = System.currentTimeMillis(),
        limit: Int = 18,
    ): List<Pair<NuvioChannel, NuvioProgramme>> = withContext(Dispatchers.IO) {
        if (sourceIds.isEmpty()) return@withContext emptyList()
        val cal = java.util.Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(java.util.Calendar.HOUR_OF_DAY, 20)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val evStart = cal.timeInMillis
        val evEnd = evStart + 3L * 3_600_000L
        val channels = loadChannelsWindow(sourceIds, limit = 28)
        val out = ArrayList<Pair<NuvioChannel, NuvioProgramme>>(limit)
        val seenShows = HashSet<String>()
        for (ch in channels) {
            if (out.size >= limit) break
            val row = loadGuideRow(ch, evStart, evEnd, withDescription = true)
            val pick = row.firstOrNull { it.startMs >= evStart - 15 * 60_000L && it.stopMs > nowMs } ?: continue
            val showKey = NuvioShowIdentity.normalizeTitle(pick.title)
            if (showKey.isNotEmpty() && seenShows.add(showKey)) {
                out.add(ch to pick)
            }
        }
        out
    }

    suspend fun loadEpgGenreSample(
        sourceIds: List<Long>,
        genreKeyword: String,
        nowMs: Long = System.currentTimeMillis(),
        limit: Int = 24,
    ): List<Pair<NuvioChannel, NuvioProgramme>> = withContext(Dispatchers.IO) {
        val fromMs = nowMs - 3L * 86_400_000L
        val toMs = nowMs + 2L * 86_400_000L
        val hits = ftsIndexer.search(genreKeyword, fromMs, toMs, limit).orEmpty()
        mapFtsHitsToChannels(hits, sourceIds, stateStore.prefs.value.hideSportsScores)
    }

    suspend fun findEpgCandidatesForChannel(channelName: String): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        val clean = channelName.replace(Regex("""\b(HD|FHD|UHD|4K|PL|RAW|HEVC)\b""", RegexOption.IGNORE_CASE), "")
            .trim()
        val token = clean.split(' ').firstOrNull { it.length >= 2 } ?: return@withContext emptyList()
        val out = ArrayList<Pair<String, String>>(12)
        db.useReaderConnection { conn ->
            conn.usePrepared(
                """
                SELECT DISTINCT epgChannelId, name
                FROM channels
                WHERE epgChannelId IS NOT NULL AND epgChannelId != '' AND LOWER(name) LIKE ?
                LIMIT 12
                """.trimIndent(),
            ) { stmt ->
                stmt.bindText(1, "%${token.lowercase()}%")
                while (stmt.step()) {
                    out.add(stmt.getText(0) to stmt.getText(1))
                }
            }
        }
        out
    }

    suspend fun findAiringsForTitle(
        title: String,
        fromMs: Long,
        toMs: Long,
        limit: Int = 40,
    ): List<NuvioAiring> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cleanTitle = NuvioTitleNormalizer.baseSeriesTitle(title)
        val rawHits = searchProgrammesFts(cleanTitle, fromMs, toMs, limit)
        rawHits.mapNotNull { (ch, p) ->
            val live = p.isLiveAt(now)
            val arch = p.isPastAt(now) && ch.catchup
            if (p.isPastAt(now) && !arch) null
            else NuvioAiring(ch, p, isLive = live, isArchive = arch)
        }
    }

    suspend fun resolveVodMatch(programme: NuvioProgramme): VodMatch? =
        runCatching { vodMatcher.resolveVodMatch(programme) }
            .onFailure { Log.w(TAG, "vodMatcher: ${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull()

    suspend fun loadSameCategoryArchiveTiles(
        currentChannel: NuvioChannel,
        nowMs: Long,
        limit: Int = 12,
    ): List<NuvioTile> = withContext(Dispatchers.IO) {
        val catId = currentChannel.categoryId ?: return@withContext emptyList()
        val chs = loadChannelsWindow(
            sourceIds = listOf(currentChannel.sourceId),
            categoryId = catId,
            limit = 40,
            respectDisabledCategories = false,
        ).filter { it.id != currentChannel.id && it.catchup }
        val out = ArrayList<NuvioTile>(limit)
        for (ch in chs) {
            if (out.size >= limit) break
            val progs = loadGuideRow(ch, nowMs - 6 * 3_600_000L, nowMs, withDescription = false)
            val past = progs.lastOrNull { it.isPastAt(nowMs) } ?: continue
            out.add(NuvioTile(ch, past, NuvioTileMark.ARCHIVE))
        }
        out
    }

    private suspend fun loadSourceNames(): Map<Long, String> {
        if (sourceNamesMemo.isNotEmpty()) return sourceNamesMemo
        val all = sourceDao.getAllOnce()
        all.forEach { sourceNamesMemo[it.id] = it.name }
        return sourceNamesMemo
    }

    private fun mapChannelRow(stmt: androidx.sqlite.SQLiteStatement, srcNames: Map<Long, String>): NuvioChannel {
        val sid = stmt.getLong(1)
        val rawName = stmt.getText(3)
        val cleanEnabled = stateStore.prefs.value.cleanChannelNames
        return NuvioChannel(
            id = stmt.getLong(0),
            sourceId = sid,
            categoryId = if (stmt.isNull(2)) null else stmt.getLong(2),
            name = rawName,
            displayName = NuvioChannelNames.shown(rawName, cleanEnabled),
            logoUrl = if (stmt.isNull(4)) null else stmt.getText(4),
            streamUrl = stmt.getText(5),
            epgChannelId = if (stmt.isNull(6)) null else stmt.getText(6),
            number = if (stmt.isNull(7)) null else stmt.getLong(7).toInt(),
            catchup = stmt.getLong(8) != 0L,
            catchupDays = stmt.getLong(9).toInt(),
            catchupSource = if (stmt.isNull(10)) null else stmt.getText(10),
            catchupType = if (stmt.isNull(11)) null else stmt.getText(11),
            categoryName = if (stmt.isNull(12)) null else stmt.getText(12),
            sourceName = srcNames[sid],
        )
    }

    private fun ChannelEntity.toNuvioChannel(sourceName: String?): NuvioChannel {
        val cleanEnabled = stateStore.prefs.value.cleanChannelNames
        return NuvioChannel(
            id = id,
            sourceId = sourceId,
            categoryId = categoryId,
            name = name,
            displayName = NuvioChannelNames.shown(name, cleanEnabled),
            logoUrl = displayLogoUrl,
            streamUrl = streamUrl,
            epgChannelId = epgChannelId,
            number = number,
            catchup = catchup,
            catchupDays = catchupDays,
            catchupSource = catchupSource,
            catchupType = catchupType,
            sourceName = sourceName,
        )
    }

    private suspend fun loadExtrasFor(
        rows: List<EpgProgrammeEntity>,
    ): Map<String, ExtHooks.EpgExtraRecord> {
        if (rows.isEmpty()) return emptyMap()
        val pairs = rows.map { Triple(it.sourceId, it.epgChannelId, it.startMs) }
        return runCatching { ExtHooks.epg.loadProgrammeExtras(pairs) }.getOrDefault(emptyMap())
    }

    private suspend fun List<EpgProgrammeEntity>.toNuvioProgrammes(
        channelCategory: String?,
        channelLogo: String?,
        hideSportsScores: Boolean,
    ): List<NuvioProgramme> {
        if (isEmpty()) return emptyList()
        val extras = loadExtrasFor(this)
        return map { row ->
            row.toNuvioProgramme(
                channelCategory = channelCategory,
                channelLogo = channelLogo,
                hideSportsScores = hideSportsScores,
                extra = extras["${row.sourceId}|${row.epgChannelId}|${row.startMs}"],
            )
        }
    }

    private fun EpgProgrammeEntity.toNuvioProgramme(
        channelCategory: String?,
        channelLogo: String? = null,
        hideSportsScores: Boolean,
        extra: ExtHooks.EpgExtraRecord? = null,
    ): NuvioProgramme {
        val cleanDesc = NuvioProgrammeDecorators.cleanHtml(description)
        val cleanTitleBase = NuvioProgrammeDecorators.cleanHtml(title) ?: title
        val sports = NuvioProgrammeDecorators.isSports(cleanTitleBase, channelCategory, cleanDesc)
        val shownTitle = if (sports && hideSportsScores) {
            NuvioProgrammeDecorators.maskSportsText(cleanTitleBase, MASK_SCORE)
        } else cleanTitleBase
        val shownDesc = if (sports && hideSportsScores && cleanDesc != null) {
            NuvioProgrammeDecorators.maskSportsText(cleanDesc, MASK_SCORE)
        } else cleanDesc
        val pltv = XmltvDetailRules.parsePltvDescMeta(cleanDesc)
        val progCats = categories?.split(EpgDetails.CATEGORY_SEPARATOR)
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
            .ifEmpty { listOfNotNull(pltv?.category) }
        val resolvedCategory = progCats.firstOrNull() ?: channelCategory
        val isMovieProg = NuvioEpgCategories.isMovie(cleanTitleBase, resolvedCategory, cleanDesc)
        val resolvedEpisode = if (isMovieProg) {
            null
        } else {
            NuvioTitleNormalizer.extractEpisodeLabel(cleanTitleBase)
                ?: episode?.let { NuvioTitleNormalizer.formatXmltvEpisode(it) }
                ?: pltv?.episode
        }
        val dirList = extra?.directors?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val actList = extra?.actors?.split("|")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        return NuvioProgramme(
            id = id,
            sourceId = sourceId,
            epgChannelId = epgChannelId,
            startMs = startMs,
            stopMs = stopMs,
            title = shownTitle,
            description = shownDesc,
            category = resolvedCategory,
            categories = progCats,
            episodeLabel = resolvedEpisode,
            imageUrl = extra?.iconUrl,
            hasSubtitles = NuvioProgrammeDecorators.hasSubtitles(cleanTitleBase, cleanDesc),
            hasAudioDescription = NuvioProgrammeDecorators.hasAudioDescription(cleanTitleBase, cleanDesc),
            hasSignLanguage = NuvioProgrammeDecorators.hasSignLanguage(cleanTitleBase, cleanDesc),
            isSports = sports,
            year = year ?: pltv?.year,
            ageRating = rating ?: pltv?.ageRating,
            starRating = extra?.starRating ?: pltv?.starRating,
            lengthMin = lengthMin,
            country = extra?.country,
            directors = dirList,
            actors = actList,
            subTitle = extra?.subTitle,
            channelIconUrl = channelLogo,
        )
    }

    companion object {
        private const val TAG = "ForkNuvioRepo"
        private const val MASK_SCORE = "•••"
        private val DIACRITICS_RX = Regex("""\p{Mn}+""")
        private val NON_ALNUM_LOWER_RX = Regex("""[^a-z0-9]""")
    }
}

object NuvioTitleNormalizer {
    private val PAREN_RX = Regex("""\s*\((?:powt\.?|powtórka|powtorka|live|na żywo|na zywo|\d{1,5}|\d{4})\)\s*""", RegexOption.IGNORE_CASE)
    private val EP_SUFFIX_RX = Regex("""\s*[-–,]?\s*(?:odc\.?|odcinek|ep\.?|cz\.?|część|czesc|sez\.?|sezon)\s*\d+(?:\s*/\s*\d+)?\b""", RegexOption.IGNORE_CASE)
    private val S_E_RX = Regex("""\bS(\d{1,2})\s*E(\d{1,3})\b""", RegexOption.IGNORE_CASE)
    private val EP_NUM_RX = Regex("""\((?:odc\.?\s*)?(\d{1,4})\)\s*$""", RegexOption.IGNORE_CASE)
    private val QUALITY_RX = Regex("""\b(HD|FHD|UHD|4K|SD|PL|ENG)\b""", RegexOption.IGNORE_CASE)

    /** Agresywna polska normalizacja tytulu EPG pod TMDB / kaskade okladek. */
    fun baseSeriesTitle(raw: String): String {
        var s = raw
        s = PAREN_RX.replace(s, " ")
        s = EP_SUFFIX_RX.replace(s, "")
        s = S_E_RX.replace(s, "")
        s = QUALITY_RX.replace(s, "")
        return s.replace(Regex("""\s+"""), " ").trim().trimEnd('-', ':', ',', '·')
    }

    fun extractEpisodeLabel(title: String): String? {
        S_E_RX.find(title)?.let { m ->
            return "S${m.groupValues[1].toInt()} · O${m.groupValues[2].toInt()}"
        }
        EP_NUM_RX.find(title)?.let { m ->
            return "O${m.groupValues[1]}"
        }
        return null
    }

    fun formatXmltvEpisode(raw: String): String? {
        val t = raw.trim().takeIf { it.isNotEmpty() } ?: return null
        S_E_RX.find(t)?.let { m ->
            return "S${m.groupValues[1].toInt()} · O${m.groupValues[2].toInt()}"
        }
        val mSpaced = Regex("""^S(\d+)\s+E(\d+)$""", RegexOption.IGNORE_CASE).matchEntire(t)
        if (mSpaced != null) {
            return "S${mSpaced.groupValues[1].toInt()} · O${mSpaced.groupValues[2].toInt()}"
        }
        val mEp = Regex("""^E(\d+)$""", RegexOption.IGNORE_CASE).matchEntire(t)
        if (mEp != null) {
            return "O${mEp.groupValues[1].toInt()}"
        }
        return t
    }

    private val BROADCAST_PREFIX_RX = Regex(
        """^(?:FILM|SERIAL|PREMIERA|DOKUMENT|ANIMACJA|KOMEDIA|DRAMAT|HORROR|THRILLER|REPORTAŻ|REPORTAZ|KINO(?:\s+NOCNE|\s+AKCJI|\s+FAMILIJNE)?|MAGAZYN|SPECJALNY)\s*:\s*""",
        RegexOption.IGNORE_CASE,
    )
    private val TRAILING_ROMAN_OR_NUM_RX = Regex("""\s+(?:[IVX]{1,4}|\d{1,2})\s*$""")

    fun norm(raw: String): String =
        java.text.Normalizer.normalize(raw.lowercase(Locale.ROOT), java.text.Normalizer.Form.NFD)
            .replace(Regex("""\p{M}+"""), "")
            .replace('ł', 'l')
            .replace(Regex("""[^a-z0-9]+"""), " ")
            .trim()

    fun coverSearchQueries(raw: String): List<String> {
        val strippedPrefix = BROADCAST_PREFIX_RX.replace(raw.trim(), "")
        val out = LinkedHashSet<String>(6)
        fun addIfValid(s: String?) {
            val cleaned = s?.replace(Regex("""\s+"""), " ")?.trim()?.trim('-', ':', ',', '·', '|')
            if (!cleaned.isNullOrEmpty() && cleaned.length >= 3) out.add(cleaned)
        }
        val base1 = baseSeriesTitle(strippedPrefix)
        addIfValid(base1)
        val colonLeft = strippedPrefix.split(Regex("""\s[-–—:|]\s|:\s""")).firstOrNull()?.let { baseSeriesTitle(it) }
        addIfValid(colonLeft)
        val noTailNum = colonLeft?.let { TRAILING_ROMAN_OR_NUM_RX.replace(it, "") } ?: TRAILING_ROMAN_OR_NUM_RX.replace(base1, "")
        addIfValid(noTailNum)
        val rawBase = baseSeriesTitle(raw)
        addIfValid(rawBase)
        return out.toList()
    }
}
