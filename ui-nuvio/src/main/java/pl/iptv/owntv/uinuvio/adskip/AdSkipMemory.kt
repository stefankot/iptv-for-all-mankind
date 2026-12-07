package pl.iptv.owntv.uinuvio.adskip

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Base64
import kotlin.math.abs

enum class AdSkipConfidence { HIGH, LOW }

data class AdBreakRange(
    val startSec: Double,
    val endSec: Double,
    val isIntro: Boolean = false,
)

data class AdSkipStageTimings(
    val playlistMs: Long = 0L,
    val warmLearnMs: Long = 0L,
    val planMs: Long = 0L,
    val boundaryKeyframesMs: Long = 0L,
    val boundarySilenceMs: Long = 0L,
    val boundaryBlackMs: Long = 0L,
    val totalMs: Long = 0L,
)

data class AdSkipResult(
    val state: String,
    val landingSec: Double?,
    val confidence: AdSkipConfidence,
    val profile: String,
    val why: String,
    val rounds: Int,
    val probes: Int,
    val fullSegments: Int,
    val cacheHit: Boolean,
    val timings: AdSkipStageTimings,
)

data class CachedWarmModel(
    val model: ChannelModel,
    val thresholds: Thresholds,
    val learnScores: List<Double?>,
    val mainWidth: Int,
    val componentCount: Int,
    val updatedAtMs: Long,
)

data class ChannelProgrammeHistoryEntry(
    val startEpochSec: Long,
    val r2p: Double?,
    val secondR: Boolean?,
    val alwaysFrac: Double?,
)

data class ChannelMemorySnapshot(
    val promo: Boolean,
    val promoWhy: String,
    val alwaysFracMemory: List<Double>,
)

/**
 * Pamięć kanału AdSkip (ciepły model maski, historia programów PROMO/always_frac,
 * cache startów oraz pierścieniowy log diagnostyczny `adskip_diag.jsonl`).
 * Nigdy nie zapisuje adresów URL ani tokenów.
 */
class AdSkipMemory(context: Context) {
    private val appContext = context.applicationContext
    private val baseDir = File(appContext.filesDir, "nuvio_adskip").apply { mkdirs() }
    private val modelsDir = File(baseDir, "models").apply { mkdirs() }
    private val historyDir = File(baseDir, "history").apply { mkdirs() }
    private val startCacheFile = File(baseDir, "start_cache.json")
    private val breaksCacheFile = File(baseDir, "breaks_cache.json")
    private val diagFile = File(appContext.cacheDir, "adskip_diag.jsonl")
    private val lock = Any()

    fun channelKey(sourceId: Long, guideKey: String, name: String): String {
        val raw = guideKey.trim().lowercase().ifEmpty { name.trim().lowercase() }
        return "$sourceId|$raw"
    }

    fun loadWarmModel(channelKey: String, nowMs: Long = System.currentTimeMillis()): CachedWarmModel? {
        val file = File(modelsDir, "${hashKey(channelKey)}.json")
        if (!file.isFile) return null
        return runCatching {
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            val updatedAt = obj.getLong("updatedAtMs")
            if (nowMs - updatedAt > WARM_MODEL_TTL_MS) return@runCatching null
            val nLearn = obj.getInt("nLearn")
            val maskPx = obj.getInt("maskPx")
            val mainWidth = obj.getInt("mainWidth")
            val componentCount = obj.getInt("componentCount")
            val main = if (obj.isNull("main")) null else obj.getInt("main")
            val kept = obj.getJSONArray("kept").let { a -> (0 until a.length()).map { a.getInt(it) } }
            val stable = obj.getJSONArray("stable").let { a -> (0 until a.length()).map { a.getInt(it) } }
            val thrObj = obj.getJSONObject("thresholds")
            val thr = Thresholds(
                median = thrObj.getDouble("median"),
                enter = thrObj.getDouble("enter"),
                exit = thrObj.getDouble("exit"),
            )
            val learnScores = obj.getJSONArray("learnScores").let { a ->
                (0 until a.length()).map { if (a.isNull(it)) null else a.getDouble(it) }
            }
            val compsArr = obj.getJSONArray("comps")
            val comps = (0 until compsArr.length()).map { ci ->
                val co = compsArr.getJSONObject(ci)
                val bArr = co.getJSONArray("box")
                val box = ModelBox(bArr.getInt(0), bArr.getInt(1), bArr.getInt(2), bArr.getInt(3))
                val near = unpackBooleans(co.getString("nearB64"), box.width * box.height)
                val tZm = unpackFloats(co.getString("tZmB64"))
                ModelComponent(
                    px = co.getInt("px"),
                    persist = co.getDouble("persist"),
                    box = box,
                    near = near,
                    tZm = tZm,
                    tNorm = co.getDouble("tNorm"),
                )
            }
            val model = ChannelModel.fromCached(
                nLearn = nLearn,
                kept = kept,
                comps = comps,
                main = main,
                stable = stable,
                maskPx = maskPx,
            )
            CachedWarmModel(
                model = model,
                thresholds = thr,
                learnScores = learnScores,
                mainWidth = mainWidth,
                componentCount = componentCount,
                updatedAtMs = updatedAt,
            )
        }.onFailure {
            Log.w(TAG, "loadWarmModel corrupt, ignoring: ${it.javaClass.simpleName}")
        }.getOrNull()
    }

