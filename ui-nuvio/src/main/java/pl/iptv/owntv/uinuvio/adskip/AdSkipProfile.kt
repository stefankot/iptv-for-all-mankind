package pl.iptv.owntv.uinuvio.adskip

import kotlin.math.abs
import kotlin.math.min

data class ProfileDecision(
    val name: String,
    val news: Boolean,
    val always: Boolean,
    val promo: Boolean,
    val flicker: Boolean,
    val mask: String,
    val immediateState: String?,
    val immediateWhy: String?,
)

object AdSkipProfile {
    const val MASK_WARM = "ciepła 30"
    const val MASK_CORNER = "narożna (pusta maska ciepła)"

    fun warmIndices(segmentCount: Int): List<Int> {
        if (segmentCount <= 0) return emptyList()
        return (0 until 30).map { k -> (k.toLong() * (segmentCount - 1) / 29L).toInt() }
    }

    fun cornerIndices(grid: List<Double>, durationMin: Double): List<Int> {
        if (grid.isEmpty()) return emptyList()
        val c0 = 600.0
        val c1 = minOf(2700.0, 0.9 * durationMin * 60.0, grid.last())
        val picked = HashSet<Int>()
        for (k in 0 until 9) {
            val target = c0 + (c1 - c0) * k / 8.0
            var bestIdx = 0
            var bestDist = abs(grid[0] - target)
            for (i in 1 until grid.size) {
                val d = abs(grid[i] - target)
                if (d < bestDist) {
                    bestDist = d
                    bestIdx = i
                }
            }
            picked.add(bestIdx)
        }
        return picked.sorted()
    }

    fun decide(
        warmUsable: Boolean,
        warmMaskPx: Int,
        warmMainWidth: Int,
        warmComponentCount: Int,
        warmKept: List<Int>,
        warmThresholds: Thresholds,
        warmLearnScores: List<Double?>,
        cornerUsable: Boolean,
        promo: Boolean,
        bumperRoles: List<String>,
        alwaysFracMemory: List<Double>,
        noAlwaysSkip: Boolean = false,
    ): ProfileDecision {
        var mask = MASK_WARM
        if (!warmUsable) {
            if (cornerUsable) {
                mask = MASK_CORNER
            } else {
                return ProfileDecision(
                    name = AdSkipMath.STD,
                    news = false,
                    always = false,
                    promo = promo,
                    flicker = false,
                    mask = mask,
                    immediateState = "samo P",
                    immediateWhy = "pusta maska ciepła i narożna – nie przewijam",
                )
            }
        }
        val isWarm = mask == MASK_WARM
        val news = isWarm && (warmMaskPx > 1800 || warmMainWidth > 0.5 * AdSkipMath.W)
        val ls = warmLearnScores.filterNotNull()
        val frac = alwaysOnFrac(ls, warmThresholds)
        val allFracs = listOf(frac) + alwaysFracMemory
        val always = isWarm && AdSkipMath.medianDouble(allFracs) > 0.92
        val ps = if (warmKept.isNotEmpty()) warmKept.mapNotNull { warmLearnScores.getOrNull(it) } else ls
        val flicker = if (warmComponentCount > 10 && ps.size > 3) {
            AdSkipMath.populationStd(ps) / maxOf(1e-6, AdSkipMath.medianDouble(ps)) > 0.35
        } else {
            false
        }
        val name = when {
            always -> AdSkipMath.ALWAYS
            news -> AdSkipMath.NEWS
            promo -> AdSkipMath.PROMO
            else -> AdSkipMath.STD
        }
        val immediate = if (always && !noAlwaysSkip && "AD_END" !in bumperRoles) "samo P" else null
        val immediateWhy = if (immediate != null) {
            "ALWAYS_ON_LOGO bez nauczonej planszy – nie przewijam (nauka w tle)"
        } else {
            null
        }
        return ProfileDecision(
            name = name,
            news = news,
            always = always,
            promo = promo,
            flicker = flicker,
            mask = mask,
            immediateState = immediate,
            immediateWhy = immediateWhy,
        )
    }
}
