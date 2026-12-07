package pl.iptv.owntv.uinuvio.adskip

import kotlin.math.max
import kotlin.math.min

data class BreakScanOutput(
    val breaks: List<AdBreakRange>,
    val probes: Int,
    val scanMs: Long,
)

/**
 * Skaner przerw śródprogramowych (reklam) dla osi czasu odtwarzacza.
 * Wykorzystuje wytrenowany model logo kanału (`ChannelModel`) oraz listę segmentów Shift HLS:
 * 1. Siatka zgrubna co ~60–75 s wyznacza kandydatów na bloki reklamowe `R`.
 * 2. Równoległe wyszukiwanie binarne (do 4 rund) zawęża początek (`P→R`) i koniec (`R→P`) każdej przerwy.
 * 3. Scalanie krótkich przerw między reklamami (< 25 s) i odrzucanie krótkich zaników logo (< 45 s).
 */
object AdSkipBreakScanner {
    const val MIN_MIDROLL_BREAK_SEC = 45.0
    const val MERGE_GAP_SEC = 25.0
    const val MAX_SCAN_DURATION_SEC = 4.0 * 3600.0
    const val MAX_BINARY_ROUNDS = 4

    private data class MidrollRegion(
        var leftLo: Int,
        var leftHi: Int,
        var hasLeftBracket: Boolean,
        var rightLo: Int,
        var rightHi: Int,
        var hasRightBracket: Boolean,
        val lastRIdx: Int,
    )

    suspend fun scanBreaks(
        grid: List<Double>,
        segS: Double,
        durationSec: Double,
        introBreak: AdBreakRange?,
        thr: Thresholds,
        preKnown: Map<Int, Double>,
        par: Int,
        fetchWave: suspend (List<Int>) -> List<Double?>,
        onProgress: ((List<AdBreakRange>) -> Unit)? = null,
    ): BreakScanOutput {
        val t0 = System.currentTimeMillis()
        val windowStartSec = max(introBreak?.endSec ?: 0.0, 0.0) + 15.0
        val windowEndSec = min(durationSec, MAX_SCAN_DURATION_SEC)
        val scanIndices = grid.indices.filter { idx ->
            val t = grid[idx]
            t in windowStartSec..windowEndSec
        }
        if (scanIndices.isEmpty()) {
            val base = mergeAndFilterBreaks(emptyList(), introBreak, durationSec)
            onProgress?.invoke(base)
            return BreakScanOutput(base, 0, System.currentTimeMillis() - t0)
        }

        val stepSec = if (durationSec > 5400.0) 75.0 else 60.0
        val coarseIndices = ArrayList<Int>(scanIndices.size / 8 + 2)
        var lastPickedSec = Double.NEGATIVE_INFINITY
        for (idx in scanIndices) {
            val t = grid[idx]
            if (t - lastPickedSec >= stepSec) {
                coarseIndices.add(idx)
                lastPickedSec = t
            }
        }
        val lastIdx = scanIndices.last()
        if (coarseIndices.isEmpty() || (coarseIndices.last() != lastIdx && grid[lastIdx] - lastPickedSec >= 20.0)) {
            coarseIndices.add(lastIdx)
        }

        val scores = HashMap<Int, Double?>(preKnown)
        var probes = 0
        val batchSize = par.coerceIn(2, 6)
        val missingCoarse = coarseIndices.filter { !scores.containsKey(it) }
        for (chunk in missingCoarse.chunked(batchSize)) {
            val vals = fetchWave(chunk)
            probes += chunk.size
            for (k in chunk.indices) {
                scores[chunk[k]] = vals.getOrNull(k)
            }
        }

        // Klasyfikacja histerezą próbek zgrubnych
        val validCoarse = ArrayList<Pair<Int, Char>>(coarseIndices.size)
        var state = 'P'
        for (idx in coarseIndices) {
            val sc = scores[idx] ?: continue
            state = when {
                sc >= thr.enter -> 'P'
                sc < thr.exit -> 'R'
                else -> state
            }
            validCoarse.add(idx to state)
        }

        // Wyznacz spójne przedziały R i nawiasy przejść P->R / R->P
        val regions = ArrayList<MidrollRegion>()
        var i = 0
        while (i < validCoarse.size) {
            if (validCoarse[i].second == 'R') {
                val rStartPos = i
                var rEndPos = i
                while (rEndPos + 1 < validCoarse.size && validCoarse[rEndPos + 1].second == 'R') {
                    rEndPos++
                }
                val rFirstIdx = validCoarse[rStartPos].first
                val rLastIdx = validCoarse[rEndPos].first
                val hasLeft = rStartPos > 0
                val leftLo = if (hasLeft) validCoarse[rStartPos - 1].first else rFirstIdx
                val hasRight = rEndPos + 1 < validCoarse.size
                val rightHi = if (hasRight) validCoarse[rEndPos + 1].first else rLastIdx

                regions.add(
                    MidrollRegion(
                        leftLo = leftLo,
                        leftHi = rFirstIdx,
                        hasLeftBracket = hasLeft,
                        rightLo = rLastIdx,
                        rightHi = rightHi,
                        hasRightBracket = hasRight,
                        lastRIdx = rLastIdx,
                    ),
                )
                i = rEndPos + 1
            } else {
                i++
            }
        }

        if (regions.isEmpty()) {
            val res = mergeAndFilterBreaks(emptyList(), introBreak, durationSec)
            onProgress?.invoke(res)
            return BreakScanOutput(res, probes, System.currentTimeMillis() - t0)
        }

        // Równoległe wyszukiwanie binarne granic każdego bloku (do 4 rund)
        data class BracketStep(val reg: MidrollRegion, val isLeft: Boolean, val mid: Int)

        repeat(MAX_BINARY_ROUNDS) {
            val steps = ArrayList<BracketStep>(regions.size * 2)
            for (reg in regions) {
                if (reg.hasLeftBracket && reg.leftHi - reg.leftLo > 1) {
                    steps.add(BracketStep(reg, isLeft = true, mid = (reg.leftLo + reg.leftHi) / 2))
                }
                if (reg.hasRightBracket && reg.rightHi - reg.rightLo > 1) {
                    steps.add(BracketStep(reg, isLeft = false, mid = (reg.rightLo + reg.rightHi) / 2))
                }
            }
            if (steps.isEmpty()) return@repeat

            val toFetch = steps.map { it.mid }.distinct().filter { !scores.containsKey(it) }
            for (chunk in toFetch.chunked(batchSize)) {
                val vals = fetchWave(chunk)
                probes += chunk.size
                for (k in chunk.indices) {
                    scores[chunk[k]] = vals.getOrNull(k)
                }
            }

            for (st in steps) {
                val sc = scores[st.mid]
                if (st.isLeft) {
                    if (sc != null && sc < thr.exit) {
                        st.reg.leftHi = st.mid
                    } else {
                        st.reg.leftLo = st.mid
                    }
                } else {
                    if (sc != null && sc >= thr.enter) {
                        st.reg.rightHi = st.mid
                    } else {
                        st.reg.rightLo = st.mid
                    }
                }
            }
        }

        val rawMidroll = regions.map { reg ->
            val startSec = grid[reg.leftHi].coerceIn(0.0, durationSec)
            val rawEnd = if (reg.hasRightBracket) grid[reg.rightHi] else (grid[reg.lastRIdx] + segS)
            val endSec = rawEnd.coerceIn(startSec, durationSec)
            AdBreakRange(startSec = startSec, endSec = endSec, isIntro = false)
        }
        val finalBreaks = mergeAndFilterBreaks(rawMidroll, introBreak, durationSec)
        onProgress?.invoke(finalBreaks)
        return BreakScanOutput(
            breaks = finalBreaks,
            probes = probes,
            scanMs = System.currentTimeMillis() - t0,
        )
    }

