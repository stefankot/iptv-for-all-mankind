package pl.iptv.owntv.uinuvio.adskip

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class Thresholds(
    val median: Double,
    val enter: Double,
    val exit: Double,
)

data class ModelBox(
    val y0: Int,
    val y1: Int,
    val x0: Int,
    val x1: Int,
) {
    val width: Int get() = x1 - x0
    val height: Int get() = y1 - y0
}

class ModelComponent(
    val px: Int,
    val persist: Double,
    val box: ModelBox,
    val near: BooleanArray,
    val tZm: FloatArray,
    val tNorm: Double,
    val mask: BooleanArray? = null,
)

data class ComponentSummary(
    val px: Int,
    val persist: Double,
    val boxY0Y1X0X1: List<Int>,
)

data class ModelSummary(
    val maskPx: Int,
    val learnFrames: Int,
    val keptFrames: Int,
    val components: List<ComponentSummary>,
    val main: Int?,
    val stable: List<Int>,
)

/**
 * Wierny port `ChannelModel` i funkcji cech obrazu z `adskip_detect.py`.
 * Tablice lumy maja rozmiar W*H = 384*216 w porzadku wierszowym (y * W + x).
 */
class ChannelModel private constructor(
    val nLearn: Int,
    val kept: List<Int>,
    val preScores: List<Double>,
    val comps: List<ModelComponent>,
    val main: Int?,
    val stable: List<Int>,
    val active: List<ModelComponent>,
    val maskPx: Int,
    val mask: BooleanArray?,
) {
    fun score(g: FloatArray): Double {
        var best = 0.0
        for (c in active) {
            val y0 = c.box.y0
            val y1 = c.box.y1
            val x0 = c.box.x0
            val x1 = c.box.x1
            val bh = y1 - y0
            val bw = x1 - x0
            val cs = max(1, x0) - x0
            val ce = min(AdSkipMath.W - 1, x1) - x0
            val rs = max(1, y0) - y0
            val re = min(AdSkipMath.H - 1, y1) - y0

            val aSize = c.tZm.size
            if (aSize == 0) continue
            val a = FloatArray(aSize)
            var idx = 0
            var sum = 0.0
            for (ry in 0 until bh) {
                val gyRow = y0 + ry
                val rowBase = gyRow * AdSkipMath.W
                val hasGy = ry in rs until re
                val rowUp = (gyRow - 1) * AdSkipMath.W
                val rowDn = (gyRow + 1) * AdSkipMath.W
                val nearBase = ry * bw
                for (rx in 0 until bw) {
                    if (!c.near[nearBase + rx]) continue
                    val gxCol = x0 + rx
                    val gxVal = if (rx in cs until ce) {
                        g[rowBase + gxCol + 1] - g[rowBase + gxCol - 1]
                    } else {
                        0f
                    }
                    val gyVal = if (hasGy) {
                        g[rowDn + gxCol] - g[rowUp + gxCol]
                    } else {
                        0f
                    }
                    val mag = abs(gxVal) + abs(gyVal)
                    a[idx++] = mag
                    sum += mag
                }
            }
            val mean = sum / aSize
            var normSq = 0.0
            var dot = 0.0
            for (k in 0 until aSize) {
                val azm = a[k] - mean
                normSq += azm * azm
                dot += azm * c.tZm[k]
            }
            val aNorm = sqrt(normSq)
            if (aNorm > 1e-3 * sqrt(aSize.toDouble()) && c.tNorm > 0.0) {
                val ncc = dot / (aNorm * c.tNorm)
                if (ncc > best) best = ncc
            }
        }
        return best
    }

    fun mainWidth(): Int {
        val m = main ?: return 0
        return comps[m].box.width
    }

    fun isNewsBar(): Boolean = maskPx > 1800 || mainWidth() > 0.5 * AdSkipMath.W

    fun summary(): ModelSummary = ModelSummary(
        maskPx = maskPx,
        learnFrames = nLearn,
        keptFrames = kept.size,
        components = comps.map {
            ComponentSummary(
                px = it.px,
                persist = AdSkipMath.pyRound(it.persist, 2),
                boxY0Y1X0X1 = listOf(it.box.y0, it.box.y1, it.box.x0, it.box.x1),
            )
        },
        main = main,
        stable = stable,
    )

    companion object {
        private const val W = AdSkipMath.W
        private const val H = AdSkipMath.H
        private const val SIZE = W * H

        fun train(
            lumas: List<FloatArray>,
            prePersist: Double = 0.45,
            keepFrac: Double = 0.6,
            persist: Double = 0.80,
            minPx: Int = 12,
            region: BooleanArray? = null,
        ): ChannelModel {
            val nLearn = lumas.size
            if (nLearn == 0) {
                return ChannelModel(0, emptyList(), emptyList(), emptyList(), null, emptyList(), emptyList(), 0, BooleanArray(SIZE))
            }
            val gAll = Array(nLearn) { i -> gradientMag(lumas[i]) }
            val edgeAll = Array(nLearn) { i ->
                val g = gAll[i]
                BooleanArray(SIZE) { p ->
                    (g[p] > AdSkipMath.LEARN_EDGE) && (region == null || region[p])
                }
            }

            // Etap 1: maska wstepna i odrzucenie klatek z reklam
            val preMaskRaw = BooleanArray(SIZE)
            for (p in 0 until SIZE) {
                var cnt = 0
                for (i in 0 until nLearn) {
                    if (edgeAll[i][p]) cnt++
                }
                if (cnt.toDouble() / nLearn >= prePersist) {
                    preMaskRaw[p] = true
                }
            }
            val m0 = cleanMask(preMaskRaw, lumas)
            val m0IdxList = ArrayList<Int>()
            for (p in 0 until SIZE) {
                if (m0[p]) m0IdxList.add(p)
            }
            val m0Idx = m0IdxList.toIntArray()

            val s0 = DoubleArray(nLearn)
            val keep: List<Int>
            if (m0Idx.size >= minPx) {
                for (i in 0 until nLearn) {
                    val d = dilate(edgeAll[i], W, H)
                    var hits = 0
                    for (p in m0Idx) {
                        if (d[p]) hits++
                    }
                    s0[i] = hits.toDouble() / m0Idx.size
                }
                val k = max(4, ceil(nLearn * keepFrac).toInt()).coerceAtMost(nLearn)
                keep = (0 until nLearn).sortedByDescending { s0[it] }.take(k)
            } else {
                keep = (0 until nLearn).toList()
            }
            val preScores = s0.map { AdSkipMath.pyRound(it, 3) }
            val kept = keep.sorted()

            // Etap 2: maska koncowa tylko z klatek programu
            val kCount = keep.size
            val persistMap = DoubleArray(SIZE)
            val finalRaw = BooleanArray(SIZE)
            for (p in 0 until SIZE) {
                var cnt = 0
                for (ki in keep) {
                    if (edgeAll[ki][p]) cnt++
                }
                val pv = cnt.toDouble() / kCount
                persistMap[p] = pv
                if (pv >= persist) finalRaw[p] = true
            }
            val keptLumas = keep.map { lumas[it] }
            val m = cleanMask(finalRaw, keptLumas)
            val (lab, nComps) = components(m, W, H, reach = 2)

            val comps = ArrayList<ModelComponent>()
            for (compId in 1..nComps) {
                var px = 0
                var yMin = H
                var yMax = -1
                var xMin = W
                var xMax = -1
                for (y in 0 until H) {
                    val base = y * W
                    for (x in 0 until W) {
                        if (lab[base + x] == compId) {
                            px++
                            if (y < yMin) yMin = y
                            if (y > yMax) yMax = y
                            if (x < xMin) xMin = x
                            if (x > xMax) xMax = x
                        }
                    }
                }
                if (px < minPx) continue

                val y0 = max(0, yMin - 2)
                val y1 = min(H, yMax + 3)
                val x0 = max(0, xMin - 2)
                val x1 = min(W, xMax + 3)
                val box = ModelBox(y0, y1, x0, x1)
                val bw = box.width
                val bh = box.height

                val cInBox = BooleanArray(bw * bh)
                var persistSum = 0.0
                val compMask = BooleanArray(SIZE)
                for (y in y0 until y1) {
                    val rowBase = y * W
                    val boxRowBase = (y - y0) * bw
                    for (x in x0 until x1) {
                        val p = rowBase + x
                        if (lab[p] == compId) {
                            cInBox[boxRowBase + (x - x0)] = true
                            compMask[p] = true
                            persistSum += persistMap[p]
                        }
                    }
                }
                val near = dilate(cInBox, bw, bh)
                var nearCount = 0
                for (b in near) if (b) nearCount++

                val t = DoubleArray(nearCount)
                var ti = 0
                var tSum = 0.0
                for (ry in 0 until bh) {
                    val rowBase = (y0 + ry) * W
                    val nearBase = ry * bw
                    for (rx in 0 until bw) {
                        if (!near[nearBase + rx]) continue
                        val p = rowBase + x0 + rx
                        var mSum = 0.0
                        for (ki in keep) {
                            mSum += gAll[ki][p]
                        }
                        val mMean = mSum / kCount
                        t[ti++] = mMean
                        tSum += mMean
                    }
                }
                val tMean = if (nearCount > 0) tSum / nearCount else 0.0
                val tZm = FloatArray(nearCount)
                var normSq = 0.0
                for (j in 0 until nearCount) {
                    val dz = t[j] - tMean
                    tZm[j] = dz.toFloat()
                    normSq += dz * dz
                }
                val tNorm = sqrt(normSq)
                comps.add(
                    ModelComponent(
                        px = px,
                        persist = persistSum / px,
                        box = box,
                        near = near,
                        tZm = tZm,
                        tNorm = tNorm,
                        mask = compMask,
                    ),
                )
            }

            val fullMask = BooleanArray(SIZE)
            var maskPx = 0
            for (c in comps) {
                val cm = c.mask ?: continue
                for (p in 0 until SIZE) {
                    if (cm[p] && !fullMask[p]) {
                        fullMask[p] = true
                        maskPx++
                    }
                }
            }

            val order = comps.indices.sortedBy { i -> -(comps[i].persist * comps[i].px) }
            val main = order.firstOrNull()
            val stable = if (main != null) {
                order.filter { comps[it].persist >= 0.9 && it != main }.take(3)
            } else {
                emptyList()
            }
            val active = if (main != null) {
                listOf(comps[main]) + stable.map { comps[it] }
            } else {
                emptyList()
            }
            return ChannelModel(
                nLearn = nLearn,
                kept = kept,
                preScores = preScores,
                comps = comps,
                main = main,
                stable = stable,
                active = active,
                maskPx = maskPx,
                mask = fullMask,
            )
        }

        fun fromCached(
            nLearn: Int,
            kept: List<Int>,
            comps: List<ModelComponent>,
            main: Int?,
            stable: List<Int>,
            maskPx: Int,
        ): ChannelModel {
            val active = if (main != null && main in comps.indices) {
                listOf(comps[main]) + stable.mapNotNull { comps.getOrNull(it) }
            } else {
                emptyList()
            }
            return ChannelModel(
                nLearn = nLearn,
                kept = kept,
                preScores = emptyList(),
                comps = comps,
                main = main,
                stable = stable,
                active = active,
                maskPx = maskPx,
                mask = null,
            )
        }

        fun gradientMag(g: FloatArray, w: Int = W, h: Int = H): FloatArray {
            val out = FloatArray(w * h)
            for (y in 0 until h) {
                val row = y * w
                val hasY = y in 1 until (h - 1)
                val up = (y - 1) * w
                val dn = (y + 1) * w
                for (x in 0 until w) {
                    val gx = if (x in 1 until (w - 1)) g[row + x + 1] - g[row + x - 1] else 0f
                    val gy = if (hasY) g[dn + x] - g[up + x] else 0f
                    out[row + x] = abs(gx) + abs(gy)
                }
            }
            return out
        }

        fun dilate(b: BooleanArray, w: Int, h: Int): BooleanArray {
            val d = b.copyOf()
            for (y in 1 until h) {
                val cur = y * w
                val prev = (y - 1) * w
                for (x in 0 until w) {
                    if (b[prev + x]) d[cur + x] = true
                }
            }
            for (y in 0 until h - 1) {
                val cur = y * w
                val next = (y + 1) * w
                for (x in 0 until w) {
                    if (b[next + x]) d[cur + x] = true
                }
            }
            val e = d.copyOf()
            for (y in 0 until h) {
                val row = y * w
                for (x in 1 until w) {
                    if (d[row + x - 1]) e[row + x] = true
                }
                for (x in 0 until w - 1) {
                    if (d[row + x + 1]) e[row + x] = true
                }
            }
            return e
        }

        fun components(mask: BooleanArray, w: Int = W, h: Int = H, reach: Int = 2): Pair<IntArray, Int> {
            val lab = IntArray(w * h)
            var n = 0
            val stackY = IntArray(w * h)
            val stackX = IntArray(w * h)
            for (y0 in 0 until h) {
                val row0 = y0 * w
                for (x0 in 0 until w) {
                    if (!mask[row0 + x0] || lab[row0 + x0] != 0) continue
                    n++
                    var sp = 0
                    stackY[sp] = y0
                    stackX[sp] = x0
                    sp++
                    lab[row0 + x0] = n
                    while (sp > 0) {
                        sp--
                        val y = stackY[sp]
                        val x = stackX[sp]
                        val yy0 = max(0, y - reach)
                        val yy1 = min(h - 1, y + reach)
                        val xx0 = max(0, x - reach)
                        val xx1 = min(w - 1, x + reach)
                        for (yy in yy0..yy1) {
                            val rBase = yy * w
                            for (xx in xx0..xx1) {
                                val p = rBase + xx
                                if (mask[p] && lab[p] == 0) {
                                    lab[p] = n
                                    stackY[sp] = yy
                                    stackX[sp] = xx
                                    sp++
                                }
                            }
                        }
                    }
                }
            }
            return lab to n
        }

        private fun cleanMask(src: BooleanArray, lumas: List<FloatArray>): BooleanArray {
            val m = src.copyOf()
            for (y in 0 until 4) {
                val rTop = y * W
                val rBot = (H - 1 - y) * W
                for (x in 0 until W) {
                    m[rTop + x] = false
                    m[rBot + x] = false
                }
            }
            for (y in 0 until H) {
                val row = y * W
                for (x in 0 until 4) {
                    m[row + x] = false
                    m[row + W - 1 - x] = false
                }
            }

            val candRows = ArrayList<Int>()
            for (y in 0 until H) {
                val row = y * W
                var cnt = 0
                for (x in 0 until W) if (m[row + x]) cnt++
                if (cnt.toDouble() / W > 0.5) candRows.add(y)
            }
            val candCols = ArrayList<Int>()
            for (x in 0 until W) {
                var cnt = 0
                for (y in 0 until H) if (m[y * W + x]) cnt++
                if (cnt.toDouble() / H > 0.5) candCols.add(x)
            }
            if (candRows.isEmpty() && candCols.isEmpty()) return m

            val med = FloatArray(SIZE)
            val n = lumas.size
            if (n > 0) {
                val buf = FloatArray(n)
                for (p in 0 until SIZE) {
                    for (i in 0 until n) buf[i] = lumas[i][p]
                    buf.sort()
                    med[p] = if (n % 2 == 1) buf[n / 2] else (buf[n / 2 - 1] + buf[n / 2]) * 0.5f
                }
            }

            for (y in candRows) {
                val yStart = if (y < H / 2) 0 else y + 1
                val yEnd = if (y < H / 2) y else H
                val rowsBeyond = yEnd - yStart
                if (rowsBeyond > 0) {
                    var sum = 0.0
                    for (yy in yStart until yEnd) {
                        val row = yy * W
                        for (x in 0 until W) sum += med[row + x]
                    }
                    if (sum / (rowsBeyond * W) < 15.0) {
                        val row = y * W
                        for (x in 0 until W) m[row + x] = false
                    }
                }
            }
            for (x in candCols) {
                val xStart = if (x < W / 2) 0 else x + 1
                val xEnd = if (x < W / 2) x else W
                val colsBeyond = xEnd - xStart
                if (colsBeyond > 0) {
                    var sum = 0.0
                    for (y in 0 until H) {
                        val row = y * W
                        for (xx in xStart until xEnd) sum += med[row + xx]
                    }
                    if (sum / (H * colsBeyond) < 15.0) {
                        for (y in 0 until H) m[y * W + x] = false
                    }
                }
            }
            return m
        }

        fun cornerRegion(fw: Double = 0.20, fh: Double = 0.20): BooleanArray {
            val r = BooleanArray(SIZE)
            val cw = (W * fw).roundToInt()
            val ch = (H * fh).roundToInt()
            for (y in 0 until H) {
                val inY = y < ch || y >= H - ch
                if (!inY) continue
                val row = y * W
                for (x in 0 until cw) {
                    r[row + x] = true
                    r[row + (W - 1 - x)] = true
                }
            }
            return r
        }

        fun cornerModel(lumas: List<FloatArray>): ChannelModel =
            train(lumas, region = cornerRegion(), minPx = 8)
    }
}

