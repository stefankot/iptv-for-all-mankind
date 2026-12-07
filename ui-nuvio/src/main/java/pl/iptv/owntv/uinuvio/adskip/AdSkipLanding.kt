package pl.iptv.owntv.uinuvio.adskip

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class KeyframeScore(
    val t: Double,
    val score: Double,
)

data class TimeRange(
    val s: Double,
    val e: Double,
)

data class HardCut(
    val t: Double,
    val chi2: Double,
)

data class LandV2Result(
    val landing: Double?,
    val tLogo: Double?,
    val why: String,
    val conf: String?,
)

private fun onlyDips(kf: List<KeyframeScore>, exit: Double, maxDip: Double): Boolean {
    var j = 0
    while (j < kf.size) {
        if (kf[j].score > exit) {
            j++
            continue
        }
        var k = j
        while (k < kf.size && kf[k].score <= exit) k++
        val end = if (k < kf.size) kf[k].t else kf.last().t + 1.0
        if (end - kf[j].t > maxDip) return false
        j = k
    }
    return true
}

fun findLogo(keyframes: List<KeyframeScore>, enter: Double, exit: Double, maxDip: Double = 6.0): Pair<Double?, Int?> {
    for (i in keyframes.indices) {
        val (t, s) = keyframes[i]
        if (s >= enter && onlyDips(keyframes.subList(i, keyframes.size), exit, maxDip)) {
            return t to i
        }
    }
    return null to null
}

fun logoRise(keyframes: List<KeyframeScore>, tLogo: Double, exit: Double, idx: Int? = null): Double {
    var i = idx ?: keyframes.indexOfFirst { it.t == tLogo }
    while (i > 0 && keyframes[i - 1].score > exit) {
        i--
    }
    return keyframes[i].t
}

fun land(
    keyframes: List<KeyframeScore>,
    enter: Double,
    exit: Double,
    silence: List<TimeRange> = emptyList(),
    black: List<TimeRange> = emptyList(),
    before: Double = 15.0,
    after: Double = 0.5,
    defaultBack: Double = 1.5,
    near: Double = 3.0,
    strong: Double = 1.0,
    maxDip: Double = 6.0,
): Triple<Double?, Double?, String> {
    val (tLogo, tIdx) = findLogo(keyframes, enter, exit, maxDip)
    if (tLogo == null) {
        return Triple(null, null, "brak stabilnego logo w granicznym fragmencie")
    }
    val tRise = logoRise(keyframes, tLogo, exit, idx = tIdx)
    val cands = ArrayList<Double>()
    for (ev in silence + black) {
        if (ev.s > tLogo + after || ev.e < tRise - before) continue
        if (ev.e >= tLogo - near || ev.e - ev.s >= strong) {
            cands.add(ev.e)
        }
    }
    if (cands.isNotEmpty()) {
        val x = cands.maxOf { min(it, tLogo + after) }
        return Triple(max(x, tRise - before), tLogo, "koniec ciszy/czerni")
    }
    return Triple(tLogo - defaultBack, tLogo, "brak ciszy/czerni: %.1f s przed logo".format(java.util.Locale.US, defaultBack))
}

fun hist32(g: FloatArray): DoubleArray {
    val h = DoubleArray(32)
    var sum = 0.0
    for (v in g) {
        val bin = when {
            v >= 248f -> 31
            v <= 0f -> 0
            else -> (v.toInt() ushr 3).coerceIn(0, 31)
        }
        h[bin] += 1.0
        sum += 1.0
    }
    val denom = max(1.0, sum)
    for (i in 0 until 32) h[i] /= denom
    return h
}

fun chi2(h1: DoubleArray, h2: DoubleArray): Double {
    var acc = 0.0
    for (i in 0 until 32) {
        val s = h1[i] + h2[i]
        if (s > 0.0) {
            val d = h1[i] - h2[i]
            acc += (d * d) / s
        }
    }
    return acc
}

fun hardCuts(frames: List<Pair<Double, FloatArray>>, thr: Double = 0.25): List<HardCut> {
    if (frames.size < 2) return emptyList()
    val out = ArrayList<HardCut>()
    var prevH = hist32(frames[0].second)
    for (i in 1 until frames.size) {
        val (t1, g1) = frames[i]
        val curH = hist32(g1)
        val c = chi2(prevH, curH)
        if (c >= thr) {
            out.add(HardCut(t1, c))
        }
        prevH = curH
    }
    return out
}

fun landV2(
    keyframes: List<KeyframeScore>,
    enter: Double,
    exit: Double,
    silence: List<TimeRange> = emptyList(),
    black: List<TimeRange> = emptyList(),
    news: Boolean = false,
    cuts: List<HardCut> = emptyList(),
    adEnd: List<Double> = emptyList(),
    before: Double = 15.0,
    after: Double = 0.5,
    defaultBack: Double = 2.0,
    near: Double = 3.0,
    strong: Double = 1.0,
    maxDip: Double = 6.0,
    newsBefore: Double = 25.0,
): LandV2Result {
    val (tLogo, tIdx) = findLogo(keyframes, enter, exit, maxDip)
    if (tLogo == null) {
        return LandV2Result(null, null, "brak stabilnego logo w granicznym fragmencie", "LOW")
    }
    val tRise = logoRise(keyframes, tLogo, exit, idx = tIdx)
    if (news) {
        val p1 = adEnd.filter { it >= tRise - newsBefore && it <= tRise + after }
        if (p1.isNotEmpty()) {
            return LandV2Result(p1.max(), tLogo, "NEWS_BAR: koniec planszy reklama", "HIGH")
        }
        val sil = silence.filter { it.e - it.s >= 0.25 }
        val p2 = sil.map { it.e }.filter { e ->
            e >= tRise - 22.0 && e <= tRise - 2.0 && cuts.any { c -> abs(e - c.t) <= 2.0 }
        }
        if (p2.isNotEmpty()) {
            return LandV2Result(p2.max(), tLogo, "NEWS_BAR: cięcie sceny + koniec ciszy", "LOW")
        }
        return LandV2Result(tRise - 8.0, tLogo, "NEWS_BAR: 8 s przed wjazdem belki", "LOW")
    }
    val p1 = adEnd.filter { it >= tRise - before && it <= tLogo + after }
    if (p1.isNotEmpty()) {
        return LandV2Result(p1.max(), tLogo, "koniec planszy reklama", "HIGH")
    }
    val (landing, tLogo2, why) = land(
        keyframes = keyframes,
        enter = enter,
        exit = exit,
        silence = silence,
        black = black,
        before = before,
        after = after,
        defaultBack = defaultBack,
        near = near,
        strong = strong,
        maxDip = maxDip,
    )
    return LandV2Result(landing, tLogo2, why, null)
}
