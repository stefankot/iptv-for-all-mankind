package pl.iptv.owntv.uinuvio.ds

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import java.util.concurrent.ConcurrentHashMap

/** Ikony wektorowe Design Systemu Nuvio TV v2.1.0 (24x24, kreska 2 dp). */
object NuvioIconPaths {
    val all: Map<String, List<Pair<String, Boolean>>> = mapOf(
        "play" to listOf("M8 5l11 7-11 7z" to true),
        "play-small" to listOf("M6 4l14 8-14 8z" to true),
        "pause" to listOf("M8 5v14M16 5v14" to false),
        "restart" to listOf("M4 12a8 8 0 1 0 2.4-5.7" to false, "M4 4v5h5" to false),
        "plus" to listOf("M12 5v14M5 12h14" to false),
        "check" to listOf("M5 12l5 5 9-10" to false),
        "close" to listOf("M6 6l12 12M18 6L6 18" to false),
        "info" to listOf("M3.0,12.0a9.0,9.0 0 1,0 18.0,0a9.0,9.0 0 1,0 -18.0,0z" to false, "M12 11v5M12 8h.01" to false),
        "chevron-right" to listOf("M9 6l6 6-6 6" to false),
        "chevron-left" to listOf("M15 6l-6 6 6 6" to false),
        "chevron-up" to listOf("M6 15l6-6 6 6" to false),
        "chevron-down" to listOf("M6 9l6 6 6-6" to false),
        "live" to listOf(
            "M10.0,12.0a2.0,2.0 0 1,0 4.0,0a2.0,2.0 0 1,0 -4.0,0z" to false,
            "M8 8a5.5 5.5 0 0 0 0 8M16 8a5.5 5.5 0 0 1 0 8M5 5a10 10 0 0 0 0 14M19 5a10 10 0 0 1 0 14" to false,
        ),
        "globe" to listOf(
            "M3.0,12.0a9.0,9.0 0 1,0 18.0,0a9.0,9.0 0 1,0 -18.0,0z" to false,
            "M3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18" to false,
        ),
        "search" to listOf("M5.0,11.0a6.0,6.0 0 1,0 12.0,0a6.0,6.0 0 1,0 -12.0,0z" to false, "M20 20l-4-4" to false),
        "tv" to listOf("M5.0,5.0h14.0a2.0,2.0 0 0 1 2.0,2.0v8.0a2.0,2.0 0 0 1 -2.0,2.0h-14.0a2.0,2.0 0 0 1 -2.0,-2.0v-8.0a2.0,2.0 0 0 1 2.0,-2.0z" to false, "M8 21h8" to false),
        "settings" to listOf(
            "M9.0,12.0a3.0,3.0 0 1,0 6.0,0a3.0,3.0 0 1,0 -6.0,0z" to false,
            "M12 2v3M12 19v3M2 12h3M19 12h3M4.9 4.9L7 7M17 17l2.1 2.1M4.9 19.1L7 17M17 7l2.1-2.1" to false,
        ),
        "subtitles" to listOf(
            "M6.0,5.0h12.0a3.0,3.0 0 0 1 3.0,3.0v8.0a3.0,3.0 0 0 1 -3.0,3.0h-12.0a3.0,3.0 0 0 1 -3.0,-3.0v-8.0a3.0,3.0 0 0 1 3.0,-3.0z" to false,
            "M7 12h4M13 12h4M7 15h7" to false,
        ),
        "audio" to listOf("M4 10v4h4l5 4V6L8 10z" to false, "M16 9a4 4 0 0 1 0 6M18.5 6.5a8 8 0 0 1 0 11" to false),
        "more" to listOf("M6 12h.01M12 12h.01M18 12h.01" to false),
        "playlist-add" to listOf(
            "M9.0,7.0h9.0a2.0,2.0 0 0 1 2.0,2.0v9.0a2.0,2.0 0 0 1 -2.0,2.0h-9.0a2.0,2.0 0 0 1 -2.0,-2.0v-9.0a2.0,2.0 0 0 1 2.0,-2.0z" to false,
            "M4 16V4h12M13.5 10.5v6M10.5 13.5h6" to false,
        ),
        "calendar" to listOf(
            "M6.0,5.0h12.0a2.0,2.0 0 0 1 2.0,2.0v11.0a2.0,2.0 0 0 1 -2.0,2.0h-12.0a2.0,2.0 0 0 1 -2.0,-2.0v-11.0a2.0,2.0 0 0 1 2.0,-2.0z" to false,
            "M4 10h16M9 3v4M15 3v4" to false,
        ),
        "discover" to listOf("M3.0,12.0a9.0,9.0 0 1,0 18.0,0a9.0,9.0 0 1,0 -18.0,0z" to false, "M15.5 8.5l-2 5-5 2 2-5z" to false),
        "backspace" to listOf("M9 5h11v14H9l-6-7z" to true),
        "history" to listOf("M4.0,12.0a8.0,8.0 0 1,0 16.0,0a8.0,8.0 0 1,0 -16.0,0z" to false, "M12 8v4l3 2" to false),
        "bell" to listOf("M6 16V11a6 6 0 0 1 12 0v5l2 2H4z" to false, "M10 20h4" to false),
        "heart" to listOf("M12 20s-7-4.5-7-10a4 4 0 0 1 7-2.6A4 4 0 0 1 19 10c0 5.5-7 10-7 10z" to false),
        "star" to listOf("M12 2.5l2.9 6.1 6.6.8-4.9 4.6 1.3 6.6L12 17.3l-5.9 3.3 1.3-6.6-4.9-4.6 6.6-.8z" to true),
        "filter" to listOf("M4 5h16l-6 7v6l-4-2v-4z" to false),
        "eye-off" to listOf("M3 3l18 18M10.6 10.6a2 2 0 0 0 2.8 2.8M9.9 5.1A10 10 0 0 1 21 12c-1 2-2.6 3.7-4.5 4.9M6.7 6.7C4.8 8 3.4 9.8 2.5 12c1.6 3.5 5 6 9.5 6 1.4 0 2.7-.3 3.9-.8" to false),
    )

    private val cache = ConcurrentHashMap<String, ImageVector>()

    fun vector(name: String): ImageVector = cache.getOrPut(name) {
        val paths = all[name] ?: all.getValue("info")
        val builder = ImageVector.Builder(
            name = "nuvio-$name",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        )
        paths.forEach { (d, filled) ->
            builder.addPath(
                pathData = addPathNodes(d),
                pathFillType = PathFillType.NonZero,
                fill = if (filled) SolidColor(Color.White) else null,
                stroke = if (filled) null else SolidColor(Color.White),
                strokeLineWidth = if (filled) 0f else 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        builder.build()
    }
}
