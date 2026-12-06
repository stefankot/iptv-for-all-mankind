package pl.iptv.owntv.ext.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.paging.PagingSource
import org.koin.core.context.GlobalContext
import pl.iptv.owntv.ext.sync.SequentialSyncCoordinator
import pl.iptv.owntv.ext.epg.BoundedGuideCache
import pl.iptv.owntv.ext.epg.IncrementalEpgFtsIndexer
import pl.iptv.owntv.ext.memory.PhysicalMemoryRegulator
import pl.iptv.owntv.ext.merge.LiveUnionFindMerger
import pl.iptv.owntv.ext.merge.VodSqlStreamMerger
import pl.iptv.owntv.ext.paging.CatalogKeyset
import pl.iptv.owntv.ext.paging.KeysetCatalogPagingSource
import pl.iptv.owntv.ext.player.FailoverAndArchiveRouter
import pl.iptv.owntv.ext.player.StreamHubBridge
import pl.iptv.owntv.ext.security.KeystoreCredentialVault
import pl.iptv.owntv.ext.sync.HttpConditionalFetcher
import tv.own.owntv.core.database.OwnTVDatabase
import tv.own.owntv.core.database.dao.ProfileDao
import tv.own.owntv.core.database.dao.SourceDao
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.database.entity.ProfileEntity
import tv.own.owntv.core.epg.EpgSourceStore
import tv.own.owntv.core.ext.ExtHooks
import tv.own.owntv.core.repository.EpgRepository
import tv.own.owntv.core.repository.SourceRepository
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.sync.SyncManager
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil

/**
 * ADB-shell-only (`android.permission.DUMP`) automation harness for headless seeding, multi-source
 * sync, and P11 latency/memory verification on physical TV boxes without slow UI clicking.
 */
class ExtAutomationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val cmd = intent?.getStringExtra("cmd")?.trim()?.uppercase() ?: return
        val host = intent.getStringExtra("host")?.takeIf { it.isNotBlank() } ?: DEFAULT_REPLAY_HOST
        val appCtx = context.applicationContext
        // Return immediately so BroadcastQueue never triggers 60s bg ANR; results log via EXT_REPORT.
        scope.launch {
            try {
                when (cmd) {
                    "SEED_REPLAY" -> runSeedReplay(appCtx, host)
                    "SYNC_ALL" -> runSyncAll(appCtx)
                    "BENCH_P11" -> runBenchP11(appCtx)
                    "MERGE_AND_BENCH" -> {
                        val liveMerger = GlobalContext.get().get<LiveUnionFindMerger>()
                        val vodMerger = GlobalContext.get().get<VodSqlStreamMerger>()
                        val ls = liveMerger.rebuildGroups()
                        val (ms, ss) = vodMerger.rebuildVodGroups()
                        writeReport(
                            appCtx,
                            "ext_merge_report.txt",
                            "MERGE_LIVE inputs=${ls.inputChannels} groups=${ls.mergedGroups} failoverGroups=${ls.failoverGroups} ms=${ls.elapsedMs}\n" +
                                "MERGE_MOVIES scanned=${ms.scannedRows} groups=${ms.mergedGroups} ms=${ms.elapsedMs}\n" +
                                "MERGE_SERIES scanned=${ss.scannedRows} groups=${ss.mergedGroups} ms=${ss.elapsedMs}\n" +
                                "STATUS=DONE\n",
                        )
                        runBenchP11(appCtx)
                    }
                    "UI_GOTO" -> {
                        val screen = intent.getStringExtra("screen")?.trim()?.uppercase().orEmpty()
                        val query = intent.getStringExtra("query")?.trim().orEmpty()
                        val channelId = intent.getLongExtra("channel_id", -1L)
                        ExtUiBenchBus.dispatch(
                            ExtUiBenchBus.UiCommand(
                                type = "UI_GOTO",
                                screen = screen,
                                query = query,
                                channelId = channelId,
                            ),
                        )
                        writeReport(
                            appCtx,
                            "ext_ui_goto_report.txt",
                            "STATUS=OK\nSCREEN=$screen\nCHANNEL_ID=$channelId\nQUERY=$query\n",
                        )
                    }
                    "UI_BENCH_DUMP" -> {
                        ExtUiBenchBus.dispatch(ExtUiBenchBus.UiCommand(type = "UI_BENCH_DUMP"))
                        writeReport(appCtx, "ext_ui_bench_report.txt", ExtUiBenchBus.dumpSummary())
                    }
                    "MIGRATE_SOURCES" -> runMigrateSources(appCtx, intent)
                    else -> writeReport(appCtx, "ext_unknown_report.txt", "UNKNOWN_CMD=$cmd\nSTATUS=ERROR\n")
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Command $cmd failed", t)
                val safeMsg = KeystoreCredentialVault.redactSecrets(t.stackTraceToString())
                writeReport(appCtx, "ext_${cmd.lowercase()}_error.txt", "CMD=$cmd\nSTATUS=ERROR\n$safeMsg\n")
            }
        }
    }

    private suspend fun runMigrateSources(ctx: Context, intent: Intent) {
        val serverUrl = intent.getStringExtra("server_url")?.trim()?.trimEnd('/').orEmpty()
        val loginPrefix = intent.getStringExtra("login_prefix")?.trim().orEmpty()
        val password = intent.getStringExtra("password")?.trim().orEmpty()
        val hlsGdUrl = intent.getStringExtra("hlsgd_url")?.trim().orEmpty()
        val epgOvhUrl = intent.getStringExtra("epg_ovh_url")?.trim().orEmpty()
        val oldHost = intent.getStringExtra("old_host")?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() }
            ?: DEFAULT_REPLAY_HOST
        val forceRefreshEpg = intent.getBooleanExtra("refresh_epg", false)

        val koin = GlobalContext.get()
        val db = koin.get<OwnTVDatabase>()
        val sourceDao = koin.get<SourceDao>()
        val syncManager = koin.get<SyncManager>()
        val epgRepo = koin.get<EpgRepository>()
        val epgStore = koin.get<EpgSourceStore>()
        val ftsIndexer = koin.get<IncrementalEpgFtsIndexer>()
        val liveMerger = koin.get<LiveUnionFindMerger>()

        val sb = StringBuilder().appendLine("CMD=MIGRATE_SOURCES")
        val xtreamSuffixes = setOf("trex", "strong", "dream", "dino", "cloud")
        val allSources = sourceDao.getAllOnce()

        if (serverUrl.isNotBlank() && password.isNotBlank()) {
            for (src in allSources) {
                val suffix = src.name.trim().lowercase()
                if (src.type.name == "XTREAM" && suffix in xtreamSuffixes) {
                    val newUser = if (loginPrefix.isNotBlank()) "$loginPrefix.$suffix" else (src.username ?: suffix)
                    val oldBase = src.url.trimEnd('/')
                    val oldCred = "/${src.username.orEmpty()}/${src.password.orEmpty()}/"
                    val newCred = "/$newUser/$password/"
                    val seedCred = "/$suffix/x/"
                    val updated = src.copy(url = serverUrl, username = newUser, password = password)
                    sourceDao.update(updated)
                    db.useWriterConnection { conn ->
                        val bases = listOf(oldBase, oldHost).distinct().filter { it.isNotBlank() && it != serverUrl }
                        val creds = listOf(oldCred, seedCred).distinct().filter { it.length > 2 && it != newCred }
                        listOf(
                            "UPDATE channels SET streamUrl = REPLACE(streamUrl, ?, ?) WHERE sourceId = ?",
                            "UPDATE movies SET streamUrl = REPLACE(streamUrl, ?, ?) WHERE sourceId = ?",
                            "UPDATE episodes SET streamUrl = REPLACE(streamUrl, ?, ?) WHERE seriesId IN (SELECT id FROM series WHERE sourceId = ?)",
                        ).forEach { sql ->
                            for (b in bases) {
                                conn.usePrepared(sql) { stmt ->
                                    stmt.bindText(1, b)
                                    stmt.bindText(2, serverUrl)
                                    stmt.bindLong(3, src.id)
                                    stmt.step()
                                }
                            }
                            for (c in creds) {
                                conn.usePrepared(sql) { stmt ->
                                    stmt.bindText(1, c)
                                    stmt.bindText(2, newCred)
                                    stmt.bindLong(3, src.id)
                                    stmt.step()
                                }
                            }
                        }
                    }
                    sb.appendLine("MIGRATED_XTREAM=${src.name} id=${src.id}")
                }
            }
        }

        if (hlsGdUrl.isNotBlank()) {
            val m3u = allSources.firstOrNull { it.name.equals("hls.gd", ignoreCase = true) || it.type.name == "M3U" }
            if (m3u != null) {
                val updated = m3u.copy(
                    url = hlsGdUrl,
                    epgUrl = epgOvhUrl.takeIf { it.isNotBlank() } ?: m3u.epgUrl,
                )
                sourceDao.update(updated)
                val (res, _) = syncManager.sync(updated, onProgress = { _ -> })
                sb.appendLine("SYNC_HLSGD id=${updated.id} res=${res::class.simpleName}")
                runCatching { liveMerger.rebuildGroups() }
                    .onSuccess { sb.appendLine("REBUILT_LIVE_GROUPS=${it.mergedGroups}") }
            }
        }

        if (epgOvhUrl.isNotBlank()) {
            val epgSources = epgStore.getAll()
            val ovh = epgSources.firstOrNull { it.name.contains("EPG.OVH", ignoreCase = true) }
            val updatedEpg = if (ovh != null) {
                val next = ovh.copy(url = epgOvhUrl)
                epgStore.update(next)
                next
            } else {
                epgStore.ensure("EPG.OVH PLAR", epgOvhUrl)
            }
            var liveProgCount = 0L
            val now = System.currentTimeMillis()
            db.useReaderConnection { conn ->
                conn.usePrepared("SELECT COUNT(*) FROM epg_programmes WHERE startMs > ? AND stopMs > ? AND startMs < ?") { stmt ->
                    stmt.bindLong(1, now - 86_400_000L)
                    stmt.bindLong(2, now - 3_600_000L)
                    stmt.bindLong(3, now + 7_200_000L)
                    if (stmt.step()) liveProgCount = stmt.getLong(0)
                }
            }
            sb.appendLine("EPG_LIVE_WINDOW_BEFORE=$liveProgCount")
            if (forceRefreshEpg || liveProgCount < 50L) {
                val rows = runCatching { epgRepo.refreshUrl(updatedEpg.id, updatedEpg.url, updatedEpg.userAgent) }.getOrElse { -1 }
                val delta = runCatching { ftsIndexer.indexDeltaForSource(updatedEpg.id) }.getOrNull()
                sb.appendLine("EPG_REFRESHED written=$rows ftsAdded=${delta?.addedRows ?: 0}")
            }
        }

        sb.appendLine("STATUS=DONE")
        val redacted = KeystoreCredentialVault.redactSecrets(sb.toString())
        Log.i(TAG, redacted)
        writeReport(ctx, "ext_migrate_report.txt", redacted)
    }

    private suspend fun runSeedReplay(ctx: Context, host: String) {
        val koin = GlobalContext.get()
        val profileDao = koin.get<ProfileDao>()
        val settings = koin.get<SettingsRepository>()
        val sourceDao = koin.get<SourceDao>()
        val sourceRepo = koin.get<SourceRepository>()
        val epgStore = koin.get<EpgSourceStore>()

        val existingProfiles = profileDao.getAllOnce()
        val profile = existingProfiles.firstOrNull() ?: run {
            val id = profileDao.insert(ProfileEntity(name = "JMGO", avatarColor = 0xFF2B6CB0.toInt()))
            profileDao.getAllOnce().first { it.id == id }
        }
        settings.setActiveProfile(profile.id)

        val currentSources = sourceDao.getAllOnce()
        val sb = StringBuilder()
        sb.appendLine("CMD=SEED_REPLAY")
        sb.appendLine("PROFILE_ID=${profile.id}")

        val xtreamLogins = listOf("trex", "strong", "dream", "dino", "cloud")
        xtreamLogins.forEach { login ->
            val exists = currentSources.any { it.name.equals(login, ignoreCase = true) }
            if (!exists) {
                val created = sourceRepo.addXtreamSource(
                    profileId = profile.id,
                    name = login,
                    serverUrl = host,
                    username = login,
                    password = "x",
                )
                sb.appendLine("ADDED_XTREAM=${created.name} id=${created.id}")
            } else {
                sb.appendLine("EXISTS_XTREAM=$login")
            }
        }

        val hlsGdName = "hls.gd"
        val hlsGdUrl = "$host/hlsgd/playlist.m3u8"
        val epgOvhUrl = "$host/epgovh/plar.gz"
        if (currentSources.none { it.name == hlsGdName }) {
            val m3u = sourceRepo.addM3uSource(
                profileId = profile.id,
                name = hlsGdName,
                url = hlsGdUrl,
                epgUrl = epgOvhUrl,
            )
            sb.appendLine("ADDED_M3U=${m3u.name} id=${m3u.id}")
        } else {
            sb.appendLine("EXISTS_M3U=$hlsGdName")
        }

        val epgSrc = epgStore.ensure("EPG.OVH PLAR", epgOvhUrl)
        sb.appendLine("EPG_SOURCE_ID=${epgSrc.id}")
        sb.appendLine("STATUS=DONE")
        writeReport(ctx, "ext_seed_report.txt", KeystoreCredentialVault.redactSecrets(sb.toString()))
    }

    private suspend fun runSyncAll(ctx: Context) {
        if (!syncRunning.compareAndSet(false, true)) {
            Log.w(TAG, "SYNC_ALL already running")
            return
        }
        try {
            val koin = GlobalContext.get()
            val db = koin.get<OwnTVDatabase>()
            val sourceDao = koin.get<SourceDao>()
            val syncManager = koin.get<SyncManager>()
            val epgRepo = koin.get<EpgRepository>()
            val epgStore = koin.get<EpgSourceStore>()
            val liveMerger = koin.get<LiveUnionFindMerger>()
            val vodMerger = koin.get<VodSqlStreamMerger>()
            val ftsIndexer = koin.get<IncrementalEpgFtsIndexer>()
            val memReg = koin.get<PhysicalMemoryRegulator>()

            val sb = StringBuilder()
            val totalT0 = SystemClock.elapsedRealtime()
            sb.appendLine("CMD=SYNC_ALL")
            writeReport(ctx, "ext_sync_report.txt", "CMD=SYNC_ALL\nSTATUS=RUNNING\n")

            val sources = sourceDao.getAllOnce().sortedBy { it.id }
            for (src in sources) {
                val t0 = SystemClock.elapsedRealtime()
                val (res, _) = syncManager.sync(src, onProgress = { _ -> })
                val dt = SystemClock.elapsedRealtime() - t0
                sb.appendLine("SYNC_SOURCE id=${src.id} name=${src.name} type=${src.type} ms=$dt result=${res::class.simpleName}")
                writeReport(ctx, "ext_sync_report.txt", KeystoreCredentialVault.redactSecrets(sb.toString() + "STATUS=RUNNING\n"))
            }

            // Sync EPG sources (both M3U xmltv + standalone EpgSourceStore)
            val epgSources = epgStore.getAll()
            for (es in epgSources) {
                val t0 = SystemClock.elapsedRealtime()
                val rows = runCatching { epgRepo.refreshUrl(es.id, es.url, es.userAgent) }.getOrElse { -1 }
                val dt = SystemClock.elapsedRealtime() - t0
                sb.appendLine("SYNC_EPG storeId=${es.id} written=$rows ms=$dt")
                val delta = ftsIndexer.indexDeltaForSource(es.id)
                sb.appendLine("EPG_FTS_DELTA storeId=${es.id} added=${delta.addedRows} skippedPlaceholders=${delta.skippedPlaceholders} ms=${delta.elapsedMs}")
            }

            // Also sync per-source XMLTV guides sequentially for Xtream sources if any
            for (src in sources.filter { it.type.name == "XTREAM" }) {
                val t0 = SystemClock.elapsedRealtime()
                val rows = runCatching { epgRepo.refresh(src) }.getOrElse { -1 }
                val dt = SystemClock.elapsedRealtime() - t0
                sb.appendLine("SYNC_SRC_EPG sourceId=${src.id} name=${src.name} written=$rows ms=$dt")
                val delta = ftsIndexer.indexDeltaForSource(src.id)
                sb.appendLine("EPG_FTS_DELTA sourceId=${src.id} added=${delta.addedRows} skippedPlaceholders=${delta.skippedPlaceholders} ms=${delta.elapsedMs}")
            }

            val liveStats = liveMerger.rebuildGroups()
            sb.appendLine("MERGE_LIVE inputs=${liveStats.inputChannels} groups=${liveStats.mergedGroups} failoverGroups=${liveStats.failoverGroups} ms=${liveStats.elapsedMs}")

            val (movStats, serStats) = vodMerger.rebuildVodGroups()
            sb.appendLine("MERGE_MOVIES scanned=${movStats.scannedRows} groups=${movStats.mergedGroups} ms=${movStats.elapsedMs}")
            sb.appendLine("MERGE_SERIES scanned=${serStats.scannedRows} groups=${serStats.mergedGroups} ms=${serStats.elapsedMs}")

            val counts = readDbCounts(ctx, db)
            sb.appendLine(counts)
            val snap = memReg.snapshot(ctx)
            sb.appendLine("MEM_TIER=${snap.tier} totalMb=${snap.totalBytes / 1048576} availMb=${snap.availableBytes / 1048576} psiSome=${snap.psi.someAvg10}")
            sb.appendLine("TOTAL_SYNC_ALL_MS=${SystemClock.elapsedRealtime() - totalT0}")
            sb.appendLine("STATUS=DONE")
            writeReport(ctx, "ext_sync_report.txt", KeystoreCredentialVault.redactSecrets(sb.toString()))
        } finally {
            syncRunning.set(false)
        }
    }

    private suspend fun runBenchP11(ctx: Context) {
        val koin = GlobalContext.get()
        val db = koin.get<OwnTVDatabase>()
        val guideCache = koin.get<BoundedGuideCache>()
        val ftsIndexer = koin.get<IncrementalEpgFtsIndexer>()
        val router = koin.get<FailoverAndArchiveRouter>()
        val memReg = koin.get<PhysicalMemoryRegulator>()
        val vault = koin.get<KeystoreCredentialVault>()
        val httpCond = koin.get<HttpConditionalFetcher>()
        val syncCoord = koin.get<SequentialSyncCoordinator>()

        syncCoord.checkpointWalIfIdle()

        val sb = StringBuilder()
        sb.appendLine("CMD=BENCH_P11")
        sb.appendLine(readDbCounts(ctx, db))

        // 1. Keyset category pagination benchmark (50 iterations) + EXPLAIN QUERY PLAN
        val chTimes = ArrayList<Long>(50)
        var cursor: CatalogKeyset? = null
        repeat(50) {
            val t0 = SystemClock.elapsedRealtime()
            val page = KeysetCatalogPagingSource.queryKeysetPage(
                db = db,
                mediaType = "LIVE",
                table = "channels",
                categoryId = null,
                cursor = cursor,
                limit = 60,
                tidyView = true,
                includeAdult = false,
            )
            chTimes.add(SystemClock.elapsedRealtime() - t0)
            cursor = page.lastOrNull()?.let { CatalogKeyset(it.nameKey, it.id) }
        }
        sb.appendLine("P11_CATEGORY_KEYSET_CH_P50_MS=${percentile(chTimes, 50)} P95_MS=${percentile(chTimes, 95)} MAX_MS=${chTimes.maxOrNull()}")

        val movTimes = ArrayList<Long>(50)
        var mCursor: CatalogKeyset? = null
        repeat(50) {
            val t0 = SystemClock.elapsedRealtime()
            val page = KeysetCatalogPagingSource.queryKeysetPage(
                db = db,
                mediaType = "MOVIE",
                table = "movies",
                categoryId = null,
                cursor = mCursor,
                limit = 60,
                tidyView = true,
                includeAdult = false,
            )
            movTimes.add(SystemClock.elapsedRealtime() - t0)
            mCursor = page.lastOrNull()?.let { CatalogKeyset(it.nameKey, it.id) }
        }
        sb.appendLine("P11_CATEGORY_KEYSET_MOV_P50_MS=${percentile(movTimes, 50)} P95_MS=${percentile(movTimes, 95)} MAX_MS=${movTimes.maxOrNull()}")

        // 2. Search p95 (channels_fts + movies_fts + ext_epg_fts, 50 iterations)
        val searchTerms = listOf("TVP", "Polsat", "TVN", "Sport", "News", "HBO", "Canal", "Euro", "Film", "Discovery")
        val ftsSearchTimes = ArrayList<Long>(50)
        val chFtsTimes = ArrayList<Long>(50)
        val movFtsTimes = ArrayList<Long>(50)
        val epgFtsTimes = ArrayList<Long>(50)
        val now = System.currentTimeMillis()
        repeat(50) { idx ->
            val q = searchTerms[idx % searchTerms.size]
            val t0 = SystemClock.elapsedRealtime()
            db.useReaderConnection { conn ->
                conn.usePrepared("SELECT docid, name FROM channels_fts WHERE name MATCH ? LIMIT 40") { stmt ->
                    stmt.bindText(1, "$q*")
                    while (stmt.step()) { /* drain */ }
                }
                val tCh = SystemClock.elapsedRealtime()
                chFtsTimes.add(tCh - t0)
                conn.usePrepared("SELECT docid, name FROM movies_fts WHERE name MATCH ? LIMIT 40") { stmt ->
                    stmt.bindText(1, "$q*")
                    while (stmt.step()) { /* drain */ }
                }
                val tMov = SystemClock.elapsedRealtime()
                movFtsTimes.add(tMov - tCh)
            }
            val tEpg0 = SystemClock.elapsedRealtime()
            ftsIndexer.search(q, now - 3_600_000L, now + 86_400_000L, 40)
            val tEpg1 = SystemClock.elapsedRealtime()
            epgFtsTimes.add(tEpg1 - tEpg0)
            ftsSearchTimes.add(tEpg1 - t0)
        }
        sb.appendLine(
            "P11_SEARCH_ALL_FTS_P50_MS=${percentile(ftsSearchTimes, 50)} P95_MS=${percentile(ftsSearchTimes, 95)} MAX_MS=${ftsSearchTimes.maxOrNull()} " +
                "CH_P95=${percentile(chFtsTimes, 95)} MOV_P95=${percentile(movFtsTimes, 95)} EPG_P95=${percentile(epgFtsTimes, 95)}",
        )

        // 3. EPG open & BoundedGuideCache (cold + warm across 20 channels)
        val sampleChannels = ArrayList<ChannelEntity>(20)
        db.useReaderConnection { conn ->
            conn.usePrepared(
                "SELECT id, sourceId, name, epgChannelId, streamUrl, catchup, catchupDays FROM channels WHERE epgChannelId IS NOT NULL LIMIT 20",
            ) { s ->
                while (s.step()) {
                    sampleChannels.add(
                        ChannelEntity(
                            id = s.getLong(0),
                            sourceId = s.getLong(1),
                            name = s.getText(2),
                            epgChannelId = if (s.isNull(3)) null else s.getText(3),
                            streamUrl = s.getText(4),
                            catchup = s.getLong(5) != 0L,
                            catchupDays = s.getLong(6).toInt(),
                        ),
                    )
                }
            }
        }
        guideCache.invalidateAll()
        val coldEpgTimes = ArrayList<Long>(20)
        val warmEpgTimes = ArrayList<Long>(20)
        val epgFrom = now - 3_600_000L
        val epgTo = now + 21_600_000L
        for (ch in sampleChannels) {
            val loader: suspend () -> List<EpgProgrammeEntity> = {
                val list = ArrayList<EpgProgrammeEntity>()
                db.useReaderConnection { conn ->
                    conn.usePrepared(
                        "SELECT id, sourceId, epgChannelId, startMs, stopMs, title FROM epg_programmes WHERE epgChannelId = ? AND stopMs > ? AND startMs < ? ORDER BY startMs ASC LIMIT 40",
                    ) { st ->
                        st.bindText(1, (ch.epgChannelId ?: "").lowercase())
                        st.bindLong(2, epgFrom)
                        st.bindLong(3, epgTo)
                        while (st.step()) {
                            list.add(
                                EpgProgrammeEntity(
                                    id = st.getLong(0),
                                    sourceId = st.getLong(1),
                                    epgChannelId = st.getText(2),
                                    startMs = st.getLong(3),
                                    stopMs = st.getLong(4),
                                    title = st.getText(5),
                                ),
                            )
                        }
                    }
                }
                list
            }
            val t0 = SystemClock.elapsedRealtime()
            guideCache.cachedGuideRow(ch, ch.epgChannelId, epgFrom, epgTo, false, loader)
            coldEpgTimes.add(SystemClock.elapsedRealtime() - t0)

            val t1 = SystemClock.elapsedRealtime()
            guideCache.cachedGuideRow(ch, ch.epgChannelId, epgFrom, epgTo, false, loader)
            warmEpgTimes.add(SystemClock.elapsedRealtime() - t1)
        }
        sb.appendLine("P11_EPG_COLD_P50_MS=${percentile(coldEpgTimes, 50)} P95_MS=${percentile(coldEpgTimes, 95)}")
        sb.appendLine("P11_EPG_WARM_P50_MS=${percentile(warmEpgTimes, 50)} P95_MS=${percentile(warmEpgTimes, 95)} CACHE_BYTES=${guideCache.currentCacheBytes()}")

        // 4. Failover & hls.gd catch-up check
        val a502First = router.onStreamError(999L, 502, 1)
        val a502Second = router.onStreamError(999L, 502, 2)
        val a404 = router.onStreamError(998L, 404, 1)
        val hlsSampleId = db.useReaderConnection { conn ->
            conn.usePrepared("SELECT channel_id FROM ext_failover_group_channels WHERE is_hlsgd = 1 LIMIT 1") {
                if (it.step()) it.getLong(0) else -1L
            }
        }
        val foChainSize = if (hlsSampleId > 0) router.loadFailoverChain(hlsSampleId).size else 0
        val nextFo = if (hlsSampleId > 0) router.nextFailoverChannel(hlsSampleId) else null
        val chKeysetLoad = router.keysetChannelPaging(listOf(1L, 2L, 3L, 4L, 5L, 6L), null)
            ?.load(PagingSource.LoadParams.Refresh(null, 60, false))
        val chPageCount = (chKeysetLoad as? PagingSource.LoadResult.Page)?.data?.size ?: -1
        val movKeysetLoad = router.keysetMoviePaging(listOf(1L, 2L, 3L, 4L, 5L, 6L), null)
            ?.load(PagingSource.LoadParams.Refresh(null, 60, false))
        val movPageCount = (movKeysetLoad as? PagingSource.LoadResult.Page)?.data?.size ?: -1
        val ftsDeltaMs = ftsIndexer.indexDeltaForSource(-1L).elapsedMs
        sb.appendLine("FAILOVER_TEST 502_1=$a502First 502_2=$a502Second 404=$a404 hlsGdSampleId=$hlsSampleId chainLen=$foChainSize nextFailoverId=${nextFo?.id ?: -1} keysetLive=$chPageCount keysetMov=$movPageCount epgFtsDeltaMs=$ftsDeltaMs")

        // 5. Keystore AES-GCM & StreamHub ring self-check
        val secretSample = "user=trex_secret&password=my_secret_pw"
        val enc = vault.encrypt(secretSample)
        val dec = vault.decrypt(enc)
        val ring = StreamHubBridge()
        val payload = ByteArray(1024) { 0x47 }
        ring.write(payload)
        sb.appendLine("SECURITY_TEST keystoreOk=${dec == secretSample && enc.startsWith("v1:")} ringAvail=${ring.availableBytes()} ringCap=${ring.capacityBytes} etag304Count=${httpCond.notModifiedCount.get()}")

        // 6. Memory telemetry
        val snap = memReg.snapshot(ctx)
        val rt = Runtime.getRuntime()
        val javaUsedMb = (rt.totalMemory() - rt.freeMemory()) / 1048576.0
        val nativeMb = Debug.getNativeHeapAllocatedSize() / 1048576.0
        sb.appendLine(
            "MEM_SNAPSHOT tier=${snap.tier} javaUsedMb=${"%.1f".format(javaUsedMb)} nativeAllocMb=${"%.1f".format(nativeMb)} psiSome=${snap.psi.someAvg10} sqliteCacheKb=${snap.sqliteCacheKb} coilCapMb=${snap.coilCacheBytes / 1048576}",
        )
        sb.appendLine("STATUS=DONE")
        writeReport(ctx, "ext_bench_report.txt", KeystoreCredentialVault.redactSecrets(sb.toString()))
    }

    private suspend fun readDbCounts(ctx: Context, db: OwnTVDatabase): String {
        val dbFile = ctx.getDatabasePath(OwnTVDatabase.NAME)
        val walFile = File("${dbFile.absolutePath}-wal")
        var ch = 0L; var mov = 0L; var ser = 0L; var epg = 0L; var fts = 0L; var liveGrp = 0L; var vodGrp = 0L; var foGrp = 0L
        db.useReaderConnection { conn ->
            suspend fun count(sql: String): Long = conn.usePrepared(sql) { if (it.step()) it.getLong(0) else 0L }
            ch = count("SELECT COUNT(*) FROM channels")
            mov = count("SELECT COUNT(*) FROM movies")
            ser = count("SELECT COUNT(*) FROM series")
            epg = count("SELECT COUNT(*) FROM epg_programmes")
            fts = runCatching { count("SELECT COALESCE(SUM(indexed_rows), 0) FROM ext_epg_fts_state") }.getOrDefault(0L)
            liveGrp = runCatching { count("SELECT COUNT(*) FROM ext_group WHERE media_type='LIVE'") }.getOrDefault(0L)
            vodGrp = runCatching { count("SELECT COUNT(*) FROM ext_group WHERE media_type!='LIVE'") }.getOrDefault(0L)
            foGrp = runCatching { count("SELECT COUNT(*) FROM ext_failover_groups") }.getOrDefault(0L)
        }
        val dbMb = dbFile.length() / (1024.0 * 1024.0)
        val walMb = walFile.length() / (1024.0 * 1024.0)
        return "DB_STATS dbMb=${"%.2f".format(dbMb)} walMb=${"%.2f".format(walMb)} channels=$ch movies=$mov series=$ser epg=$epg extEpgFts=$fts liveGroups=$liveGrp vodGroups=$vodGrp failoverGroups=$foGrp"
    }

    private fun percentile(values: List<Long>, p: Int): Long {
        if (values.isEmpty()) return 0L
        val sorted = values.sorted()
        val idx = ((ceil(sorted.size * (p / 100.0))).toInt() - 1).coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }

    private fun writeReport(ctx: Context, fileName: String, content: String) {
        val dir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        runCatching { File(dir, fileName).writeText(content, Charsets.UTF_8) }
        content.lineSequence().filter { it.isNotBlank() }.forEach { line ->
            Log.i("EXT_REPORT", "$fileName| $line")
        }
    }

    companion object {
        private const val TAG = "ExtAutoReceiver"
        private const val DEFAULT_REPLAY_HOST = "http://192.168.31.104:8765"
        private val syncRunning = AtomicBoolean(false)
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