    fun saveWarmModel(
        channelKey: String,
        model: ChannelModel,
        thresholds: Thresholds,
        learnScores: List<Double?>,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        synchronized(lock) {
            runCatching {
                val obj = JSONObject()
                obj.put("updatedAtMs", nowMs)
                obj.put("nLearn", model.nLearn)
                obj.put("maskPx", model.maskPx)
                obj.put("mainWidth", model.mainWidth())
                obj.put("componentCount", model.comps.size)
                obj.put("kept", JSONArray(model.kept))
                obj.put("thresholds", JSONObject().apply {
                    put("median", thresholds.median)
                    put("enter", thresholds.enter)
                    put("exit", thresholds.exit)
                })
                val lsArr = JSONArray()
                for (v in learnScores) lsArr.put(v ?: JSONObject.NULL)
                obj.put("learnScores", lsArr)

                // Zapisz tylko aktywne składowe z przemapowanymi indeksami main=0, stable=1..k
                val activeList = model.active
                obj.put("main", if (activeList.isNotEmpty()) 0 else JSONObject.NULL)
                obj.put("stable", JSONArray((1 until activeList.size).toList()))
                val compsArr = JSONArray()
                for (c in activeList) {
                    compsArr.put(JSONObject().apply {
                        put("px", c.px)
                        put("persist", c.persist)
                        put("box", JSONArray(listOf(c.box.y0, c.box.y1, c.box.x0, c.box.x1)))
                        put("nearB64", packBooleans(c.near))
                        put("tZmB64", packFloats(c.tZm))
                        put("tNorm", c.tNorm)
                    })
                }
                obj.put("comps", compsArr)
                val file = File(modelsDir, "${hashKey(channelKey)}.json")
                atomicWrite(file, obj.toString())
            }
        }
    }

    fun invalidateWarmModel(channelKey: String) {
        synchronized(lock) {
            runCatching { File(modelsDir, "${hashKey(channelKey)}.json").delete() }
        }
    }

