package pl.iptv.owntv.uinuvio.adskip

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class AdSkipFixturesTest {

    private fun resolveAdskipDir(): File {
        val fromCl = javaClass.classLoader?.getResource("adskip/programmes")?.toURI()?.let(::File)
        if (fromCl != null && fromCl.isDirectory) return fromCl.parentFile
        val candidates = listOf(
            File("src/test/resources/adskip"),
            File("ui-nuvio/src/test/resources/adskip"),
        )
        return candidates.firstOrNull { File(it, "programmes").isDirectory }
            ?: error("Missing test resources dir adskip/programmes")
    }

    private fun JSONArray.toDoubleList(): List<Double> =
        (0 until length()).map { getDouble(it) }

    private fun JSONArray.toIntList(): List<Int> =
        (0 until length()).map { getInt(it) }

    private fun JSONArray.toStringList(): List<String> =
        (0 until length()).map { getString(it) }

    private fun JSONArray.toNullableDoubleList(): List<Double?> =
        (0 until length()).map { if (isNull(it)) null else getDouble(it) }

    private fun checkProfile(fx: JSONObject): ProfileDecision {
        val pr = fx.getJSONObject("profile")
        val models = fx.getJSONObject("models")
        val warm = models.getJSONObject("warm")
        val corner = if (models.has("corner") && !models.isNull("corner")) models.getJSONObject("corner") else null
        val thrObj = warm.getJSONObject("thresholds")
        val thr = Thresholds(
            median = thrObj.getDouble("median"),
            enter = thrObj.getDouble("enter"),
            exit = thrObj.getDouble("exit"),
        )
        return AdSkipProfile.decide(
            warmUsable = warm.getBoolean("usable"),
            warmMaskPx = warm.getInt("mask_px"),
            warmMainWidth = warm.getInt("main_width"),
            warmComponentCount = warm.getJSONObject("summary").getJSONArray("components").length(),
            warmKept = warm.getJSONArray("kept").toIntList(),
            warmThresholds = thr,
            warmLearnScores = warm.getJSONArray("learn_scores").toNullableDoubleList(),
            cornerUsable = corner?.getBoolean("usable") == true,
            promo = pr.getBoolean("promo"),
            bumperRoles = pr.getJSONArray("bumper_roles").toStringList(),
            alwaysFracMemory = pr.optJSONArray("always_frac_memory")?.toDoubleList().orEmpty(),
        )
    }

    @Test
    fun verifyAll120Programmes() = runBlocking {
        val dir = File(resolveAdskipDir(), "programmes")
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?.sortedBy { it.name }
            .orEmpty()
        assertEquals("Expected 120 programme fixture files", 120, files.size)

        val failures = ArrayList<String>()
        for (file in files) {
            val fx = JSONObject(file.readText(Charsets.UTF_8))
            val id = fx.getString("id")
            val errs = ArrayList<String>()

            // 1. Profile check
            val pr = fx.getJSONObject("profile")
            val prof = checkProfile(fx)
            if (prof.name != pr.getString("name") ||
                prof.news != pr.getBoolean("news") ||
                prof.always != pr.getBoolean("always") ||
                prof.flicker != pr.getBoolean("flicker") ||
                prof.mask != pr.getString("mask")
            ) {
                errs.add("profile mismatch: got=$prof expected=${pr}")
            }

            // 2. land_v2 calls (with black and expected_no_black)
            val landCalls = fx.getJSONArray("land_calls")
            for (ci in 0 until landCalls.length()) {
                val lc = landCalls.getJSONObject(ci)
                val inp = lc.getJSONObject("inputs")
                val exp = lc.getJSONObject("expected")
                val kfsArr = inp.getJSONArray("keyframes")
                val kfs = (0 until kfsArr.length()).map { k ->
                    val row = kfsArr.getJSONArray(k)
                    KeyframeScore(row.getDouble(0), row.getDouble(1))
                }
                val silArr = inp.getJSONArray("silence")
                val silence = (0 until silArr.length()).map { k ->
                    val row = silArr.getJSONArray(k)
                    TimeRange(row.getDouble(0), row.getDouble(1))
                }
                val blkArr = inp.getJSONArray("black")
                val black = (0 until blkArr.length()).map { k ->
                    val row = blkArr.getJSONArray(k)
                    TimeRange(row.getDouble(0), row.getDouble(1))
                }
                val cutsArr = inp.getJSONArray("cuts")
                val cuts = (0 until cutsArr.length()).map { k ->
                    val row = cutsArr.getJSONArray(k)
                    HardCut(row.getDouble(0), row.getDouble(1))
                }
                val adEnd = inp.getJSONArray("ad_end").toDoubleList()
                val enter = inp.getDouble("enter")
                val exit = inp.getDouble("exit")
                val news = inp.getBoolean("news")

                val res = landV2(
                    keyframes = kfs,
                    enter = enter,
                    exit = exit,
                    silence = silence,
                    black = black,
                    news = news,
                    cuts = cuts,
                    adEnd = adEnd,
                )
                val expLand = if (exp.isNull("landing")) null else exp.getDouble("landing")
                val expWhy = exp.getString("why")
                val expConf = if (exp.isNull("conf")) null else exp.getString("conf")
                val sameLand = (res.landing == null && expLand == null) ||
                    (res.landing != null && expLand != null && abs(res.landing - expLand) < 1e-9)
                if (!sameLand || res.why != expWhy || res.conf != expConf) {
                    errs.add("land_v2[$ci] mismatch: got=$res exp=($expLand,$expWhy,$expConf)")
                }

                if (lc.has("expected_no_black") && !lc.isNull("expected_no_black")) {
                    val nb = lc.getJSONObject("expected_no_black")
                    val resNb = landV2(
                        keyframes = kfs,
                        enter = enter,
                        exit = exit,
                        silence = silence,
                        black = emptyList(),
                        news = news,
                        cuts = cuts,
                        adEnd = adEnd,
                    )
                    val nbLand = if (nb.isNull("landing")) null else nb.getDouble("landing")
                    val nbWhy = nb.getString("why")
                    val nbConf = if (nb.isNull("conf")) null else nb.getString("conf")
                    val sameNb = (resNb.landing == null && nbLand == null) ||
                        (resNb.landing != null && nbLand != null && abs(resNb.landing - nbLand) < 1e-9)
                    if (!sameNb || resNb.why != nbWhy || resNb.conf != nbConf) {
                        errs.add("land_v2_no_black[$ci] mismatch: got=$resNb exp=($nbLand,$nbWhy,$nbConf)")
                    }
                }
            }

            // 3. Planners for par 4 / 6 / 8
            val grid = fx.getJSONArray("grid").toDoubleList()
            val models = fx.getJSONObject("models")
            val warm = models.getJSONObject("warm")
            val corner = if (models.has("corner") && !models.isNull("corner")) models.getJSONObject("corner") else null
            val cornerFirst = prof.mask != AdSkipProfile.MASK_WARM
            val plannersObj = fx.getJSONObject("planners")
            val expectedObj = fx.getJSONObject("expected")

            for (par in listOf(4, 6, 8)) {
                val parKey = "par$par"
                val exp = expectedObj.getJSONObject(parKey)
                if (prof.immediateState != null || !plannersObj.has(parKey)) {
                    if (exp.getString("state") != "samo P" || exp.getDouble("landing") != 0.0) {
                        errs.add("$parKey expected samo P without planner, got ${exp.getString("state")}")
                    }
                    continue
                }
                val rec = plannersObj.getJSONArray(parKey)
                val first = rec.getJSONObject(0)
                val kw = first.getJSONObject("kwargs")
                val mainScores = (if (cornerFirst) corner!! else warm).getJSONObject("scores")
                val cornerScores = corner?.getJSONObject("scores")

                fun scoreOf(scoresObj: JSONObject, idx: Int): Double? {
                    val key = idx.toString()
                    if (!scoresObj.has(key)) {
                        error("$id $parKey asked for missing score index $idx")
                    }
                    return if (scoresObj.isNull(key)) null else scoresObj.getDouble(key)
                }

                val cornerThr = corner?.takeIf { it.getBoolean("usable") }?.getJSONObject("thresholds")?.let {
                    Thresholds(it.getDouble("median"), it.getDouble("enter"), it.getDouble("exit"))
                }

                val out = planV2(
                    grid = grid,
                    initialThresholds = Thresholds(0.0, first.getDouble("enter"), first.getDouble("exit")),
                    par = par,
                    promo = kw.getBoolean("promo"),
                    flicker = kw.getBoolean("flicker"),
                    cornerFirst = cornerFirst,
                    lo = kw.getDouble("lo"),
                    hi = kw.getDouble("hi"),
                    hiExt = if (kw.isNull("hi_ext")) 900.0 else kw.getDouble("hi_ext"),
                    minBlockLow = if (kw.isNull("min_block_low")) null else kw.getDouble("min_block_low"),
                    flickerN = if (kw.isNull("flicker_n")) 3 else kw.getInt("flicker_n"),
                    fetchScores = { wave, useCorner ->
                        val sc = if (useCorner) cornerScores!! else warm.getJSONObject("scores")
                        wave.map { idx -> scoreOf(sc, idx) }
                    },
                    tryCornerFallback = if (cornerThr == null || cornerScores == null) {
                        null
                    } else {
                        { wave ->
                            cornerThr to wave.map { idx -> scoreOf(cornerScores, idx) }
                        }
                    },
                )

                if (out.logs.size != rec.length()) {
                    errs.add("$parKey planner count ${out.logs.size} != ${rec.length()}")
                }
                for (k in 0 until minOf(out.logs.size, rec.length())) {
                    val mine = out.logs[k]
                    val theirs = rec.getJSONObject(k)
                    val theirWaves = theirs.getJSONArray("waves").let { wa ->
                        (0 until wa.length()).map { wi -> wa.getJSONArray(wi).toIntList() }
                    }
                    if (mine.waves != theirWaves) {
                        errs.add("$parKey planner[$k] waves ${mine.waves} != $theirWaves")
                    }
                    val theirSpec = theirs.getJSONArray("spec").let { sa ->
                        (0 until sa.length()).map { si -> sa.getJSONObject(si).getJSONArray("picked").toIntList() }
                    }
                    if (mine.spec != theirSpec) {
                        errs.add("$parKey planner[$k] spec ${mine.spec} != $theirSpec")
                    }
                }

                val pl = out.planner
                val res = pl.result!!
                val rounds = pl.rounds + out.extraRounds
                val expSwitched = exp.optBoolean("corner_switch", false)
                if (res.state != exp.getString("state") || rounds != exp.getInt("rounds") || out.switchedToCorner != expSwitched) {
                    errs.add("$parKey (state,rounds,corner)=(${res.state},$rounds,${out.switchedToCorner}) != (${exp.getString("state")},${exp.getInt("rounds")},$expSwitched)")
                }
                val expSpecObj = exp.optJSONObject("spec") ?: JSONObject()
                val expSpecMap = expSpecObj.keys().asSequence().associate { it.toInt() to expSpecObj.getInt(it) }
                if (out.spec != expSpecMap) {
                    errs.add("$parKey spec map ${out.spec} != $expSpecMap")
                }

                val land: Double
                val conf: String
                if (res.b == null) {
                    land = 0.0
                    conf = "HIGH"
                } else {
                    val bnd = pl.boundary!!
                    val matchingLandCalls = (0 until landCalls.length())
                        .map { landCalls.getJSONObject(it) }
                        .filter { lc ->
                            val bArr = lc.getJSONArray("boundary")
                            bArr.getInt(0) == bnd.first && bArr.getInt(1) == bnd.second
                        }
                    if (matchingLandCalls.isEmpty()) {
                        errs.add("$parKey missing land_call for boundary $bnd")
                        continue
                    }
                    val lc = if (out.switchedToCorner) matchingLandCalls.last() else matchingLandCalls.first()
                    val lcExp = lc.getJSONObject("expected")
                    land = if (!lcExp.isNull("landing")) {
                        AdSkipMath.pyRound(lcExp.getDouble("landing"), 1)
                    } else {
                        AdSkipMath.pyRound(grid[res.b] - 2.0, 1)
                    }
                    val weak = out.switchedToCorner || prof.mask != AdSkipProfile.MASK_WARM
                    val lcConf = if (lcExp.isNull("conf")) null else lcExp.getString("conf")
                    conf = if (pl.confidence == "LOW" || lcConf == "LOW" || weak) "LOW" else "HIGH"
                }
                if (abs(land - exp.getDouble("landing")) > 0.051 || conf != exp.getString("confidence")) {
                    errs.add("$parKey (land,conf)=($land,$conf) != (${exp.getDouble("landing")},${exp.getString("confidence")})")
                }
            }

            if (errs.isNotEmpty()) {
                failures.add("$id: ${errs.joinToString(" | ")}")
            }
        }

        assertTrue("Failures (${failures.size}/120):\n${failures.take(10).joinToString("\n")}", failures.isEmpty())
    }
}
