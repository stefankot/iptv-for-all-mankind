package pl.iptv.owntv.uinuvio.adskip

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

data class PlannerResult(
    val b: Int?,
    val state: String,
    val why: String,
)

data class PlannerWaveLog(
    val waves: MutableList<List<Int>> = mutableListOf(),
    val spec: MutableList<List<Int>> = mutableListOf(),
)

data class PlanV2Output(
    val planner: StartPlanner,
    val logs: List<PlannerWaveLog>,
    val spec: Map<Int, Int>,
    val extraRounds: Int,
    val switchedToCorner: Boolean,
    val finalThresholds: Thresholds,
)

/**
 * Wierny port 1:1 klasy `StartPlanner` z `adskip_detect.py` oraz pętli `plan_v2` z `prototype/adprobe_v2.py`.
 */
class StartPlanner(
    val grid: List<Double>,
    val enter: Double,
    val exit: Double,
    val mOffset: Double = 0.0,
    val par: Int = 4,
    val step: Double = 20.0,
    val confirm: Double = 60.0,
    val lo: Double = -120.0,
    hi: Double = 600.0,
    val overrun: Double = 180.0,
    minBlock: Double = 15.0,
    maxProbes: Int? = null,
    confirmAt: List<Double>? = null,
    minBlockLow: Double? = null,
    val hiExt: Double? = null,
    val promo: Boolean = false,
    val promoRange: Pair<Double, Double> = 60.0 to 150.0,
    flicker: Boolean = false,
    val flickerN: Int? = null,
) {
    val seg: Double
    val k: Int
    var hi: Double = hi
        private set
    var minBlock: Double = minBlock
        private set
    var maxProbes: Int = maxProbes ?: max(28, 5 * par + 8)
        private set
    var confirmAt: List<Double> = if (!confirmAt.isNullOrEmpty()) confirmAt else listOf(confirm / 2.0, confirm)
        private set
    var minBlockLow: Double? = minBlockLow
        private set

    val known = HashMap<Int, Double>()
    val failed = HashSet<Int>()
    val asked = HashSet<Int>()
    var rounds: Int = 0
        private set
    var result: PlannerResult? = null
        private set
    var boundary: Pair<Int, Int>? = null
        private set
    val rejected = HashSet<Int>()
    var extended: Boolean = false
        private set
    val promoOk = HashSet<Int>()
    val promoSkipped = mutableListOf<Int>()
    val promoPairs = HashMap<Int, Pair<Int, String>>()
    var flicker: Boolean = false
        private set
    var confidence: String? = null
        private set
    var confWhy: String = ""
        private set

    init {
        val diffs = (0 until (grid.size - 1)).map { grid[it + 1] - grid[it] }.sorted()
        seg = if (diffs.isNotEmpty()) diffs[diffs.size / 2] else 6.4
        k = max(1, AdSkipMath.pyRoundToInt(step / seg))
        if (flicker) {
            setFlicker()
        }
    }

    private fun setFlicker() {
        flicker = true
        confirmAt = listOf(15.0, 30.0, 60.0)
        minBlock = max(minBlock, 30.0)
        minBlockLow = null
    }

    fun segOf(t: Double): Int? {
        if (t < lo || t > hi || grid.isEmpty() || t < grid[0]) return null
        var l = 0
        var r = grid.size - 1
        while (l < r) {
            val mid = (l + r + 1) / 2
            if (grid[mid] <= t) l = mid else r = mid - 1
        }
        return l
    }

    private fun ok(i: Int?): Boolean {
        if (i == null || i < 0 || i >= grid.size || i in failed) return false
        return grid[i] + seg > lo && grid[i] <= hi
    }

    fun feed(i: Int, score: Double?) {
        if (score == null) {
            failed.add(i)
        } else {
            known[i] = score
        }
    }

    private fun newIndices(idx: List<Int?>): List<Int> {
        val out = ArrayList<Int>()
        for (i in idx) {
            val candidates = if (i != null && i in failed) listOf(i - 1, i + 1) else listOf(i)
            for (j in candidates) {
                if (j != null && ok(j) && j !in known && j !in asked && j !in out) {
                    out.add(j)
                }
            }
        }
        return out
    }

    private fun labels(): Pair<List<Int>, List<Boolean>> {
        val ix = known.keys.sorted()
        val labs = hysteresis(ix.map { known.getValue(it) }, enter, exit)
        return ix to labs
    }

    private fun needsExt(): Boolean {
        val ext = hiExt ?: return false
        if (extended || known.isEmpty()) return false
        val (ix, labs) = labels()
        if (labs.last()) return false
        val hiI = segOf(hi) ?: return false
        if (ix.last() < hiI - k) return false
        var j = labs.size - 1
        while (j > 0 && !labs[j - 1]) j--
        return j == 0 || grid[ix[j]] <= overrun
    }

    private fun extend() {
        extended = true
        hi = hiExt!!
        maxProbes += 2 * par
    }

    fun nextWave(): List<Int> {
        val wave = nextWaveInternal()
        if (wave.isEmpty() && result != null && result!!.b == null && promoSkipped.isNotEmpty()) {
            promoFallback()
        }
        return wave
    }

    private fun promoFallback() {
        val b = promoSkipped[0]
        val (a, state) = promoPairs.getValue(b)
        val prev = result!!
        result = PlannerResult(b, state, "przejście reklamy → program (PROMO: dalszej granicy brak – pierwsza)")
        boundary = a to b
        confidence = "LOW"
        confWhy = "PROMO: po odrzuceniu pierwszej granicy ${prev.state} (${prev.why})"
    }

    private fun nextWaveInternal(): List<Int> {
        if (result != null) return emptyList()
        if (asked.size >= maxProbes) {
            if (needsExt()) {
                extend()
            } else {
                result = PlannerResult(null, "limit", "limit próbek – nie przewijam")
                return emptyList()
            }
        }
        var wave = newIndices(plan()).take(par)
        if (wave.isEmpty() && result == null && needsExt()) {
            extend()
            wave = newIndices(plan()).take(par)
        }
        if (wave.isEmpty() && result == null) {
            val labs = labels().second
            val st = if (labs.isNotEmpty() && labs.none { it }) "samo R" else "brak"
            result = PlannerResult(null, st, "nie znalazłem przejścia reklamy → program – nie przewijam")
        }
        for (i in wave) asked.add(i)
        if (wave.isNotEmpty()) rounds++
        return wave
    }

    private fun jump(lastI: Int): List<Int> {
        val hiI = segOf(hi) ?: (grid.size - 1)
        val rem = hiI - lastI
        if (rem <= 0) return emptyList()
        val pts = ArrayList<Int>()
        for (q in 0 until par) {
            val p = lastI + k * (1 shl q)
            if (p <= hiI) pts.add(p)
        }
        if (pts.size < par) {
            for (q in 1..par) {
                val p = lastI + max(1, AdSkipMath.pyRoundToInt(rem.toDouble() * q / par))
                if (p <= hiI && p !in pts) pts.add(p)
            }
        }
        return pts.sorted()
    }

    fun speculativeBoundary(freeSlots: Int, alreadyFetched: Set<Int> = emptySet(), maxGap: Int = 3): List<Int> {
        if (freeSlots <= 0 || known.isEmpty() || result != null) return emptyList()
        val (ix, labs) = labels()
        for (n in 0 until ix.size - 1) {
            val a = ix[n]
            val b = ix[n + 1]
            if (labs[n] || !labs[n + 1] || b in rejected) continue
            if (b - a <= maxGap) {
                val out = ArrayList<Int>()
                val stopAt = max(0, a - 2)
                for (c in b downTo stopAt) {
                    if (c in grid.indices && c !in alreadyFetched) {
                        out.add(c)
                        if (out.size == freeSlots) break
                    }
                }
                return out
            }
        }
        return emptyList()
    }

    private fun flickerCount(labs: List<Boolean>): Int {
        var n = 0
        var j = 0
        while (j < labs.size) {
            if (labs[j]) {
                j++
                continue
            }
            var kk = j
            while (kk < labs.size && !labs[kk]) kk++
            if (j > 0 && kk < labs.size) n++
            j = kk
        }
        return n
    }

    private fun plan(): List<Int?> {
        val g = grid
        if (known.isEmpty()) {
            val m = segOf(mOffset) ?: segOf(0.0) ?: 0
            val count = max(4, par)
            return (-1 until count - 1).map { j -> m + j * k }
        }
        val (ix, labs) = labels()
        if (flickerN != null && !flicker && flickerCount(labs) >= flickerN) {
            setFlicker()
        }
        for (n in 0 until ix.size - 1) {
            val a = ix[n]
            val b = ix[n + 1]
            if (labs[n] || !labs[n + 1] || b in rejected) continue

            val cmax = confirmAt.max()
            val win = ix.indices
                .filter { g[ix[it]] > g[b] && g[ix[it]] <= g[b] + cmax + 7.0 }
                .map { ix[it] to labs[it] }

            var earlyReject = false
            for (j in 0 until win.size - 1) {
                if (!win[j].second && !win[j + 1].second && win[j + 1].first - win[j].first == 1) {
                    earlyReject = true
                    break
                }
            }
            if (earlyReject) {
                rejected.add(b)
                continue
            }

            val reqRaw = ArrayList<Int?>()
            for (d in confirmAt) {
                val tol = min(7.0, d / 3.0)
                if (ix.none { i -> g[i] >= g[b] + d - tol && g[i] <= g[b] + d + tol }) {
                    reqRaw.add(segOf(g[b] + d))
                }
            }
            val rs = win.filter { !it.second }.map { it.first }
            for (i in rs) {
                for (j in listOf(i - 1, i + 1)) {
                    if (j > b) reqRaw.add(j)
                }
            }
            val req = newIndices(reqRaw)
            var clean = true
            if (req.isEmpty()) {
                val labsWin = ArrayList<Boolean>(win.size + 1)
                labsWin.add(true)
                for ((_, l) in win) labsWin.add(l)
                clean = labsWin.all { it }
                var twoR = false
                for (j in 0 until labsWin.size - 1) {
                    if (!labsWin[j] && !labsWin[j + 1]) {
                        twoR = true
                        break
                    }
                }
                val shortWin = win.isEmpty() || g[win.last().first] < g[b] + cmax - 7.0
                if (labsWin.count { it } < 0.8 * labsWin.size || twoR || shortWin) {
                    rejected.add(b)
                    continue
                }
            }

            val inner = ((a + 1) until b).filter { it !in failed }
            if (b - a > 1 && inner.isNotEmpty()) {
                val q = max(1, par - req.size)
                val pts = HashSet<Int>()
                for (j in 0 until q) {
                    val p = a + max(1, AdSkipMath.pyRoundToInt((b - a).toDouble() * (j + 1) / (q + 1)))
                    if (p in (a + 1) until b) pts.add(p)
                }
                val combined = newIndices(req + pts.sorted())
                return combined.ifEmpty { listOf(inner[inner.size / 2]) }
            }
            if (req.isNotEmpty()) return req

            var j = n
            while (j > 0 && !labs[j - 1]) j--
            val rFirst = ix[j]
            val pPrev = if (j > 0) ix[j - 1] else null
            val low = ArrayList<String>()
            if (g[b] - g[rFirst] < minBlock) {
                if (pPrev == null) {
                    val chk = newIndices(listOf(segOf(g[b] - minBlock - 0.5)))
                    if (chk.isNotEmpty()) return chk
                    rejected.add(b)
                    continue
                }
                if (rFirst - pPrev > 1) {
                    val q = par
                    val ptsSet = HashSet<Int>()
                    for (u in 0 until q) {
                        ptsSet.add(pPrev + max(1, AdSkipMath.pyRoundToInt((rFirst - pPrev).toDouble() * (u + 1) / (q + 1))))
                    }
                    val pts = newIndices(ptsSet.sorted())
                    if (pts.isNotEmpty()) return pts
                }
                val mbl = minBlockLow
                if (mbl == null || g[b] - g[rFirst] < mbl || rFirst - pPrev > 1) {
                    rejected.add(b)
                    continue
                }
                low.add("krótki blok ${AdSkipMath.pyRoundToInt(g[b] - g[rFirst])} s")
            }

            val startsP = labs[0]
            if (startsP && g[rFirst] > overrun) {
                result = PlannerResult(null, "samo P", "blok bez logo zaczyna się po EPG+${overrun.toInt()} s – to przerwa w programie")
                return emptyList()
            }

            if (promo && b !in promoOk) {
                val (r0, r1) = promoRange
                val rng = ((b + 1) until g.size).filter { i -> g[i] >= g[b] + r0 && g[i] <= g[b] + r1 && ok(i) }
                val rngStep = ArrayList<Int>()
                var idxStep = 0
                while (idxStep < rng.size) {
                    rngStep.add(rng[idxStep])
                    idxStep += k
                }
                val reqPromo1 = newIndices(rngStep)
                if (reqPromo1.isNotEmpty()) return reqPromo1

                val (ixNow, labsNow) = labels()
                val labMap = HashMap<Int, Boolean>(ixNow.size)
                for (t in ixNow.indices) labMap[ixNow[t]] = labsNow[t]
                val rsPromo = rng.filter { i -> labMap[i] == false }
                val reqPromo2 = newIndices(rsPromo.flatMap { i -> listOf(i - 1, i + 1) })
                if (reqPromo2.isNotEmpty()) return reqPromo2

                if (rsPromo.any { i -> labMap[i + 1] == false }) {
                    promoSkipped.add(b)
                    promoPairs[b] = a to (if (startsP) "P→R→P" else "R→P")
                    rejected.add(b)
                    continue
                }
                promoOk.add(b)
                if (rsPromo.isNotEmpty()) {
                    low.add("pojedyncze R w +60…+150 s (możliwe zapowiedzi)")
                }
            }

            if (!clean) {
                low.add("w oknie potwierdzenia pojedyncze R")
            }
            result = PlannerResult(b, if (startsP) "P→R→P" else "R→P", "przejście reklamy → program")
            boundary = a to b
            confidence = if (low.isNotEmpty()) "LOW" else "HIGH"
            confWhy = low.joinToString("; ")
            return emptyList()
        }

        if (labs.none { it }) {
            return jump(ix.last())
        }
        if (labs.all { it }) {
            val i0 = ix.first()
            val i1 = ix.last()
            val left = ArrayList<Int>()
            var p = i0 - k
            while (ok(p) && left.size < par) {
                left.add(p)
                p -= k
            }
            val right = ArrayList<Int>()
            p = i1 + k
            while (ok(p) && g[p] <= overrun && right.size < par) {
                right.add(p)
                p += k
            }
            val comb = ArrayList<Int>()
            for (j in 0 until par) {
                if (j < right.size) comb.add(right[j])
                if (j < left.size) comb.add(left[j])
            }
            val req = newIndices(comb)
            if (req.isEmpty()) {
                result = PlannerResult(null, "samo P", "logo przez całe okno – program już trwa, nie przewijam")
            }
            return req
        }
        var fr = ix.first()
        for (t in ix.indices) {
            if (!labs[t]) {
                fr = ix[t]
                break
            }
        }
        if (labs[0] && g[fr] > overrun) {
            result = PlannerResult(null, "samo P", "logo znika dopiero po EPG+${overrun.toInt()} s – przerwa w programie")
            return emptyList()
        }
        return jump(ix.last())
    }
}

