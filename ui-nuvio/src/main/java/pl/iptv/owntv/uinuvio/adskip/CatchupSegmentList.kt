package pl.iptv.owntv.uinuvio.adskip

import java.net.URI
import java.time.Instant

data class HlsSegment(
    val url: String,
    val durationSec: Double,
    val wallEpochSec: Double,
)

data class HlsPlaylist(
    val segments: List<HlsSegment>,
    val medianSegmentSec: Double,
)

/**
 * Generator adresu i parser medialist HLS z `#EXT-X-PROGRAM-DATE-TIME` (`adprobe.media()`).
 * Nigdy nie loguje adresów z tokenami.
 */
object CatchupSegmentList {
    fun buildShiftPlaylistUrl(
        liveUrl: String,
        programmeStartEpochSec: Long,
        nowEpochSec: Long = System.currentTimeMillis() / 1000L,
    ): String {
        val sep = if ('?' in liveUrl) '&' else '?'
        val startUtc = programmeStartEpochSec - 180L
        return "$liveUrl${sep}utc=$startUtc&lutc=$nowEpochSec"
    }

    fun parseHlsMediaPlaylist(playlistUrl: String, body: String): HlsPlaylist? {
        if (!body.contains("#EXTM3U")) return null
        val baseUri = runCatching { URI(playlistUrl) }.getOrNull() ?: return null
        val segments = ArrayList<HlsSegment>()
        var dur: Double? = null
        var pdt: Double? = null
        for (rawLine in body.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXTINF:") -> {
                    val value = line.substring(8).substringBefore(',').trim()
                    dur = value.toDoubleOrNull()
                }
                line.startsWith("#EXT-X-PROGRAM-DATE-TIME:") -> {
                    val rawTime = line.substringAfter(':').trim()
                    pdt = parseIsoEpochSec(rawTime)
                }
                !line.startsWith("#") -> {
                    val wall = pdt
                    val d = dur
                    if (wall != null && d != null && d > 0.0) {
                        val resolved = runCatching { baseUri.resolve(line).toString() }.getOrNull()
                        if (!resolved.isNullOrBlank()) {
                            segments.add(HlsSegment(url = resolved, durationSec = d, wallEpochSec = wall))
                        }
                    }
                    dur = null
                    pdt = null
                }
            }
        }
        if (segments.isEmpty()) return null
        val sortedDurs = segments.map { it.durationSec }.sorted()
        val medianSeg = sortedDurs[sortedDurs.size / 2]
        return HlsPlaylist(segments = segments, medianSegmentSec = medianSeg)
    }

    private fun parseIsoEpochSec(raw: String): Double? {
        val normalized = if (raw.endsWith("Z")) raw else raw
        return runCatching {
            val inst = Instant.parse(normalized)
            inst.epochSecond + inst.nano / 1_000_000_000.0
        }.recoverCatching {
            val odt = java.time.OffsetDateTime.parse(normalized)
            odt.toEpochSecond() + odt.nano / 1_000_000_000.0
        }.getOrNull()
    }
}
