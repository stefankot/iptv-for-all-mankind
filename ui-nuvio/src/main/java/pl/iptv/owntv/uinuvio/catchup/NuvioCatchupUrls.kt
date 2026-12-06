package pl.iptv.owntv.uinuvio.catchup

import pl.iptv.owntv.ext.player.FailoverAndArchiveRouter
import pl.iptv.owntv.ext.security.KeystoreCredentialVault
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Pelny generator adresow catch-up / timeshift (Xtream HLS/TS, Shift, Flussonic, Append, Default,
 * pelne makra) + integracja z `FailoverAndArchiveRouter` (priorytet `hls.gd` i failover).
 */
object NuvioCatchupUrls {
    private const val DAY_MS = 24L * 60 * 60 * 1000L
    private val XTREAM_LIVE = Regex("""^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/(\d+)(\.[A-Za-z0-9]+)?$""", RegexOption.IGNORE_CASE)
    private val FLUSSONIC = Regex("""^(https?://[^/]+)/([^?]*?)(?:/([^/?]*))?(\?.*)?$""", RegexOption.IGNORE_CASE)
    private val XTREAM_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm")
    private val FORMATTED = Regex("""\$?\{(utc|start|utcend|end|lutc|now|timestamp):([^}]+)\}""")
    private val DIVIDED = Regex("""\$?\{(duration|offset):(\d+)\}""")
    private val PLAIN = Regex("""\$?\{(utc|start|utcend|end|lutc|now|timestamp|duration|offset|Y|m|d|H|M|S)\}""")

    fun isPlayable(
        channel: NuvioChannel,
        programme: NuvioProgramme,
        nowMs: Long,
        realDaysOverride: Int? = null,
    ): Boolean = isPlayableFrom(
        hasCatchup = channel.catchup,
        declaredDays = channel.catchupDays,
        startMs = programme.startMs,
        nowMs = nowMs,
        realDaysOverride = realDaysOverride,
    )

    fun isPlayableFrom(
        hasCatchup: Boolean,
        declaredDays: Int,
        startMs: Long,
        nowMs: Long,
        realDaysOverride: Int? = null,
    ): Boolean {
        if (!hasCatchup || startMs >= nowMs) return false
        val effectiveDays = (realDaysOverride ?: declaredDays).coerceAtLeast(1)
        return (nowMs - startMs) <= effectiveDays * DAY_MS
    }