suspend fun planV2(
    grid: List<Double>,
    initialThresholds: Thresholds,
    par: Int,
    promo: Boolean,
    flicker: Boolean,
    cornerFirst: Boolean,
    lo: Double = -120.0,
    hi: Double = 480.0,
    hiExt: Double = 900.0,
    minBlockLow: Double? = null,
    flickerN: Int = 3,
    fetchScores: suspend (wave: List<Int>, useCorner: Boolean) -> List<Double?>,
    tryCornerFallback: (suspend (List<Int>) -> Pair<Thresholds, List<Double?>>?)? = null,
    onSpeculative: (suspend (List<Int>) -> Unit)? = null,
): PlanV2Output {
    fun makePlanner(thr: Thresholds) = StartPlanner(
        grid = grid,
        enter = thr.enter,
        exit = thr.exit,
        lo = lo,
        hi = hi,
        par = par,
        hiExt = hiExt,
        minBlockLow = minBlockLow,
        promo = promo,
        flicker = flicker,
        flickerN = flickerN,
    )

    var activeThr = initialThresholds
    var pl = makePlanner(activeThr)
    val logs = mutableListOf(PlannerWaveLog())
    val spec = HashMap<Int, Int>()
    var extra = 0
    var switched = false

    while (true) {
        val wave = pl.nextWave()
        logs.last().waves.add(wave)
        if (wave.isEmpty()) break
        if (wave.size < par) {
            val newSpec = pl.speculativeBoundary(par - wave.size, spec.keys)
            logs.last().spec.add(newSpec)
            for (i in newSpec) spec[i] = pl.rounds
            if (newSpec.isNotEmpty() && onSpeculative != null) {
                onSpeculative(newSpec)
            }
        }
        val scores = fetchScores(wave, cornerFirst || switched)
        for (idx in wave.indices) {
            pl.feed(wave[idx], scores[idx])
        }
        if (pl.rounds == 1 && !cornerFirst && !switched && tryCornerFallback != null) {
            val ok = scores.filterNotNull()
            if (ok.isNotEmpty() && ok.all { it <= pl.exit }) {
                val cornerRes = tryCornerFallback(wave)
                if (cornerRes != null) {
                    val (cthr, rawCv) = cornerRes
                    val cv = rawCv.filterNotNull()
                    if (cv.isNotEmpty() && cv.count { it >= cthr.enter } * 2 >= cv.size) {
                        switched = true
                        extra = 1 + ceil(9.0 / par).toInt()
                        activeThr = cthr
                        pl = makePlanner(cthr)
                        spec.clear()
                        logs.add(PlannerWaveLog())
                    }
                }
            }
        }
    }

    val extraPre = if (cornerFirst) ceil(9.0 / par).toInt() else 0
    return PlanV2Output(
        planner = pl,
        logs = logs,
        spec = spec,
        extraRounds = extra + extraPre,
        switchedToCorner = switched,
        finalThresholds = activeThr,
    )
}
