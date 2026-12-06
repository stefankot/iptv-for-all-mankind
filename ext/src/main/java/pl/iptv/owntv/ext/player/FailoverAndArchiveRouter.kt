package pl.iptv.owntv.ext.player

import androidx.paging.PagingSource
import androidx.room.useReaderConnection
import pl.iptv.owntv.ext.paging.ExtKeysetChannelPagingSource
import pl.iptv.owntv.ext.paging.ExtKeysetMoviePagingSource
import tv.own.owntv.core.database.OwnTVDatabase
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.ext.ExtHooks
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Two-stage failover policy (1x auto-reload after 700ms on HTTP 502 / transient errors, immediate
 * failover member switch on HTTP 404/403/410; NuvioPlusIPTV S5 pattern), prioritized `hls.gd`
 * catch-up routing, and Tidy View / Adult lock filter state.
 */
class FailoverAndArchiveRouter(
    private val dbProvider: () -> OwnTVDatabase?,
) : ExtHooks.ArchiveFailoverHook, ExtHooks.CatalogFilterHook {

    private val reloadAttempts = ConcurrentHashMap<Long, Int>()
    private val triedFailoverIds = Collections.newSetFromMap(ConcurrentHashMap<Long, Boolean>())
    private val tidyViewEnabled = AtomicBoolean(true)
    private val adultUnlocked = AtomicBoolean(false)

    private val routingGuard = ThreadLocal.withInitial { false }

    fun setTidyViewEnabled(enabled: Boolean) {
        tidyViewEnabled.set(enabled)
    }

    override fun isTidyViewEnabled(): Boolean = tidyViewEnabled.get()

    fun setAdultUnlocked(unlocked: Boolean) {
        adultUnlocked.set(unlocked)
    }

    override fun isAdultUnlocked(): Boolean = adultUnlocked.get()

    override fun onStreamError(channelId: Long, httpCode: Int, attempt: Int): ExtHooks.FailoverAction {
        return when (httpCode) {
            502, 503, 504 -> {
                val count = reloadAttempts.getOrDefault(channelId, 0)
                if (count == 0) {
                    reloadAttempts[channelId] = 1
                    ExtHooks.FailoverAction.RELOAD_ONCE_700MS
                } else {
                    reloadAttempts.remove(channelId)
                    ExtHooks.FailoverAction.SWITCH_MEMBER
                }
            }
            403, 404, 410 -> {
                reloadAttempts.remove(channelId)
                ExtHooks.FailoverAction.SWITCH_MEMBER
            }
            else -> ExtHooks.FailoverAction.NONE
        }
    }

    fun resetAttempts(channelId: Long) {
        reloadAttempts.remove(channelId)
    }

    override suspend fun resolvePreferredArchiveUrl(
        channel: ChannelEntity,
        programme: EpgProgrammeEntity,
        defaultResolver: suspend () -> String?,
    ): String? {
        if (routingGuard.get() == true || isHlsGd(channel.streamUrl)) {
            return defaultResolver()
        }
        val preferred = findHlsGdCatchupSibling(channel.id)
        if (preferred != null && preferred.id != channel.id) {
            routingGuard.set(true)
            try {
                // Build catch-up URL against the prioritized hls.gd sibling when present.
                val siblingResult = buildHlsGdArchiveUrl(preferred, programme)
                if (siblingResult != null) return siblingResult
            } finally {
                routingGuard.set(false)
            }
        }
        return defaultResolver()
    }

    suspend fun selectArchiveCandidateChannelId(channelId: Long, streamUrl: String): Long {
        if (isHlsGd(streamUrl)) return channelId
        return findHlsGdCatchupSibling(channelId)?.id ?: channelId
    }

    private suspend fun findHlsGdCatchupSibling(channelId: Long): ChannelEntity? {
        val db = dbProvider() ?: return null
        return runCatching {
            db.useReaderConnection { conn ->
                val siblingId = conn.usePrepared(
                    """
                    SELECT fg2.channel_id
                    FROM ext_failover_group_channels fg1
                    JOIN ext_failover_group_channels fg2 ON fg1.group_id = fg2.group_id
                    WHERE fg1.channel_id = ? AND fg2.is_hlsgd = 1 AND (fg2.has_catchup = 1 OR fg2.catchup_days > 0)
                    ORDER BY fg2.catchup_days DESC, fg2.priority ASC
                    LIMIT 1
                    """.trimIndent(),
                ) { stmt ->
                    stmt.bindLong(1, channelId)
                    if (stmt.step()) stmt.getLong(0) else null
                } ?: return@useReaderConnection null

                conn.usePrepared(
                    """
                    SELECT id, sourceId, categoryId, name, streamUrl, epgChannelId, catchup, catchupDays, catchupSource, catchupType
                    FROM channels WHERE id = ? LIMIT 1
                    """.trimIndent(),
                ) { stmt ->
                    stmt.bindLong(1, siblingId)
                    if (!stmt.step()) null
                    else ChannelEntity(
                        id = stmt.getLong(0),
                        sourceId = stmt.getLong(1),
                        categoryId = if (stmt.isNull(2)) null else stmt.getLong(2),
                        name = stmt.getText(3),
                        streamUrl = stmt.getText(4),
                        epgChannelId = if (stmt.isNull(5)) null else stmt.getText(5),
                        catchup = stmt.getLong(6) != 0L,
                        catchupDays = stmt.getLong(7).toInt(),
                        catchupSource = if (stmt.isNull(8)) null else stmt.getText(8),
                        catchupType = if (stmt.isNull(9)) null else stmt.getText(9),
                    )
                }
            }
        }.getOrNull()
    }

    override fun failoverMembersFor(channelId: Long): List<Long> = emptyList()

    override fun keysetChannelPaging(sourceIds: List<Long>, categoryId: Long?): PagingSource<Int, ChannelEntity>? {
        val db = dbProvider() ?: return null
        return ExtKeysetChannelPagingSource(db, sourceIds, categoryId, this)
    }

    override fun keysetMoviePaging(sourceIds: List<Long>, categoryId: Long?): PagingSource<Int, MovieEntity>? {
        val db = dbProvider() ?: return null
        return ExtKeysetMoviePagingSource(db, sourceIds, categoryId, this)
    }

    override suspend fun nextFailoverChannel(channelId: Long): ChannelEntity? {
        triedFailoverIds.add(channelId)
        val chain = loadFailoverChain(channelId)
        val nextId = chain.firstOrNull { it != channelId && it !in triedFailoverIds } ?: run {
            triedFailoverIds.removeAll(chain.toSet())
            return null
        }
        triedFailoverIds.add(nextId)
        val db = dbProvider() ?: return null
        return runCatching {
            db.useReaderConnection { conn ->
                conn.usePrepared(
                    """
                    SELECT id, sourceId, categoryId, name, logoUrl, streamUrl, epgChannelId, number, remoteId, sortOrder, catchup, catchupDays, catchupSource, catchupType
                    FROM channels WHERE id = ? LIMIT 1
                    """.trimIndent(),
                ) { s ->
                    if (!s.step()) null
                    else ChannelEntity(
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
                    )
                }
            }
        }.getOrNull()
    }

    suspend fun loadFailoverChain(channelId: Long): List<Long> {
        val db = dbProvider() ?: return listOf(channelId)
        val list = ArrayList<Long>(8)
        runCatching {
            db.useReaderConnection { conn ->
                conn.usePrepared(
                    """
                    SELECT fg2.channel_id
                    FROM ext_failover_group_channels fg1
                    JOIN ext_failover_group_channels fg2 ON fg1.group_id = fg2.group_id
                    WHERE fg1.channel_id = ?
                    ORDER BY fg2.priority ASC
                    """.trimIndent(),
                ) { stmt ->
                    stmt.bindLong(1, channelId)
                    while (stmt.step()) list.add(stmt.getLong(0))
                }
            }
        }
        return if (list.isEmpty()) listOf(channelId) else list
    }

    companion object {
        fun isHlsGd(url: String): Boolean =
            url.contains("hls.gd", ignoreCase = true) || url.contains("/hlsgd/", ignoreCase = true)

        fun buildHlsGdArchiveUrl(channel: ChannelEntity, programme: EpgProgrammeEntity): String? {
            if (!isHlsGd(channel.streamUrl)) return null
            val startSec = programme.startMs / 1000L
            val durationSec = ((programme.stopMs - programme.startMs) / 1000L).coerceAtLeast(60L)
            val template = channel.catchupSource
            if (!template.isNullOrBlank()) {
                return template
                    .replace("\${start}", startSec.toString())
                    .replace("{utc}", startSec.toString())
                    .replace("\${duration}", durationSec.toString())
                    .replace("{duration}", durationSec.toString())
            }
            val sep = if ('?' in channel.streamUrl) '&' else '?'
            return "${channel.streamUrl}${sep}utc=$startSec&lutc=${System.currentTimeMillis() / 1000L}&duration=$durationSec"
        }
    }
}