    suspend fun resolveUrl(
        router: FailoverAndArchiveRouter,
        channel: NuvioChannel,
        programme: NuvioProgramme,
        nowMs: Long = System.currentTimeMillis(),
        panelZone: ZoneId? = null,
        preferHls: Boolean = true,
    ): String? {
        val chEntity = ChannelEntity(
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
        val progEntity = EpgProgrammeEntity(
            id = programme.id,
            sourceId = programme.sourceId,
            epgChannelId = programme.epgChannelId,
            startMs = programme.startMs,
            stopMs = programme.stopMs,
            title = programme.title,
            description = programme.description,
        )
        return router.resolvePreferredArchiveUrl(chEntity, progEntity) {
            buildLocalUrl(
                liveUrl = channel.streamUrl,
                catchupType = channel.catchupType,
                catchupSource = channel.catchupSource,
                startMs = programme.startMs,
                stopMs = programme.stopMs,
                nowMs = nowMs,
                panelZone = panelZone,
                hls = preferHls,
            )
        }
    }

    fun buildLocalUrl(
        liveUrl: String,
        catchupType: String?,
        catchupSource: String?,
        startMs: Long,
        stopMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        panelZone: ZoneId? = null,
        hls: Boolean = true,
    ): String? {
        if (liveUrl.isBlank()) return null
        val start = startMs / 1000L
        val end = maxOf(stopMs / 1000L, start + 60L)
        val now = nowMs / 1000L
        val kind = catchupType?.trim()?.lowercase().orEmpty()
        val template = catchupSource?.trim()?.takeIf { it.isNotEmpty() }

        return when (kind) {
            "xtream", "xc" -> xtream(liveUrl, startMs, end - start, panelZone, hls)
            "append" -> template?.let { liveUrl + fill(it, start, end, now) }
            "flussonic", "flussonic-hls", "flussonic-ts", "fs" -> flussonic(liveUrl, start, end - start)
            "shift" -> {
                if (XTREAM_LIVE.containsMatchIn(liveUrl.substringBefore('?'))) {
                    xtream(liveUrl, startMs, end - start, panelZone, hls) ?: shift(liveUrl, start, now)
                } else {
                    shift(liveUrl, start, now)
                }
            }
            else -> when {
                template == null -> {
                    if (XTREAM_LIVE.containsMatchIn(liveUrl.substringBefore('?'))) {
                        xtream(liveUrl, startMs, end - start, panelZone, hls)
                    } else {
                        shift(liveUrl, start, now)
                    }
                }
                template.startsWith("http://", ignoreCase = true) ||
                    template.startsWith("https://", ignoreCase = true) -> fill(template, start, end, now)
                else -> liveUrl + fill(template, start, end, now)
            }
        }
    }

    fun redact(url: String?): String = if (url.isNullOrBlank()) "" else KeystoreCredentialVault.redactSecrets(url)

    private fun xtream(
        liveUrl: String,
        startMs: Long,
        durationSeconds: Long,
        zone: ZoneId?,
        hls: Boolean,
    ): String? {
        val match = XTREAM_LIVE.find(liveUrl.substringBefore('?')) ?: return null
        val (host, user, pass, id) = match.destructured
        val ext = if (hls) ".m3u8" else match.groupValues[5].ifEmpty { ".ts" }
        val minutes = ((durationSeconds + 59L) / 60L).coerceAtLeast(1L)
        val time = XTREAM_TIME.format(Instant.ofEpochMilli(startMs).atZone(zone ?: ZoneId.systemDefault()))
        return "$host/timeshift/$user/$pass/$minutes/$time/$id$ext"
    }

    private fun shift(liveUrl: String, start: Long, now: Long): String {
        val sep = if ('?' in liveUrl) '&' else '?'
        return "$liveUrl${sep}utc=$start&lutc=$now"
    }

    private fun flussonic(liveUrl: String, start: Long, duration: Long): String? {
        val match = FLUSSONIC.find(liveUrl) ?: return null
        val (host, stream, file, query) = match.destructured
        if (stream.isEmpty()) return null
        return if (file.isEmpty() || file.endsWith(".m3u8", ignoreCase = true)) {
            val base = file.removeSuffix(".m3u8").ifEmpty { "index" }
            "$host/$stream/$base-$start-$duration.m3u8$query"
        } else {
            "$host/$stream/timeshift_abs-$start.ts$query"
        }
    }

    fun fill(template: String, start: Long, end: Long, now: Long): String {
        if ('{' !in template) return template
        val duration = (end - start).coerceAtLeast(60L)
        fun epochFor(name: String): Long = when (name) {
            "utcend", "end" -> end
            "lutc", "now", "timestamp" -> now
            else -> start
        }
        var out = FORMATTED.replace(template) { match ->
            formatPattern(match.groupValues[2], epochFor(match.groupValues[1]))
        }
        out = DIVIDED.replace(out) { match ->
            val divisor = match.groupValues[2].toLongOrNull()?.coerceAtLeast(1L) ?: 1L
            val value = if (match.groupValues[1] == "duration") duration else (now - start)
            (value / divisor).toString()
        }
        val local = Instant.ofEpochSecond(start).atZone(ZoneId.systemDefault())
        out = PLAIN.replace(out) { match ->
            when (val name = match.groupValues[1]) {
                "duration" -> duration.toString()
                "offset" -> (now - start).toString()
                "Y" -> "%04d".format(Locale.ROOT, local.year)
                "m" -> "%02d".format(Locale.ROOT, local.monthValue)
                "d" -> "%02d".format(Locale.ROOT, local.dayOfMonth)
                "H" -> "%02d".format(Locale.ROOT, local.hour)
                "M" -> "%02d".format(Locale.ROOT, local.minute)
                "S" -> "%02d".format(Locale.ROOT, local.second)
                else -> epochFor(name).toString()
            }
        }
        return out
    }

    private fun formatPattern(pattern: String, epochSecond: Long): String {
        val time = Instant.ofEpochSecond(epochSecond).atOffset(ZoneOffset.UTC)
        return buildString(pattern.length + 8) {
            pattern.forEach { ch ->
                when (ch) {
                    'Y' -> append("%04d".format(Locale.ROOT, time.year))
                    'm' -> append("%02d".format(Locale.ROOT, time.monthValue))
                    'd' -> append("%02d".format(Locale.ROOT, time.dayOfMonth))
                    'H' -> append("%02d".format(Locale.ROOT, time.hour))
                    'M' -> append("%02d".format(Locale.ROOT, time.minute))
                    'S' -> append("%02d".format(Locale.ROOT, time.second))
                    else -> append(ch)
                }
            }
        }
    }
}
