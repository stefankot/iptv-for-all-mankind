package pl.iptv.owntv.uinuvio.adskip

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

data class AdSkipDetectionBundle(
    val result: AdSkipResult,
    val breakContext: AdSkipBreakScanContext?,
)

class AdSkipBreakScanContext internal constructor(
    val channelName: String,
    val chKey: String,
    val sSec: Long,
    val durationSec: Double,
    val segs: List<HlsSegment>,
    val grid: List<Double>,
    val segS: Double,
    val model: ChannelModel,
    val thresholds: Thresholds,
    val lumaCache: ConcurrentHashMap<Int, FloatArray>,
    val failedProbes: MutableSet<Int>,
    val preKnown: Map<Int, Double>,
    val ua: String,
)

/**
 * Orkiestrator AdSkip v2.1 (`adprobe_v2.main` + `plan_v2` + `run_boundary`) dla Androida
 * oraz skaner przerw śródprogramowych na oś czasu odtwarzacza.
 * Zasada bezpieczeństwa: nigdy nie loguje adresów URL ani tokenów użytkownika (`<UKRYTE>`).
 */
class AdSkipDetector(
    baseHttp: OkHttpClient,
    private val memory: AdSkipMemory,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val playlistClient = baseHttp.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    private val probeClient = baseHttp.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(4, TimeUnit.SECONDS)
        .build()

    private val fullClient = baseHttp.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    private val decodeSem = Semaphore(2)

    suspend fun detect(
        channel: NuvioChannel,
        programme: NuvioProgramme,
        userAgent: String? = null,
        par: Int = 6,
        enableBlack: Boolean = true,
    ): AdSkipResult? = detectWithContext(channel, programme, userAgent, par, enableBlack)?.result

    suspend fun detectWithContext(
        channel: NuvioChannel,
        programme: NuvioProgramme,
        userAgent: String? = null,
        par: Int = 6,
        enableBlack: Boolean = true,
    ): AdSkipDetectionBundle? {
        if (!isSupportedCatchup(channel, programme)) return null
        val tTotal0 = System.currentTimeMillis()
        val sSec = programme.startMs / 1000L
        val sDouble = programme.startMs / 1000.0
        val durationSec = (programme.stopMs - programme.startMs) / 1000.0
        val durationMin = durationSec / 60.0
        val chKey = memory.channelKey(channel.sourceId, channel.guideKey, channel.name)

        memory.loadCachedStart(chKey, sSec)?.let { cached ->
            Log.i(TAG, "cache hit ch='${channel.displayName}' epg=$sSec state=${cached.state} land=${cached.landingSec}")
            memory.appendDiagnosticLog(channel.displayName, sSec, cached)
            return AdSkipDetectionBundle(cached, null)
        }

        val ua = userAgent?.takeIf { it.isNotBlank() } ?: DEFAULT_UA
        val effectivePar = par.coerceIn(4, 8)
        val netSem = Semaphore(effectivePar)

        // 1. Lista HLS (Shift utc=S-180&lutc=now)
        val tPl0 = System.currentTimeMillis()
        val playlistUrl = CatchupSegmentList.buildShiftPlaylistUrl(channel.streamUrl, sSec)
        val playlistBody = withContext(ioDispatcher) { fetchText(playlistClient, playlistUrl, ua) } ?: return null
        val playlist = CatchupSegmentList.parseHlsMediaPlaylist(playlistUrl, playlistBody) ?: return null
        val playlistMs = System.currentTimeMillis() - tPl0

        val segs = playlist.segments
        val n = segs.size
        if (n < 6) return null
        val grid = segs.map { it.wallEpochSec - sDouble }
        val segS = playlist.medianSegmentSec

        val lumaCache = ConcurrentHashMap<Int, FloatArray>()
        val failedProbes = ConcurrentHashMap.newKeySet<Int>()
        val fullTsCache = ConcurrentHashMap<Int, ByteArray>()

        suspend fun fetchLuma(idx: Int): FloatArray? {
            if (idx !in 0 until n) return null
            lumaCache[idx]?.let { return it }
            if (idx in failedProbes) return null
            val bytes = withContext(ioDispatcher) {
                netSem.withPermit { fetchProbeTs(segs[idx].url, ua) }
            }
            if (bytes == null) {
                failedProbes.add(idx)
                return null
            }
            val luma = withContext(computeDispatcher) {
                decodeSem.withPermit { KeyframeDecoder.decodeFirstKeyframeLuma(bytes) }
            }
            if (luma == null) {
                failedProbes.add(idx)
                return null
            }
            lumaCache[idx] = luma
            return luma
        }

        suspend fun fetchLumasParallel(indices: List<Int>): List<FloatArray?> = coroutineScope {
            indices.map { idx -> async { fetchLuma(idx) } }.awaitAll()
        }

        suspend fun fetchFullTs(idx: Int): ByteArray? {
            if (idx !in 0 until n) return null
            fullTsCache[idx]?.let { return it }
            val bytes = withContext(ioDispatcher) {
                netSem.withPermit { fetchFullSegmentBytes(segs[idx].url, ua) }
            } ?: return null
            fullTsCache[idx] = bytes
            return bytes
        }

        // 2. Maska ciepła (z pamięci kanału lub zimny start z 30 klatek)
        val tWarm0 = System.currentTimeMillis()
        val cachedWarm = memory.loadWarmModel(chKey)
        val wasCachedWarm = cachedWarm != null
        var warmModel: ChannelModel
        var warmThr: Thresholds
        var warmLearnScores: List<Double?>
        var warmMainWidth: Int
        var warmCompCount: Int
        var warmUsable: Boolean

        if (cachedWarm != null) {
            warmModel = cachedWarm.model
            warmThr = cachedWarm.thresholds
            warmLearnScores = cachedWarm.learnScores
            warmMainWidth = cachedWarm.mainWidth
            warmCompCount = cachedWarm.componentCount
            warmUsable = maskUsable(warmModel, warmThr)
        } else {
            val warmIdx = AdSkipProfile.warmIndices(n)
            val warmLumas = fetchLumasParallel(warmIdx).filterNotNull()
            warmModel = withContext(computeDispatcher) { ChannelModel.train(warmLumas) }
            val (t, ls) = withContext(computeDispatcher) { modelThresholds(warmModel, warmLumas) }
            warmThr = t
            warmLearnScores = ls
            warmMainWidth = warmModel.mainWidth()
            warmCompCount = warmModel.comps.size
            warmUsable = maskUsable(warmModel, warmThr)
            if (warmUsable) {
                memory.saveWarmModel(chKey, warmModel, warmThr, warmLearnScores)
            }
        }
        val warmLearnMs = System.currentTimeMillis() - tWarm0

        // 3. Maska narożna (leniwa: od razu tylko gdy ciepła nieużywalna)
        var cornerModel: ChannelModel? = null
        var cornerThr: Thresholds? = null
        var cornerEvaluated = false

        suspend fun ensureCorner(): Pair<ChannelModel, Thresholds>? {
            if (!cornerEvaluated) {
                cornerEvaluated = true
                val cIdx = AdSkipProfile.cornerIndices(grid, durationMin)
                val cLumas = fetchLumasParallel(cIdx).filterNotNull()
                if (cLumas.isNotEmpty()) {
                    val cm = withContext(computeDispatcher) { ChannelModel.cornerModel(cLumas) }
                    val (cthr, _) = if (cm.active.isNotEmpty()) {
                        withContext(computeDispatcher) { modelThresholds(cm, cLumas) }
                    } else {
                        Thresholds(0.0, 0.0, 0.0) to emptyList()
                    }
                    if (maskUsable(cm, cthr)) {
                        cornerModel = cm
                        cornerThr = cthr
                    }
                }
            }
            val m = cornerModel
            val t = cornerThr
            return if (m != null && t != null) m to t else null
        }

        val chHist = memory.loadChannelHistory(chKey, sSec)
        val cornerPairIfNeeded = if (!warmUsable) ensureCorner() else null
        val cornerUsable = cornerPairIfNeeded != null

        val prof = AdSkipProfile.decide(
            warmUsable = warmUsable,
            warmMaskPx = warmModel.maskPx,
            warmMainWidth = warmMainWidth,
            warmComponentCount = warmCompCount,
            warmKept = warmModel.kept,
            warmThresholds = warmThr,
            warmLearnScores = warmLearnScores,
            cornerUsable = cornerUsable,
            promo = chHist.promo,
            bumperRoles = emptyList(),
            alwaysFracMemory = chHist.alwaysFracMemory,
        )

        var activeModel: ChannelModel = if (prof.mask == AdSkipProfile.MASK_WARM) warmModel else (cornerPairIfNeeded?.first ?: warmModel)
        var activeThr: Thresholds = if (prof.mask == AdSkipProfile.MASK_WARM) warmThr else (cornerPairIfNeeded?.second ?: warmThr)

        if (prof.immediateState != null) {
            val extraPre = if (!warmUsable) ceil(9.0 / effectivePar).toInt() else 0
            val res = AdSkipResult(
                state = prof.immediateState,
                landingSec = 0.0,
                confidence = AdSkipConfidence.HIGH,
                profile = prof.name,
                why = prof.immediateWhy.orEmpty(),
                rounds = extraPre,
                probes = 0,
                fullSegments = 0,
                cacheHit = false,
                timings = AdSkipStageTimings(
                    playlistMs = playlistMs,
                    warmLearnMs = warmLearnMs,
                    totalMs = System.currentTimeMillis() - tTotal0,
                ),
            )
            memory.saveCachedStart(chKey, sSec, res)
            memory.appendDiagnosticLog(channel.displayName, sSec, res)
            Log.i(
                TAG,
                "done ch='${channel.displayName}' prof=${prof.name} state=${res.state} land=0.0 conf=${res.confidence} " +
                    "rounds=${res.rounds} probes=0 full=0 ms(pl=$playlistMs,warm=$warmLearnMs,plan=0,kf=0,sil=0,blk=0,tot=${res.timings.totalMs})",
            )
            return AdSkipDetectionBundle(res, null)
        }

        // 4. Planer startu
        val tPlan0 = System.currentTimeMillis()
        val cornerFirst = prof.mask != AdSkipProfile.MASK_WARM
        val specFetchJobs = ConcurrentHashMap<Int, kotlinx.coroutines.Deferred<ByteArray?>>()

        val planOut = coroutineScope {
            planV2(
                grid = grid,
                initialThresholds = activeThr,
                par = effectivePar,
                promo = prof.promo,
                flicker = prof.flicker,
                cornerFirst = cornerFirst,
                fetchScores = { wave, useCorner ->
                    val mdl = if (useCorner) (cornerModel ?: activeModel) else activeModel
                    val lumas = fetchLumasParallel(wave)
                    withContext(computeDispatcher) {
                        lumas.map { g -> if (g == null) null else mdl.score(g) }
                    }
                },
                tryCornerFallback = { wave ->
                    val cPair = ensureCorner() ?: return@planV2 null
                    val (cm, cthr) = cPair
                    val lumas = wave.map { idx -> lumaCache[idx] }
                    val cv = withContext(computeDispatcher) {
                        lumas.map { g -> if (g == null) null else cm.score(g) }
                    }
                    cthr to cv
                },
                onSpeculative = { specIndices ->
                    for (idx in specIndices) {
                        if (!fullTsCache.containsKey(idx) && !specFetchJobs.containsKey(idx)) {
                            specFetchJobs[idx] = async { fetchFullTs(idx) }
                        }
                    }
                },
            )
        }
        val planMs = System.currentTimeMillis() - tPlan0

        // Zaczekaj na ewentualnie trwające pobierania spekulatywne, które nie weszły do granicy —
        // tylko te potrzebne pobierzemy przez await(), resztę anulujemy po wyznaczeniu granicy.
        val pl = planOut.planner
        val pResult = pl.result!!
        val rounds = pl.rounds + planOut.extraRounds
        val switched = planOut.switchedToCorner
        if (switched && cornerModel != null) {
            activeModel = cornerModel!!
            activeThr = planOut.finalThresholds
        }

        // Sprawdzenie dryfu maski ciepłej
        if (wasCachedWarm && !cornerFirst && !switched) {
            val pScores = pl.known.values.filter { it >= activeThr.enter }
            val pMed = if (pScores.isNotEmpty()) AdSkipMath.medianDouble(pScores) else 0.0
            if (pResult.state == "samo R" || (pScores.size >= 3 && pMed < 0.6 * activeThr.median)) {
                memory.invalidateWarmModel(chKey)
            }
        }

        if (pResult.b == null) {
            specFetchJobs.values.forEach { it.cancel() }
            val thisAlwaysFrac = if (prof.mask == AdSkipProfile.MASK_WARM) {
                alwaysOnFrac(warmLearnScores.filterNotNull(), warmThr)
            } else {
                null
            }
            memory.recordProgrammeHistory(
                chKey,
                ChannelProgrammeHistoryEntry(
                    startEpochSec = sSec,
                    r2p = null,
                    secondR = null,
                    alwaysFrac = thisAlwaysFrac,
                ),
            )
            val res = AdSkipResult(
                state = pResult.state,
                landingSec = 0.0,
                confidence = AdSkipConfidence.HIGH,
                profile = prof.name,
                why = pResult.why,
                rounds = rounds,
                probes = pl.asked.size,
                fullSegments = 0,
                cacheHit = false,
                timings = AdSkipStageTimings(
                    playlistMs = playlistMs,
                    warmLearnMs = warmLearnMs,
                    planMs = planMs,
                    totalMs = System.currentTimeMillis() - tTotal0,
                ),
            )
            memory.saveCachedStart(chKey, sSec, res)
            memory.appendDiagnosticLog(channel.displayName, sSec, res)
            val breakCtx = if (maskUsable(activeModel, activeThr)) {
                AdSkipBreakScanContext(
                    channelName = channel.displayName,
                    chKey = chKey,
                    sSec = sSec,
                    durationSec = durationSec,
                    segs = segs,
                    grid = grid,
                    segS = segS,
                    model = activeModel,
                    thresholds = activeThr,
                    lumaCache = lumaCache,
                    failedProbes = failedProbes,
                    preKnown = pl.known.toMap(),
                    ua = ua,
                )
            } else null
            Log.i(
                TAG,
                "done ch='${channel.displayName}' prof=${prof.name} state=${res.state} land=0.0 conf=${res.confidence} " +
                    "rounds=$rounds probes=${pl.asked.size} full=0 ms(pl=$playlistMs,warm=$warmLearnMs,plan=$planMs,kf=0,sil=0,blk=0,tot=${res.timings.totalMs})",
            )
            return AdSkipDetectionBundle(res, breakCtx)
        }

        // 5. Granica (Etap A: klatki kluczowe wszystkich użytych fragmentów -> cisza/czerń tylko w oknie)
        val bIdx = pResult.b
        val aIdx = pl.boundary!!.first
        val usedIndices = linkedSetOf<Int>()
        val segmentKeyframes = HashMap<Int, KeyframeExtractionResult>()
        val allKfRows = ArrayList<Triple<Double, Double, FloatArray>>()
        var kfMs = 0L

        data class BoundaryFetchResult(
            val idx: Int,
            val kfRes: KeyframeExtractionResult,
            val rows: List<Triple<Double, Double, FloatArray>>,
        )

        suspend fun fetchAndExtractBoundary(idx: Int): BoundaryFetchResult? {
            if (idx !in 0 until n) return null
            val specJob = specFetchJobs.remove(idx)
            val tsBytes = specJob?.await() ?: fetchFullTs(idx) ?: return null
            val kfRes = withContext(computeDispatcher) {
                decodeSem.withPermit { SegmentAnalyzer.extractKeyframes(tsBytes) }
            }
            val base = segs[idx].wallEpochSec - sDouble
            val rows = withContext(computeDispatcher) {
                kfRes.keyframes.map { (relT, g) ->
                    Triple(base + relT, activeModel.score(g), g)
                }
            }
            return BoundaryFetchResult(idx, kfRes, rows)
        }

        fun recordBoundaryResults(results: List<BoundaryFetchResult?>) {
            for (res in results.filterNotNull().sortedBy { it.idx }) {
                if (usedIndices.add(res.idx)) {
                    kfMs += res.kfRes.elapsedMs
                    segmentKeyframes[res.idx] = res.kfRes
                    allKfRows.addAll(res.rows)
                }
            }
        }

        val stage1Targets = (aIdx..bIdx).filter { it in 0 until n }
        val stage1Res = coroutineScope {
            stage1Targets.map { idx -> async { fetchAndExtractBoundary(idx) } }.awaitAll()
        }
        recordBoundaryResults(stage1Res)
        allKfRows.sortBy { it.first }

        val kf0 = allKfRows.map { KeyframeScore(it.first, it.second) }
        val (tLogo0, idx0) = findLogo(kf0, activeThr.enter, activeThr.exit)
        if (tLogo0 != null) {
            val tRise0 = logoRise(kf0, tLogo0, activeThr.exit, idx = idx0)
            val back = if (prof.news) 25.0 else 15.0
            val stage2Indices = ArrayList<Int>()
            var cur = usedIndices.minOrNull() ?: aIdx
            while (cur > 0 && grid[cur] > tRise0 - back) {
                cur--
                if (cur !in usedIndices) stage2Indices.add(cur)
            }
            if (pl.flicker && tLogo0 > grid[bIdx] + segS - 1.5 && bIdx + 1 < n && (bIdx + 1) !in usedIndices) {
                stage2Indices.add(bIdx + 1)
            }
            if (stage2Indices.isNotEmpty()) {
                val stage2Res = coroutineScope {
                    stage2Indices.map { idx -> async { fetchAndExtractBoundary(idx) } }.awaitAll()
                }
                recordBoundaryResults(stage2Res)
                allKfRows.sortBy { it.first }
            }
        }
        specFetchJobs.values.forEach { it.cancel() }

        val kfsAll = allKfRows.map { KeyframeScore(it.first, it.second) }
        val cuts = withContext(computeDispatcher) { hardCuts(allKfRows.map { it.first to it.third }) }

        // Okno dokładne dla ciszy i czerni (Etap A)
        val silenceAll = ArrayList<TimeRange>()
        val blackAll = ArrayList<TimeRange>()
        var silenceMs = 0L
        var blackMs = 0L

        val (tLogoFinal, idxFinal) = findLogo(kfsAll, activeThr.enter, activeThr.exit)
        if (tLogoFinal != null) {
            val tRiseFinal = logoRise(kfsAll, tLogoFinal, activeThr.exit, idx = idxFinal)
            val winStart = tRiseFinal - (if (prof.news) 26.0 else 16.0)
            val winEnd = (if (prof.news) tRiseFinal else tLogoFinal) + 1.0

            val overlapSegs = usedIndices.sorted().filter { idx ->
                val segStart = grid[idx]
                val segEnd = segStart + segS + 2.0
                segEnd >= winStart && segStart <= winEnd
            }
            val sbResults = coroutineScope {
                overlapSegs.map { idx ->
                    async(computeDispatcher) {
                        val tsBytes = fullTsCache[idx] ?: return@async null
                        val kfRes = segmentKeyframes[idx] ?: return@async null
                        val base = segs[idx].wallEpochSec - sDouble
                        val localStart = max(0.0, winStart - base)
                        val localEnd = winEnd - base
                        val sb = decodeSem.withPermit {
                            SegmentAnalyzer.analyzeSilenceAndBlack(
                                tsBytes = tsBytes,
                                firstKeyPtsUs = kfRes.firstKeyPtsUs,
                                windowStartSec = localStart,
                                windowEndSec = localEnd,
                                enableBlack = enableBlack,
                            )
                        }
                        base to sb
                    }
                }.awaitAll()
            }
            for (item in sbResults) {
                if (item == null) continue
                val (base, sb) = item
                silenceMs += sb.silenceMs
                blackMs += sb.blackMs
                for (r in sb.silence) silenceAll.add(TimeRange(base + r.s, base + r.e))
                for (r in sb.black) blackAll.add(TimeRange(base + r.s, base + r.e))
            }
        }

        val landRes = landV2(
            keyframes = kfsAll,
            enter = activeThr.enter,
            exit = activeThr.exit,
            silence = silenceAll,
            black = blackAll,
            news = prof.news,
            cuts = cuts,
            adEnd = emptyList(),
        )
        val landing = if (landRes.landing != null) {
            AdSkipMath.pyRound(landRes.landing, 1)
        } else {
            AdSkipMath.pyRound(grid[bIdx] - 2.0, 1)
        }
        val weak = switched || prof.mask != AdSkipProfile.MASK_WARM
        val conf = if (pl.confidence == "LOW" || landRes.conf == "LOW" || weak) {
            AdSkipConfidence.LOW
        } else {
            AdSkipConfidence.HIGH
        }

        // Zapisz pamięć programu do głosowania PROMO / always_frac
        val thisAlwaysFrac = if (prof.mask == AdSkipProfile.MASK_WARM) {
            alwaysOnFrac(warmLearnScores.filterNotNull(), warmThr)
        } else {
            null
        }
        val secondR = if (pl.promoSkipped.isNotEmpty()) true else false
        memory.recordProgrammeHistory(
            chKey,
            ChannelProgrammeHistoryEntry(
                startEpochSec = sSec,
                r2p = grid[bIdx],
                secondR = secondR,
                alwaysFrac = thisAlwaysFrac,
            ),
        )

        val totalMs = System.currentTimeMillis() - tTotal0
        val finalResult = AdSkipResult(
            state = pResult.state,
            landingSec = landing,
            confidence = conf,
            profile = prof.name,
            why = landRes.why,
            rounds = rounds,
            probes = pl.asked.size,
            fullSegments = usedIndices.size,
            cacheHit = false,
            timings = AdSkipStageTimings(
                playlistMs = playlistMs,
                warmLearnMs = warmLearnMs,
                planMs = planMs,
                boundaryKeyframesMs = kfMs,
                boundarySilenceMs = silenceMs,
                boundaryBlackMs = blackMs,
                totalMs = totalMs,
            ),
        )
        memory.saveCachedStart(chKey, sSec, finalResult)
        memory.appendDiagnosticLog(channel.displayName, sSec, finalResult)
        Log.i(
            TAG,
            "done ch='${channel.displayName}' prof=${prof.name} state=${finalResult.state} land=$landing conf=$conf " +
                "rounds=$rounds probes=${pl.asked.size} full=${usedIndices.size} " +
                "ms(pl=$playlistMs,warm=$warmLearnMs,plan=$planMs,kf=$kfMs,sil=$silenceMs,blk=$blackMs,tot=$totalMs)",
        )
        val breakCtx = if (maskUsable(activeModel, activeThr)) {
            AdSkipBreakScanContext(
                channelName = channel.displayName,
                chKey = chKey,
                sSec = sSec,
                durationSec = durationSec,
                segs = segs,
                grid = grid,
                segS = segS,
                model = activeModel,
                thresholds = activeThr,
                lumaCache = lumaCache,
                failedProbes = failedProbes,
                preKnown = pl.known.toMap(),
                ua = ua,
            )
        } else null
        return AdSkipDetectionBundle(finalResult, breakCtx)
    }

    suspend fun scanMidrollBreaks(
        ctx: AdSkipBreakScanContext,
        introBreak: AdBreakRange?,
        par: Int = 4,
        onProgress: ((List<AdBreakRange>) -> Unit)? = null,
    ): List<AdBreakRange> {
        val effPar = par.coerceIn(2, 4)
        val netSem = Semaphore(effPar)
        val out = AdSkipBreakScanner.scanBreaks(
            grid = ctx.grid,
            segS = ctx.segS,
            durationSec = ctx.durationSec,
            introBreak = introBreak,
            thr = ctx.thresholds,
            preKnown = ctx.preKnown,
            par = effPar,
            fetchWave = { wave ->
                val lumas = fetchLumaWave(wave, ctx.segs, ctx.lumaCache, ctx.failedProbes, netSem, ctx.ua)
                withContext(computeDispatcher) {
                    lumas.map { g -> if (g == null) null else ctx.model.score(g) }
                }
            },
            onProgress = onProgress,
        )
        memory.saveCachedBreaks(ctx.chKey, ctx.sSec, out.breaks)
        Log.i(TAG, "breaks ch='${ctx.channelName}' count=${out.breaks.size} probes=${out.probes} scanMs=${out.scanMs}")
        return out.breaks
    }

    suspend fun scanProgrammeBreaksOnly(
        channel: NuvioChannel,
        programme: NuvioProgramme,
        userAgent: String? = null,
        par: Int = 4,
        introBreak: AdBreakRange? = null,
        onProgress: ((List<AdBreakRange>) -> Unit)? = null,
    ): List<AdBreakRange> {
        if (!isSupportedCatchup(channel, programme)) return emptyList()
        val sSec = programme.startMs / 1000L
        val sDouble = programme.startMs / 1000.0
        val durationSec = (programme.stopMs - programme.startMs) / 1000.0
        val chKey = memory.channelKey(channel.sourceId, channel.guideKey, channel.name)
        val ua = userAgent?.takeIf { it.isNotBlank() } ?: DEFAULT_UA

        val playlistUrl = CatchupSegmentList.buildShiftPlaylistUrl(channel.streamUrl, sSec)
        val playlistBody = withContext(ioDispatcher) { fetchText(playlistClient, playlistUrl, ua) }
            ?: return AdSkipBreakScanner.mergeAndFilterBreaks(emptyList(), introBreak, durationSec)
        val playlist = CatchupSegmentList.parseHlsMediaPlaylist(playlistUrl, playlistBody)
            ?: return AdSkipBreakScanner.mergeAndFilterBreaks(emptyList(), introBreak, durationSec)
        val segs = playlist.segments
        if (segs.size < 6) {
            return AdSkipBreakScanner.mergeAndFilterBreaks(emptyList(), introBreak, durationSec)
        }
        val grid = segs.map { it.wallEpochSec - sDouble }
        val lumaCache = ConcurrentHashMap<Int, FloatArray>()
        val failedProbes = ConcurrentHashMap.newKeySet<Int>()
        val effPar = par.coerceIn(2, 4)
        val netSem = Semaphore(effPar)

        var model: ChannelModel? = null
        var thr: Thresholds? = null
        val cachedWarm = memory.loadWarmModel(chKey)
        if (cachedWarm != null && maskUsable(cachedWarm.model, cachedWarm.thresholds)) {
            model = cachedWarm.model
            thr = cachedWarm.thresholds
        } else {
            val warmIdx = AdSkipProfile.warmIndices(segs.size)
            val warmLumas = fetchLumaWave(warmIdx, segs, lumaCache, failedProbes, netSem, ua).filterNotNull()
            if (warmLumas.isNotEmpty()) {
                val wm = withContext(computeDispatcher) { ChannelModel.train(warmLumas) }
                val (wt, wls) = withContext(computeDispatcher) { modelThresholds(wm, warmLumas) }
                if (maskUsable(wm, wt)) {
                    memory.saveWarmModel(chKey, wm, wt, wls)
                    model = wm
                    thr = wt
                } else {
                    val cIdx = AdSkipProfile.cornerIndices(grid, durationSec / 60.0)
                    val cLumas = fetchLumaWave(cIdx, segs, lumaCache, failedProbes, netSem, ua).filterNotNull()
                    if (cLumas.isNotEmpty()) {
                        val cm = withContext(computeDispatcher) { ChannelModel.cornerModel(cLumas) }
                        val (ct, _) = if (cm.active.isNotEmpty()) {
                            withContext(computeDispatcher) { modelThresholds(cm, cLumas) }
                        } else Thresholds(0.0, 0.0, 0.0) to emptyList()
                        if (maskUsable(cm, ct)) {
                            model = cm
                            thr = ct
                        }
                    }
                }
            }
        }

        val activeModel = model
        val activeThr = thr
        if (activeModel == null || activeThr == null) {
            return AdSkipBreakScanner.mergeAndFilterBreaks(emptyList(), introBreak, durationSec)
        }

        val ctx = AdSkipBreakScanContext(
            channelName = channel.displayName,
            chKey = chKey,
            sSec = sSec,
            durationSec = durationSec,
            segs = segs,
            grid = grid,
            segS = playlist.medianSegmentSec,
            model = activeModel,
            thresholds = activeThr,
            lumaCache = lumaCache,
            failedProbes = failedProbes,
            preKnown = emptyMap(),
            ua = ua,
        )
        return scanMidrollBreaks(ctx = ctx, introBreak = introBreak, par = effPar, onProgress = onProgress)
    }

    private suspend fun fetchLumaWave(
        indices: List<Int>,
        segs: List<HlsSegment>,
        lumaCache: ConcurrentHashMap<Int, FloatArray>,
        failedProbes: MutableSet<Int>,
        netSem: Semaphore,
        ua: String,
    ): List<FloatArray?> = coroutineScope {
        indices.map { idx ->
            async {
                if (idx !in segs.indices) return@async null
                lumaCache[idx]?.let { return@async it }
                if (idx in failedProbes) return@async null
                val bytes = withContext(ioDispatcher) {
                    netSem.withPermit { fetchProbeTs(segs[idx].url, ua) }
                }
                if (bytes == null) {
                    failedProbes.add(idx)
                    return@async null
                }
                val luma = withContext(computeDispatcher) {
                    decodeSem.withPermit { KeyframeDecoder.decodeFirstKeyframeLuma(bytes) }
                }
                if (luma == null) {
                    failedProbes.add(idx)
                    return@async null
                }
                lumaCache[idx] = luma
                luma
            }
        }.awaitAll()
    }

    private fun isSupportedCatchup(channel: NuvioChannel, programme: NuvioProgramme): Boolean {
        if (!channel.catchup || channel.streamUrl.isBlank()) return false
        if (programme.stopMs - programme.startMs < MIN_PROGRAMME_MS) return false
        val kind = channel.catchupType?.trim()?.lowercase().orEmpty()
        if (kind in UNSUPPORTED_KINDS) return false
        if (XTREAM_LIVE_PATH.containsMatchIn(channel.streamUrl.substringBefore('?'))) return false
        return true
    }

    private suspend fun fetchText(client: OkHttpClient, url: String, ua: String): String? {
        for (attempt in 0..1) {
            try {
                val req = Request.Builder().url(url).header("User-Agent", ua).build()
                val text = executeCall(client, req) { resp ->
                    if (!resp.isSuccessful) null else resp.body.string()
                }
                if (!text.isNullOrBlank()) return text
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                Log.w(TAG, "fetchText(<UKRYTE>) attempt=$attempt failed: ${e.javaClass.simpleName}")
            }
        }
        return null
    }

    private suspend fun fetchProbeTs(url: String, ua: String): ByteArray? {
        for (attempt in 0..1) {
            try {
                val req = Request.Builder().url(url).header("User-Agent", ua).build()
                val bytes = executeCall(probeClient, req) { resp ->
                    if (!resp.isSuccessful) null
                    else TsKeyframeCutter.readKeyframe(resp.body.byteStream())
                }
                if (bytes != null && bytes.isNotEmpty()) return bytes
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                if (attempt == 1) {
                    Log.d(TAG, "fetchProbeTs(<UKRYTE>) failed: ${e.javaClass.simpleName}")
                }
            }
        }
        return null
    }

    private suspend fun fetchFullSegmentBytes(url: String, ua: String): ByteArray? {
        for (attempt in 0..1) {
            try {
                val req = Request.Builder().url(url).header("User-Agent", ua).build()
                val bytes = executeCall(fullClient, req) { resp ->
                    if (!resp.isSuccessful) null else resp.body.bytes()
                }
                if (bytes != null && bytes.isNotEmpty()) return bytes
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                if (attempt == 1) {
                    Log.w(TAG, "fetchFullSegment(<UKRYTE>) failed: ${e.javaClass.simpleName}")
                }
            }
        }
        return null
    }

    private suspend fun <T> executeCall(
        client: OkHttpClient,
        request: Request,
        onResponse: (Response) -> T,
    ): T = suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use(onResponse)
                    if (cont.isActive) cont.resume(result)
                } catch (t: Throwable) {
                    if (cont.isActive) cont.resumeWithException(t)
                }
            }
        })
    }

    companion object {
        private const val TAG = "ForkAdSkip"
        private const val DEFAULT_UA = "VLC/3.0.0 LibVLC/3.0.0"
        private const val MIN_PROGRAMME_MS = 5L * 60_000L
        private val UNSUPPORTED_KINDS = setOf("xtream", "xc", "flussonic", "flussonic-hls", "flussonic-ts", "fs")
        private val XTREAM_LIVE_PATH = Regex("""^https?://[^/]+/(?:live/)?[^/]+/[^/]+/\d+(?:\.[A-Za-z0-9]+)?$""", RegexOption.IGNORE_CASE)
    }
}