    fun mergeAndFilterBreaks(
        rawMidroll: List<AdBreakRange>,
        introBreak: AdBreakRange?,
        durationSec: Double,
    ): List<AdBreakRange> {
        if (durationSec <= 0.0) return emptyList()

        val clamped = rawMidroll
            .mapNotNull { b ->
                val s = b.startSec.coerceIn(0.0, durationSec)
                val e = b.endSec.coerceIn(s, durationSec)
                if (e > s) AdBreakRange(s, e, isIntro = false) else null
            }
            .sortedBy { it.startSec }

        val merged = ArrayList<AdBreakRange>(clamped.size)
        for (b in clamped) {
            if (merged.isEmpty()) {
                merged.add(b)
            } else {
                val prev = merged.last()
                if (b.startSec - prev.endSec < MERGE_GAP_SEC) {
                    merged[merged.lastIndex] = prev.copy(endSec = max(prev.endSec, b.endSec))
                } else {
                    merged.add(b)
                }
            }
        }

        val filteredMid = merged.filterTo(ArrayList(merged.size)) { b ->
            b.endSec - b.startSec >= MIN_MIDROLL_BREAK_SEC
        }

        if (introBreak != null && introBreak.endSec > 1.0) {
            val s = introBreak.startSec.coerceIn(0.0, durationSec)
            val e = introBreak.endSec.coerceIn(s, durationSec)
            if (e > 1.0) {
                if (filteredMid.isNotEmpty() && filteredMid[0].startSec <= e) {
                    filteredMid[0] = AdBreakRange(
                        startSec = min(s, filteredMid[0].startSec),
                        endSec = max(e, filteredMid[0].endSec),
                        isIntro = true,
                    )
                } else {
                    filteredMid.add(0, AdBreakRange(startSec = s, endSec = e, isIntro = true))
                }
            }
        }

        return filteredMid.sortedBy { it.startSec }
    }
}
