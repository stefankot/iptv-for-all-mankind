package pl.iptv.owntv.uinuvio.adskip

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.sqrt

internal object AdSkipMath {
    const val W = 384
    const val H = 216
    const val EDGE = 36.0f
    const val LEARN_EDGE = 24.0f

    const val STD = "STD_LOGO"
    const val PROMO = "PROMO_WITH_LOGO"
    const val ALWAYS = "ALWAYS_ON_LOGO"
    const val NEWS = "NEWS_BAR"

    /** Python `round(x)` uses round-half-to-even (banker's rounding). */
    fun pyRoundToInt(x: Double): Int = java.lang.Math.rint(x).toInt()

    fun pyRound(x: Double, digits: Int): Double {
        if (x.isNaN() || x.isInfinite()) return x
        return BigDecimal.valueOf(x).setScale(digits, RoundingMode.HALF_EVEN).toDouble()
    }

    fun medianDouble(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val n = sorted.size
        return if (n % 2 == 1) {
            sorted[n / 2]
        } else {
            (sorted[n / 2 - 1] + sorted[n / 2]) * 0.5
        }
    }

    fun populationStd(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val mean = values.sum() / values.size
        var acc = 0.0
        for (v in values) {
            val d = v - mean
            acc += d * d
        }
        return sqrt(acc / values.size)
    }
}
