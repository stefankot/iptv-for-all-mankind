package pl.iptv.owntv.uinuvio.adskip

import java.util.Locale
import kotlin.math.sqrt

data class BumperEntry(
    val hash: Long,
    val vec: FloatArray,
    val role: String,
    val word: String?,
    val src: String,
    var n: Int = 1,
)

private fun boxMean(g: FloatArray, yOff: Int, xOff: Int, subH: Int, subW: Int, rows: Int, cols: Int): FloatArray {
    val ys = IntArray(rows + 1) { r -> (r * subH.toDouble() / rows).toInt() }
    val xs = IntArray(cols + 1) { c -> (c * subW.toDouble() / cols).toInt() }
    val out = FloatArray(rows * cols)
    for (r in 0 until rows) {
        val y0 = yOff + ys[r]
        val y1 = yOff + ys[r + 1]
        for (c in 0 until cols) {
            val x0 = xOff + xs[c]
            val x1 = xOff + xs[c + 1]
            var sum = 0.0f
            var cnt = 0
            for (y in y0 until y1) {
                val base = y * AdSkipMath.W
                for (x in x0 until x1) {
                    sum += g[base + x]
                    cnt++
                }
            }
            out[r * cols + c] = if (cnt > 0) sum / cnt else 0.0f
        }
    }
    return out
}

fun dhash(g: FloatArray): Long {
    val s = boxMean(g, 0, 0, AdSkipMath.H, AdSkipMath.W, rows = 8, cols = 9)
    var hash = 0L
    var bitIdx = 0
    for (r in 0 until 8) {
        val rowBase = r * 9
        for (c in 0 until 8) {
            if (s[rowBase + c] > s[rowBase + c + 1]) {
                hash = hash or (1L shl bitIdx)
            }
            bitIdx++
        }
    }
    return hash
}

fun dhashHex(hash: Long): String = String.format(Locale.ROOT, "%016x", hash)

fun hamming(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

fun centreVec(g: FloatArray): FloatArray {
    val y0 = AdSkipMath.H / 4
    val y1 = 3 * AdSkipMath.H / 4
    val x0 = AdSkipMath.W / 4
    val x1 = 3 * AdSkipMath.W / 4
    val v = boxMean(g, y0, x0, y1 - y0, x1 - x0, rows = 27, cols = 48)
    var sum = 0.0f
    for (x in v) sum += x
    val mean = sum / v.size
    var normSq = 0.0f
    for (i in v.indices) {
        val d = v[i] - mean
        v[i] = d
        normSq += d * d
    }
    val norm = sqrt(normSq.toDouble())
    if (norm > 1e-6) {
        val nFloat = norm.toFloat()
        for (i in v.indices) v[i] = v[i] / nFloat
    }
    return v
}

private val BUMPER_WORDS = listOf(
    Regex("rekla", RegexOption.IGNORE_CASE) to "REKLAMA",
    Regex("og[łl]oszeni\\w*\\s+nadawc|nadawcy", RegexOption.IGNORE_CASE) to "OGLOSZENIE_NADAWCY",
    Regex("og[łl]oszeni\\w*\\s+spo[łl]", RegexOption.IGNORE_CASE) to "OGLOSZENIE_SPOLECZNE",
    Regex("program\\w*\\s+promocyj|autopromo", RegexOption.IGNORE_CASE) to "PROMOCJA",
    Regex("informator", RegexOption.IGNORE_CASE) to "INFORMATOR",
    Regex("ostrze[żz]", RegexOption.IGNORE_CASE) to "OSTRZEZENIE",
    Regex("za\\s+chwil", RegexOption.IGNORE_CASE) to "ZA_CHWILE",
)

fun bumperWord(text: String?): String? {
    val t = text ?: return null
    for ((rx, word) in BUMPER_WORDS) {
        if (rx.containsMatchIn(t)) return word
    }
    return null
}

fun bumperRole(word: String?, logoBefore: Boolean?, logoAfter: Boolean?): String? = when {
    word == "ZA_CHWILE" || word == "PROMOCJA" -> "PROMO_END"
    logoAfter == true -> "AD_END"
    logoAfter == false -> "AD_START"
    else -> null
}

class BumperLibrary(initialEntries: List<BumperEntry> = emptyList()) {
    val entries = initialEntries.toMutableList()

    fun add(g: FloatArray, role: String, word: String?, src: String = ""): BumperEntry {
        val h = dhash(g)
        val v = centreVec(g)
        for (e in entries) {
            if (hamming(e.hash, h) <= 6 && dot(e.vec, v) >= 0.9 && e.role == role) {
                e.n += 1
                return e
            }
        }
        val entry = BumperEntry(hash = h, vec = v, role = role, word = word, src = src, n = 1)
        entries.add(entry)
        return entry
    }

    fun match(g: FloatArray, maxHam: Int = 10, minNcc: Double = 0.80, roles: Set<String>? = null): BumperEntry? {
        if (entries.isEmpty()) return null
        val h = dhash(g)
        val v = centreVec(g)
        var best: BumperEntry? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (e in entries) {
            if (roles != null && e.role !in roles) continue
            if (hamming(e.hash, h) > maxHam) continue
            val c = dot(e.vec, v)
            if (c >= minNcc && (best == null || c > bestScore)) {
                best = e
                bestScore = c
            }
        }
        return best
    }

    fun roles(): List<String> = entries.map { it.role }.distinct().sorted()

    private fun dot(a: FloatArray, b: FloatArray): Double {
        var acc = 0.0
        for (i in a.indices) acc += a[i] * b[i]
        return acc
    }
}

fun boardEnds(rows: List<Triple<Double, Double, FloatArray>>, lib: BumperLibrary): List<Double> {
    if (lib.entries.isEmpty()) return emptyList()
    val adEndRoles = setOf("AD_END")
    val ends = ArrayList<Double>()
    var run = false
    for ((t, _, g) in rows) {
        val m = lib.match(g, roles = adEndRoles) != null
        if (run && !m) {
            ends.add(t)
        }
        run = m
    }
    if (run && rows.isNotEmpty()) {
        ends.add(rows.last().first + 0.5)
    }
    return ends
}