    fun loadChannelHistory(channelKey: String, currentStartEpochSec: Long): ChannelMemorySnapshot {
        val file = File(historyDir, "${hashKey(channelKey)}.json")
        if (!file.isFile) {
            return ChannelMemorySnapshot(promo = false, promoWhy = "brak pamięci kanału", alwaysFracMemory = emptyList())
        }
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            var votes = 0
            var n = 0
            val fracs = ArrayList<Double>()
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                val s = p.getLong("s")
                if (abs(s - currentStartEpochSec) < 3L * 3600L) continue
                if (p.has("alwaysFrac") && !p.isNull("alwaysFrac")) {
                    fracs.add(p.getDouble("alwaysFrac"))
                }
                if (p.has("r2p") && !p.isNull("r2p")) {
                    n++
                    if (p.optBoolean("secondR", false)) votes++
                }
            }
            val promo = n > 0 && votes >= 1 && votes.toDouble() / n >= 0.5
            val why = "drugi blok R w +60…+150 s w $votes/$n programach"
            ChannelMemorySnapshot(promo = promo, promoWhy = why, alwaysFracMemory = fracs)
        }.getOrDefault(
            ChannelMemorySnapshot(promo = false, promoWhy = "brak pamięci kanału", alwaysFracMemory = emptyList()),
        )
    }

    fun recordProgrammeHistory(channelKey: String, entry: ChannelProgrammeHistoryEntry) {
        synchronized(lock) {
            runCatching {
                val file = File(historyDir, "${hashKey(channelKey)}.json")
                val list = ArrayList<JSONObject>()
                if (file.isFile) {
                    val existing = runCatching { JSONArray(file.readText(Charsets.UTF_8)) }.getOrNull()
                    if (existing != null) {
                        for (i in 0 until existing.length()) {
                            val obj = existing.getJSONObject(i)
                            if (obj.optLong("s", -1L) != entry.startEpochSec) {
                                list.add(obj)
                            }
                        }
                    }
                }
                list.add(0, JSONObject().apply {
                    put("s", entry.startEpochSec)
                    put("r2p", entry.r2p ?: JSONObject.NULL)
                    put("secondR", entry.secondR ?: JSONObject.NULL)
                    put("alwaysFrac", entry.alwaysFrac ?: JSONObject.NULL)
                })
                val trimmed = list.take(MAX_HISTORY_PER_CHANNEL)
                atomicWrite(file, JSONArray(trimmed).toString())
            }
        }
    }

    fun loadCachedStart(channelKey: String, startEpochSec: Long): AdSkipResult? {
        synchronized(lock) {
            if (!startCacheFile.isFile) return null
            return runCatching {
                val arr = JSONArray(startCacheFile.readText(Charsets.UTF_8))
                val key = "$channelKey|$startEpochSec"
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    if (o.optString("key") == key) {
                        return@runCatching AdSkipResult(
                            state = o.getString("state"),
                            landingSec = if (o.isNull("landingSec")) null else o.getDouble("landingSec"),
                            confidence = runCatching { AdSkipConfidence.valueOf(o.getString("confidence")) }
                                .getOrDefault(AdSkipConfidence.LOW),
                            profile = o.getString("profile"),
                            why = o.getString("why"),
                            rounds = o.optInt("rounds", 0),
                            probes = o.optInt("probes", 0),
                            fullSegments = o.optInt("fullSegments", 0),
                            cacheHit = true,
                            timings = AdSkipStageTimings(),
                        )
                    }
                }
                null
            }.getOrNull()
        }
    }

    fun saveCachedStart(channelKey: String, startEpochSec: Long, result: AdSkipResult) {
        synchronized(lock) {
            runCatching {
                val key = "$channelKey|$startEpochSec"
                val entries = ArrayList<JSONObject>()
                if (startCacheFile.isFile) {
                    val existing = runCatching { JSONArray(startCacheFile.readText(Charsets.UTF_8)) }.getOrNull()
                    if (existing != null) {
                        for (i in 0 until existing.length()) {
                            val o = existing.getJSONObject(i)
                            if (o.optString("key") != key) entries.add(o)
                        }
                    }
                }
                entries.add(0, JSONObject().apply {
                    put("key", key)
                    put("state", result.state)
                    put("landingSec", result.landingSec ?: JSONObject.NULL)
                    put("confidence", result.confidence.name)
                    put("profile", result.profile)
                    put("why", result.why)
                    put("rounds", result.rounds)
                    put("probes", result.probes)
                    put("fullSegments", result.fullSegments)
                    put("savedAtMs", System.currentTimeMillis())
                })
                atomicWrite(startCacheFile, JSONArray(entries.take(MAX_START_CACHE)).toString())
            }
        }
    }

    fun loadCachedBreaks(channelKey: String, startEpochSec: Long): List<AdBreakRange>? {
        synchronized(lock) {
            if (!breaksCacheFile.isFile) return null
            return runCatching {
                val arr = JSONArray(breaksCacheFile.readText(Charsets.UTF_8))
                val key = "$channelKey|$startEpochSec"
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    if (o.optString("key") == key) {
                        val bArr = o.getJSONArray("breaks")
                        return@runCatching (0 until bArr.length()).map { bi ->
                            val bo = bArr.getJSONObject(bi)
                            AdBreakRange(
                                startSec = bo.getDouble("startSec"),
                                endSec = bo.getDouble("endSec"),
                                isIntro = bo.optBoolean("isIntro", false),
                            )
                        }
                    }
                }
                null
            }.getOrNull()
        }
    }

    fun saveCachedBreaks(channelKey: String, startEpochSec: Long, breaks: List<AdBreakRange>) {
        synchronized(lock) {
            runCatching {
                val key = "$channelKey|$startEpochSec"
                val entries = ArrayList<JSONObject>()
                if (breaksCacheFile.isFile) {
                    val existing = runCatching { JSONArray(breaksCacheFile.readText(Charsets.UTF_8)) }.getOrNull()
                    if (existing != null) {
                        for (i in 0 until existing.length()) {
                            val o = existing.getJSONObject(i)
                            if (o.optString("key") != key) entries.add(o)
                        }
                    }
                }
                val bArr = JSONArray().apply {
                    for (b in breaks) {
                        put(JSONObject().apply {
                            put("startSec", b.startSec)
                            put("endSec", b.endSec)
                            put("isIntro", b.isIntro)
                        })
                    }
                }
                entries.add(0, JSONObject().apply {
                    put("key", key)
                    put("breaks", bArr)
                    put("savedAtMs", System.currentTimeMillis())
                })
                atomicWrite(breaksCacheFile, JSONArray(entries.take(MAX_START_CACHE)).toString())
            }
        }
    }

    fun appendDiagnosticLog(
        channelName: String,
        epgStartEpochSec: Long,
        result: AdSkipResult,
        userAction: String? = null,
    ) {
        synchronized(lock) {
            runCatching {
                val line = JSONObject().apply {
                    put("tsMs", System.currentTimeMillis())
                    put("channel", channelName)
                    put("epgStartSec", epgStartEpochSec)
                    put("profile", result.profile)
                    put("state", result.state)
                    put("landingSec", result.landingSec ?: JSONObject.NULL)
                    put("confidence", result.confidence.name)
                    put("why", result.why)
                    put("rounds", result.rounds)
                    put("probes", result.probes)
                    put("fullSegments", result.fullSegments)
                    put("cacheHit", result.cacheHit)
                    put("playlistMs", result.timings.playlistMs)
                    put("warmLearnMs", result.timings.warmLearnMs)
                    put("planMs", result.timings.planMs)
                    put("boundaryKeyframesMs", result.timings.boundaryKeyframesMs)
                    put("boundarySilenceMs", result.timings.boundarySilenceMs)
                    put("boundaryBlackMs", result.timings.boundaryBlackMs)
                    put("totalMs", result.timings.totalMs)
                    if (userAction != null) put("userAction", userAction)
                }.toString()
                val existing = if (diagFile.isFile) diagFile.readLines(Charsets.UTF_8) else emptyList()
                val next = (existing + line).takeLast(MAX_DIAG_ENTRIES)
                atomicWrite(diagFile, next.joinToString("\n") + "\n")
            }
        }
    }

    fun appendUserAction(
        channelName: String,
        epgStartEpochSec: Long,
        action: String,
        result: AdSkipResult,
    ) {
        Log.i(
            TAG,
            "action=$action ch='$channelName' epg=$epgStartEpochSec state=${result.state} land=${result.landingSec} conf=${result.confidence}",
        )
        appendDiagnosticLog(channelName, epgStartEpochSec, result, userAction = action)
    }

    private fun atomicWrite(target: File, content: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun hashKey(key: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun packBooleans(arr: BooleanArray): String {
        val bytes = ByteArray((arr.size + 7) / 8)
        for (i in arr.indices) {
            if (arr[i]) bytes[i ushr 3] = (bytes[i ushr 3].toInt() or (1 shl (i and 7))).toByte()
        }
        return Base64.getEncoder().encodeToString(bytes)
    }

    private fun unpackBooleans(b64: String, size: Int): BooleanArray {
        val bytes = Base64.getDecoder().decode(b64)
        return BooleanArray(size) { i ->
            val bi = i ushr 3
            bi < bytes.size && ((bytes[bi].toInt() ushr (i and 7)) and 1) != 0
        }
    }

    private fun packFloats(arr: FloatArray): String {
        val buf = ByteBuffer.allocate(arr.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in arr) buf.putFloat(v)
        return Base64.getEncoder().encodeToString(buf.array())
    }

    private fun unpackFloats(b64: String): FloatArray {
        val bytes = Base64.getDecoder().decode(b64)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / 4) { buf.getFloat() }
    }

    companion object {
        private const val TAG = "ForkAdSkip"
        private const val WARM_MODEL_TTL_MS = 7L * 86_400_000L
        private const val MAX_HISTORY_PER_CHANNEL = 10
        private const val MAX_START_CACHE = 100
        private const val MAX_DIAG_ENTRIES = 200
    }
}