fun thresholds(programmeScores: List<Double>): Thresholds {
    val med = AdSkipMath.medianDouble(programmeScores)
    return Thresholds(
        median = med,
        enter = 0.50 * med,
        exit = 0.30 * med,
    )
}

fun modelThresholds(model: ChannelModel, lumas: List<FloatArray>): Pair<Thresholds, List<Double>> {
    val ls = lumas.map { model.score(it) }
    val progScores = if (model.kept.isNotEmpty()) model.kept.map { ls[it] } else ls
    return thresholds(progScores) to ls
}

fun maskUsable(model: ChannelModel, thr: Thresholds, minMedian: Double = 0.15): Boolean =
    model.active.isNotEmpty() && thr.median >= minMedian

fun alwaysOnFrac(learnScores: List<Double>, thr: Thresholds): Double {
    if (learnScores.isEmpty()) return 0.0
    val cut = 0.5 * thr.median
    return learnScores.count { it > cut }.toDouble() / learnScores.size
}

fun flickerStatic(
    componentCount: Int,
    learnScores: List<Double>,
    kept: List<Int>,
    nComps: Int = 10,
    cv: Double = 0.35,
): Boolean {
    if (componentCount <= nComps) return false
    val ps = if (kept.isNotEmpty()) kept.map { learnScores[it] } else learnScores
    if (ps.size <= 3) return false
    val med = max(1e-6, AdSkipMath.medianDouble(ps))
    return AdSkipMath.populationStd(ps) / med > cv
}

fun flickerStatic(model: ChannelModel, learnScores: List<Double>, nComps: Int = 10, cv: Double = 0.35): Boolean =
    flickerStatic(model.comps.size, learnScores, model.kept, nComps, cv)

fun hysteresis(scores: List<Double>, enter: Double, exit: Double): List<Boolean> {
    var init: Boolean? = null
    for (s in scores) {
        if (s >= enter || s <= exit) {
            init = s >= enter
            break
        }
    }
    val initial = init ?: (scores.isNotEmpty() && scores[0] >= (enter + exit) * 0.5)
    val out = ArrayList<Boolean>(scores.size)
    var state = initial
    for (s in scores) {
        if (state && s <= exit) {
            state = false
        } else if (!state && s >= enter) {
            state = true
        }
        out.add(state)
    }
    return out
}
