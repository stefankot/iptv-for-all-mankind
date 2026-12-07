package tv.own.owntv.core.ext

import android.content.Context
import androidx.paging.PagingSource
import okhttp3.Request
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.player.PlayerBudget

/**
 * Thin SPI contract allowing the isolated `:ext` module to augment OwnTV_Core and OwnTV
 * without introducing any reverse module dependency or Room schema bumps.
 */
object ExtHooks {
    enum class FailoverAction {
        NONE,
        RELOAD_ONCE_700MS,
        SWITCH_MEMBER,
    }

    interface MemoryRegulatorHook {
        fun computePlayerBudget(context: Context): PlayerBudget? = null
        fun imageCacheBytes(context: Context, heapBytes: Long, lowRam: Boolean): Long? = null
        fun sqliteCacheKb(context: Context): Int? = null
        fun allowThumbnails(context: Context): Boolean = true
        fun isPlaybackActive(): Boolean = false
        fun setPlaybackActive(active: Boolean) = Unit
        fun onBeforePlaybackStart() = Unit
    }

    interface SyncCoordinatorHook {
        suspend fun <T> withSerializedSync(sourceId: Long, block: suspend () -> T): T = block()
        fun phaseConcurrency(): Int = 3
        fun batchSize(fresh: Boolean, defaultSize: Int): Int = defaultSize
        fun allowNonEmptyBulkDrop(): Boolean = false
        suspend fun onSourceSynced(sourceId: Long) = Unit
        suspend fun checkpointWalIfIdle() = Unit
    }

    interface HttpConditionalHook {
        fun beforeRequest(url: String, builder: Request.Builder) = Unit
        fun onResponse(url: String, code: Int, etag: String?, lastModified: String?) = Unit
        fun shouldAbortRefreshOnStatus(code: Int): Boolean =
            code == 404 || code == 405 || code == 501 || code == 502
        fun skipUncompressedEpgCache(context: Context): Boolean = false
    }

    data class EpgExtraRecord(
        val sourceId: Long,
        val epgChannelId: String,
        val startMs: Long,
        val iconUrl: String? = null,
        val starRating: String? = null,
        val country: String? = null,
        val directors: String? = null,
        val actors: String? = null,
        val subTitle: String? = null,
    )

    interface EpgExtHook {
        fun acceptProgrammeTitle(title: String): Boolean = true
        fun filterDescription(storeId: Long, description: String?): String? = description
        fun onTrimMemory(level: Int) = Unit
        suspend fun onEpgSynced(epgSourceId: Long) = Unit
        suspend fun hasExtrasForSource(sourceId: Long): Boolean = true
        suspend fun storeProgrammeExtras(records: List<EpgExtraRecord>) = Unit
        suspend fun loadProgrammeExtras(
            pairs: List<Triple<Long, String, Long>>,
        ): Map<String, EpgExtraRecord> = emptyMap()
        suspend fun clearSourceExtras(sourceId: Long) = Unit
        suspend fun searchEpgFts(query: String, fromMs: Long, toMs: Long, limit: Int): List<EpgProgrammeEntity>? = null
        suspend fun cachedGuideRow(
            channel: ChannelEntity,
            epgKey: String?,
            from: Long,
            to: Long,
            withText: Boolean,
            loader: suspend () -> List<EpgProgrammeEntity>,
        ): List<EpgProgrammeEntity> = loader()
    }

    interface ArchiveFailoverHook {
        suspend fun resolvePreferredArchiveUrl(
            channel: ChannelEntity,
            programme: EpgProgrammeEntity,
            defaultResolver: suspend () -> String?,
        ): String? = defaultResolver()

        fun onStreamError(channelId: Long, httpCode: Int, attempt: Int): FailoverAction = FailoverAction.NONE
        suspend fun nextFailoverChannel(channelId: Long): ChannelEntity? = null
    }

    interface CatalogFilterHook {
        fun isTidyViewEnabled(): Boolean = false
        fun isAdultUnlocked(): Boolean = false
        fun failoverMembersFor(channelId: Long): List<Long> = emptyList()
        fun keysetChannelPaging(sourceIds: List<Long>, categoryId: Long?): PagingSource<Int, ChannelEntity>? = null
        fun keysetMoviePaging(sourceIds: List<Long>, categoryId: Long?): PagingSource<Int, MovieEntity>? = null
    }

    @Volatile var memory: MemoryRegulatorHook = object : MemoryRegulatorHook {}
    @Volatile var sync: SyncCoordinatorHook = object : SyncCoordinatorHook {}
    @Volatile var http: HttpConditionalHook = object : HttpConditionalHook {}
    @Volatile var epg: EpgExtHook = object : EpgExtHook {}
    @Volatile var archiveFailover: ArchiveFailoverHook = object : ArchiveFailoverHook {}
    @Volatile var catalog: CatalogFilterHook = object : CatalogFilterHook {}
}
