package pl.iptv.owntv.ext.di

import androidx.room.RoomDatabase
import org.koin.android.ext.koin.androidContext
import org.koin.core.Koin
import org.koin.dsl.bind
import org.koin.dsl.module
import pl.iptv.owntv.ext.backup.DriveSyncAdapter
import pl.iptv.owntv.ext.db.ExtSchemaCallback
import pl.iptv.owntv.ext.epg.BoundedGuideCache
import pl.iptv.owntv.ext.epg.ExtEpgExtraStore
import pl.iptv.owntv.ext.epg.IncrementalEpgFtsIndexer
import pl.iptv.owntv.ext.memory.PhysicalMemoryRegulator
import pl.iptv.owntv.ext.merge.LiveUnionFindMerger
import pl.iptv.owntv.ext.merge.VodSqlStreamMerger
import pl.iptv.owntv.ext.player.FailoverAndArchiveRouter
import pl.iptv.owntv.ext.player.StreamHubBridge
import pl.iptv.owntv.ext.security.KeystoreCredentialVault
import pl.iptv.owntv.ext.sync.HttpConditionalFetcher
import pl.iptv.owntv.ext.sync.SequentialSyncCoordinator
import tv.own.owntv.core.database.OwnTVDatabase
import tv.own.owntv.core.ext.ExtHooks

val extModule = module {
    single { PhysicalMemoryRegulator(androidContext()) }
    single { KeystoreCredentialVault() }
    single { ExtSchemaCallback(get()) } bind RoomDatabase.Callback::class

    single { HttpConditionalFetcher(get(), dbProvider = { getOrNull<OwnTVDatabase>() }) }
    single { SequentialSyncCoordinator(get(), dbProvider = { getOrNull<OwnTVDatabase>() }) }
    single { LiveUnionFindMerger(dbProvider = { getOrNull<OwnTVDatabase>() }) }
    single { VodSqlStreamMerger(dbProvider = { getOrNull<OwnTVDatabase>() }) }
    single { IncrementalEpgFtsIndexer(dbProvider = { getOrNull<OwnTVDatabase>() }) }
    single { ExtEpgExtraStore(dbProvider = { getOrNull<OwnTVDatabase>() }) }
    single { BoundedGuideCache(get(), dbProvider = { getOrNull<OwnTVDatabase>() }, ftsIndexer = get(), extraStore = get()) }
    single { FailoverAndArchiveRouter(dbProvider = { getOrNull<OwnTVDatabase>() }) }
    single { StreamHubBridge() }
    single { DriveSyncAdapter(dbProvider = { getOrNull<OwnTVDatabase>() }, vault = get(), router = get()) }
}

object ExtBootstrap {
    fun install(koin: Koin, onClearImageCache: (() -> Unit)? = null) {
        val mem = koin.get<PhysicalMemoryRegulator>()
        mem.onClearImageCache = onClearImageCache
        val http = koin.get<HttpConditionalFetcher>()
        val sync = koin.get<SequentialSyncCoordinator>()
        val epg = koin.get<BoundedGuideCache>()
        val router = koin.get<FailoverAndArchiveRouter>()

        ExtHooks.memory = mem
        ExtHooks.http = http
        ExtHooks.sync = sync
        ExtHooks.epg = epg
        ExtHooks.archiveFailover = router
        ExtHooks.catalog = router
    }
}
