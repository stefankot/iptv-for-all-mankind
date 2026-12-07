package pl.iptv.owntv.uinuvio.adskip

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

class AdSkipModelSamplesTest {

    private fun resolveAdskipDir(): File {
        val fromCl = javaClass.classLoader?.getResource("adskip/model_samples")?.toURI()?.let(::File)
        if (fromCl != null && fromCl.isDirectory) return fromCl.parentFile
        val candidates = listOf(
            File("src/test/resources/adskip"),
            File("ui-nuvio/src/test/resources/adskip"),
        )
        return candidates.firstOrNull { File(it, "model_samples").isDirectory }
            ?: error("Missing test resources dir adskip/model_samples")
    }

    private fun loadGrayPng(file: File): FloatArray {
        val img = ImageIO.read(file) ?: error("Cannot read PNG: $file")
        val w = img.width
        val h = img.height
        val raster = img.raster
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                out[row + x] = raster.getSample(x, y, 0).toFloat()
            }
        }
        return out
    }

    private fun JSONArray.toIntList(): List<Int> = (0 until length()).map { getInt(it) }
    private fun JSONArray.toDoubleList(): List<Double> = (0 until length()).map { getDouble(it) }

    private fun close(a: Double, b: Double, tol: Double = 1e-4): Boolean = abs(a - b) <= tol

    private fun loadChannelMemory(memoryFile: File, channel: String, sEpoch: Double): BumperLibrary {
        val root = JSONObject(memoryFile.readText(Charsets.UTF_8))
        val ch = root.optJSONObject(channel) ?: return BumperLibrary()
        val progs = ch.getJSONArray("programmes")
        val entries = ArrayList<BumperEntry>()
        for (i in 0 until progs.length()) {
            val prog = progs.getJSONObject(i)
            if (abs(prog.getDouble("S") - sEpoch) < 3.0 * 3600.0) continue
            val bumpers = prog.optJSONArray("bumpers") ?: continue
            for (bi in 0 until bumpers.length()) {
                val b = bumpers.getJSONObject(bi)
                val vecArr = b.getJSONArray("vec")
                val vec = FloatArray(vecArr.length()) { k -> vecArr.getDouble(k).toFloat() }
                val hash = java.lang.Long.parseUnsignedLong(b.getString("hash"))
                entries.add(
                    BumperEntry(
                        hash = hash,
                        vec = vec,
                        role = b.getString("role"),
                        word = if (b.isNull("word")) null else b.getString("word"),
                        src = b.optString("src", ""),
                        n = 1,
                    ),
                )
            }
        }
        return BumperLibrary(entries)
    }

    private fun checkModel(
        errs: MutableList<String>,
        sampleDir: File,
        label: String,
        exp: JSONObject,
        frames: Map<Int, FloatArray>,
        maskPngName: String,
        builder: (List<FloatArray>) -> ChannelModel,
    ): ChannelModel {
        val learnIdx = exp.getJSONArray("learn_idx").toIntList()
        val lum = learnIdx.map { frames.getValue(it) }
        val model = builder(lum)
        val (thr, ls) = modelThresholds(model, lum)

        val wantMask = loadGrayPng(File(sampleDir, maskPngName)).map { it > 127f }.toBooleanArray()
        val gotMask = model.mask!!
        var diffPx = 0
        for (i in wantMask.indices) {
            if (gotMask[i] != wantMask[i]) diffPx++
        }
        if (diffPx != 0) {
            errs.add("$label: mask differs in $diffPx px")
        }

        val summary = model.summary()
        val expSummary = exp.getJSONObject("summary")
        if (summary.maskPx != expSummary.getInt("mask_px") ||
            summary.learnFrames != expSummary.getInt("learn_frames") ||
            summary.keptFrames != expSummary.getInt("kept_frames") ||
            summary.main != (if (expSummary.isNull("main")) null else expSummary.getInt("main")) ||
            summary.stable != expSummary.getJSONArray("stable").toIntList()
        ) {
            errs.add("$label: summary mismatch got=$summary exp=$expSummary")
        }
        val expComps = expSummary.getJSONArray("components")
        if (summary.components.size != expComps.length()) {
            errs.add("$label: components count ${summary.components.size} != ${expComps.length()}")
        } else {
            for (ci in summary.components.indices) {
                val gc = summary.components[ci]
                val ec = expComps.getJSONObject(ci)
                if (gc.px != ec.getInt("px") ||
                    !close(gc.persist, ec.getDouble("persist"), 1e-9) ||
                    gc.boxY0Y1X0X1 != ec.getJSONArray("box_y0y1x0x1").toIntList()
                ) {
                    errs.add("$label: comp[$ci] $gc != $ec")
                }
            }
        }

        if (model.kept != exp.getJSONArray("kept").toIntList()) {
            errs.add("$label: kept ${model.kept} != ${exp.getJSONArray("kept")}")
        }

        val expThr = exp.getJSONObject("thresholds")
        if (!close(thr.median, expThr.getDouble("median")) ||
            !close(thr.enter, expThr.getDouble("enter")) ||
            !close(thr.exit, expThr.getDouble("exit"))
        ) {
            errs.add("$label: thresholds $thr != $expThr")
        }

        val expLs = exp.getJSONArray("learn_scores").toDoubleList()
        for (i in ls.indices) {
            if (!close(ls[i], expLs[i])) {
                errs.add("$label: learn_scores[$i] ${ls[i]} != ${expLs[i]}")
                break
            }
        }
        return model
    }

    @Test
    fun verifyAll5ModelSamples() {
        val adskipDir = resolveAdskipDir()
        val samplesRoot = File(adskipDir, "model_samples")
        val memoryFile = File(adskipDir, "pamiec_kanalow.json")
        val dirs = samplesRoot.listFiles { f -> f.isDirectory }?.sortedBy { it.name }.orEmpty()
        assertEquals("Expected 5 model_samples dirs", 5, dirs.size)

        val failures = ArrayList<String>()
        for (dir in dirs) {
            val exp = JSONObject(File(dir, "expected.json").readText(Charsets.UTF_8))
            val errs = ArrayList<String>()
            val frames = File(dir, "frames").listFiles { f -> f.name.endsWith(".png") }
                .orEmpty()
                .associate { f -> f.name.removeSuffix(".png").toInt() to loadGrayPng(f) }

            val wm = checkModel(errs, dir, "warm", exp.getJSONObject("warm"), frames, "mask_warm.png") {
                ChannelModel.train(it)
            }
            var cm: ChannelModel? = null
            if (exp.has("corner") && !exp.isNull("corner")) {
                cm = checkModel(errs, dir, "corner", exp.getJSONObject("corner"), frames, "mask_corner.png") {
                    ChannelModel.cornerModel(it)
                }
            }

            val warmScores = exp.getJSONObject("frame_scores_warm")
            val cornerScores = if (exp.has("frame_scores_corner") && !exp.isNull("frame_scores_corner")) {
                exp.getJSONObject("frame_scores_corner")
            } else {
                null
            }
            for ((idx, g) in frames) {
                val key = idx.toString()
                if (!close(wm.score(g), warmScores.getDouble(key))) {
                    errs.add("warm frame_score[$idx] ${wm.score(g)} != ${warmScores.getDouble(key)}")
                }
                if (cm != null && cornerScores != null && !close(cm.score(g), cornerScores.getDouble(key))) {
                    errs.add("corner frame_score[$idx] ${cm.score(g)} != ${cornerScores.getDouble(key)}")
                }
            }

            val bd = if (exp.has("boundary") && !exp.isNull("boundary")) exp.getJSONObject("boundary") else null
            if (bd != null) {
                val mdl = if (bd.getString("model") == "corner") cm!! else wm
                val kfArr = bd.getJSONArray("keyframes")
                val rows = ArrayList<Triple<Double, Double, FloatArray>>(kfArr.length())
                val gs = ArrayList<FloatArray>(kfArr.length())
                for (ki in 0 until kfArr.length()) {
                    val r = kfArr.getJSONObject(ki)
                    val g = loadGrayPng(File(dir, r.getString("file")))
                    gs.add(g)
                    val sc = mdl.score(g)
                    val t = r.getDouble("t")
                    rows.add(Triple(t, sc, g))
                    if (!close(sc, r.getDouble("score"))) {
                        errs.add("boundary kf[${r.getString("file")}] score $sc != ${r.getDouble("score")}")
                    }
                    val dh = dhashHex(dhash(g))
                    if (dh != r.getString("dhash")) {
                        errs.add("boundary kf[${r.getString("file")}] dhash $dh != ${r.getString("dhash")}")
                    }
                    val cv = centreVec(g)
                    val head = r.getJSONArray("centre_vec_head").toDoubleList()
                    for (hi in head.indices) {
                        if (!close(cv[hi].toDouble(), head[hi], 1e-5)) {
                            errs.add("boundary kf[${r.getString("file")}] centre_vec[$hi] ${cv[hi]} != ${head[hi]}")
                            break
                        }
                    }
                    val l1 = cv.sumOf { abs(it.toDouble()) }
                    if (!close(l1, r.getDouble("centre_vec_l1"), 1e-3)) {
                        errs.add("boundary kf[${r.getString("file")}] centre_vec_l1 $l1 != ${r.getDouble("centre_vec_l1")}")
                    }
                }

                val cuts = hardCuts(rows.map { it.first to it.third })
                val wantCuts = bd.getJSONArray("hard_cuts")
                if (cuts.size != wantCuts.length()) {
                    errs.add("hard_cuts size ${cuts.size} != ${wantCuts.length()}")
                } else {
                    for (ci in cuts.indices) {
                        val wc = wantCuts.getJSONArray(ci)
                        if (!close(cuts[ci].t, wc.getDouble(0), 1e-3) || !close(cuts[ci].chi2, wc.getDouble(1))) {
                            errs.add("hard_cut[$ci] ${cuts[ci]} != (${wc.getDouble(0)}, ${wc.getDouble(1)})")
                        }
                    }
                }

                val sEpoch = java.time.LocalDateTime.parse(
                    exp.getString("epg_start_utc").replace(" ", "T"),
                ).toEpochSecond(java.time.ZoneOffset.UTC).toDouble()
                val lib = loadChannelMemory(memoryFile, exp.getString("channel"), sEpoch)
                val ends = boardEnds(rows, lib)

                val fx = JSONObject(File(adskipDir, "programmes/${exp.getString("id")}.json").readText(Charsets.UTF_8))
                val landCalls = fx.getJSONArray("land_calls")
                val matchingCall = (0 until landCalls.length())
                    .map { landCalls.getJSONObject(it) }
                    .firstOrNull { it.getJSONObject("inputs").getJSONArray("keyframes").length() == rows.size }
                if (matchingCall == null) {
                    errs.add("missing land_call with ${rows.size} keyframes in programmes/${exp.getString("id")}.json")
                } else {
                    val inputs = matchingCall.getJSONObject("inputs")
                    val fxKfs = inputs.getJSONArray("keyframes")
                    for (ki in rows.indices) {
                        val pair = fxKfs.getJSONArray(ki)
                        if (!close(rows[ki].first, pair.getDouble(0), 1e-3) ||
                            !close(rows[ki].second, pair.getDouble(1))
                        ) {
                            errs.add("boundary kf[$ki] disagrees with programme fixture")
                            break
                        }
                    }
                    val wantEnds = inputs.getJSONArray("ad_end").toDoubleList().sorted()
                    val gotEnds = ends.sorted()
                    if (gotEnds.size != wantEnds.size ||
                        gotEnds.zip(wantEnds).any { (a, b) -> !close(a, b, 1e-3) }
                    ) {
                        errs.add("board_ends $gotEnds != $wantEnds")
                    }
                }
            }

            if (errs.isNotEmpty()) {
                failures.add("${exp.getString("id")}: ${errs.joinToString(" | ")}")
            }
        }

        assertTrue("Model sample failures (${failures.size}/5):\n${failures.joinToString("\n")}", failures.isEmpty())
    }
}
