package pl.iptv.owntv.uinuvio.engine

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import pl.iptv.owntv.ext.memory.PhysicalMemoryRegulator
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Bezpieczny magazyn stanu UI Nuvio w `filesDir/nuvio_ui/`.
 * Odporny na puste i urwane pliki JSON (zero `JsonDecodingException EOF`),
 * obsluguje Tryb goscia (`guestMode`), `Linear My List`, cache rzedow i filtry grup.
 */
class NuvioStateStore(
    context: Context,
    private val memoryRegulator: PhysicalMemoryRegulator,
) {
    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "nuvio_ui").apply { mkdirs() }
    private val prefsSp = appContext.getSharedPreferences(SP_PREFS, Context.MODE_PRIVATE)
    private val lock = Any()

    private val _prefs = MutableStateFlow(loadPrefs())
    val prefs: StateFlow<NuvioUiPrefsState> = _prefs.asStateFlow()

    private val _resumes = MutableStateFlow<List<NuvioResumeEntry>>(emptyList())
    val resumes: StateFlow<List<NuvioResumeEntry>> = _resumes.asStateFlow()

    private val _myList = MutableStateFlow<List<NuvioMyListEntry>>(emptyList())
    val myList: StateFlow<List<NuvioMyListEntry>> = _myList.asStateFlow()

    private val _recents = MutableStateFlow<List<NuvioRecentEntry>>(emptyList())
    val recents: StateFlow<List<NuvioRecentEntry>> = _recents.asStateFlow()

    private val _disabledCategoryIds = MutableStateFlow<Set<Long>>(emptySet())
    val disabledCategoryIds: StateFlow<Set<Long>> = _disabledCategoryIds.asStateFlow()

    private val _hiddenChannelIds = MutableStateFlow<Set<Long>>(emptySet())
    val hiddenChannelIds: StateFlow<Set<Long>> = _hiddenChannelIds.asStateFlow()

    private val _unavailableUntil = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val unavailableUntil: StateFlow<Map<Long, Long>> = _unavailableUntil.asStateFlow()

    private val _manualEpg = MutableStateFlow<Map<Long, String>>(emptyMap())
    val manualEpg: StateFlow<Map<Long, String>> = _manualEpg.asStateFlow()

    private val _searchHistory = MutableStateFlow<List<String>>(emptyList())
    val searchHistory: StateFlow<List<String>> = _searchHistory.asStateFlow()

    private val catchupDepthDays = ConcurrentHashMap<Long, Int>()
    private val catchupDepthCheckedAt = ConcurrentHashMap<Long, Long>()

    @Volatile
    private var loaded = false

    fun ensureLoaded() {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            _resumes.value = readResumes()
            _myList.value = readMyList()
            _recents.value = readRecents()
            _disabledCategoryIds.value = readLongSet("disabled_categories.json")
            _hiddenChannelIds.value = readLongSet("hidden_channels.json")
            _unavailableUntil.value = readUnavailable()
            _manualEpg.value = readManualEpg()
            _searchHistory.value = readStringList("search_history.json")
            readCatchupDepth()
            loaded = true
        }
    }

    private fun defaultPreviewByRam(): Boolean {
        val snap = memoryRegulator.snapshot(appContext)
        return snap.totalBytes >= 2_500L * 1024L * 1024L && snap.tier != PhysicalMemoryRegulator.RamTier.LOW_RAM
    }

    private fun loadPrefs(): NuvioUiPrefsState {
        val defaultPreview = defaultPreviewByRam()
        val startName = prefsSp.getString("start_on", NuvioStartDestination.GUIDE.name)
        val startOn = runCatching { NuvioStartDestination.valueOf(startName ?: "GUIDE") }
            .getOrDefault(NuvioStartDestination.GUIDE)
        return NuvioUiPrefsState(
            nuvioUiEnabled = prefsSp.getBoolean("nuvio_ui_enabled", true),
            startOn = startOn,
            previewEnabled = prefsSp.getBoolean("preview_enabled", defaultPreview),
            reducedMotion = prefsSp.getBoolean("reduced_motion", false),
            highContrast = prefsSp.getBoolean("high_contrast", false),
            hideSportsScores = prefsSp.getBoolean("hide_sports_scores", false),
            guestMode = prefsSp.getBoolean("guest_mode", false),
        )
    }

    fun updatePrefs(transform: (NuvioUiPrefsState) -> NuvioUiPrefsState) {
        val next = transform(_prefs.value)
        _prefs.value = next
        prefsSp.edit()
            .putBoolean("nuvio_ui_enabled", next.nuvioUiEnabled)
            .putString("start_on", next.startOn.name)
            .putBoolean("preview_enabled", next.previewEnabled)
            .putBoolean("reduced_motion", next.reducedMotion)
            .putBoolean("high_contrast", next.highContrast)
            .putBoolean("hide_sports_scores", next.hideSportsScores)
            .putBoolean("guest_mode", next.guestMode)
            .apply()
    }

    fun saveResume(entry: NuvioResumeEntry) {
        ensureLoaded()
        if (_prefs.value.guestMode) return
        synchronized(lock) {
            val next = (_resumes.value.filterNot { it.channelId == entry.channelId && it.startMs == entry.startMs } + entry)
                .sortedByDescending { it.updatedMs }
                .take(MAX_RESUMES)
            _resumes.value = next
            writeResumes(next)
        }
    }

    fun resumeFor(channelId: Long, startMs: Long): NuvioResumeEntry? {
        ensureLoaded()
        return _resumes.value.firstOrNull { it.channelId == channelId && it.startMs == startMs }
    }

    fun toggleMyList(entry: NuvioMyListEntry): Boolean {
        ensureLoaded()
        synchronized(lock) {
            val exists = _myList.value.any { it.key == entry.key }
            val next = if (exists) {
                _myList.value.filterNot { it.key == entry.key }
            } else {
                (listOf(entry) + _myList.value).take(MAX_MY_LIST)
            }
            _myList.value = next
            writeMyList(next)
            return !exists
        }
    }

    fun isInMyList(key: String): Boolean {
        ensureLoaded()
        return _myList.value.any { it.key == key }
    }

    fun recordRecent(entry: NuvioRecentEntry) {
        ensureLoaded()
        if (_prefs.value.guestMode) return
        synchronized(lock) {
            val next = (listOf(entry) + _recents.value.filterNot {
                it.channelId == entry.channelId && it.startMs == entry.startMs
            }).take(MAX_RECENTS)
            _recents.value = next
            writeRecents(next)
        }
    }

    fun toggleDisabledCategory(categoryId: Long) {
        ensureLoaded()
        synchronized(lock) {
            val cur = _disabledCategoryIds.value
            val next = if (categoryId in cur) cur - categoryId else cur + categoryId
            _disabledCategoryIds.value = next
            writeLongSet("disabled_categories.json", next)
        }
    }

    fun resetDisabledCategories() {
        ensureLoaded()
        synchronized(lock) {
            _disabledCategoryIds.value = emptySet()
            writeLongSet("disabled_categories.json", emptySet())
        }
    }

    fun setChannelHidden(channelId: Long, hidden: Boolean) {
        ensureLoaded()
        synchronized(lock) {
            val next = if (hidden) _hiddenChannelIds.value + channelId else _hiddenChannelIds.value - channelId
            _hiddenChannelIds.value = next
            writeLongSet("hidden_channels.json", next)
        }
    }

    fun unhideAllChannels() {
        ensureLoaded()
        synchronized(lock) {
            _hiddenChannelIds.value = emptySet()
            writeLongSet("hidden_channels.json", emptySet())
        }
    }

    fun markChannelUnavailable(channelId: Long, nowMs: Long = System.currentTimeMillis()) {
        ensureLoaded()
        synchronized(lock) {
            val until = nowMs + UNAVAILABLE_TTL_MS
            val next = _unavailableUntil.value.toMutableMap().apply { put(channelId, until) }
            _unavailableUntil.value = next
            writeUnavailable(next)
        }
    }

    fun markChannelAvailable(channelId: Long) {
        ensureLoaded()
        if (channelId !in _unavailableUntil.value) return
        synchronized(lock) {
            val next = _unavailableUntil.value - channelId
            _unavailableUntil.value = next
            writeUnavailable(next)
        }
    }

    fun isUnavailable(channelId: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        val until = _unavailableUntil.value[channelId] ?: return false
        return until > nowMs
    }

    fun setManualEpg(channelId: Long, epgChannelId: String?) {
        ensureLoaded()
        synchronized(lock) {
            val next = if (epgChannelId == null) _manualEpg.value - channelId
            else _manualEpg.value + (channelId to epgChannelId)
            _manualEpg.value = next
            writeManualEpg(next)
        }
    }

    fun effectiveEpgId(channel: NuvioChannel): String? {
        val manual = _manualEpg.value[channel.id]
        return when {
            manual == null -> channel.epgChannelId
            manual.isEmpty() -> null
            else -> manual
        }
    }

    fun addSearchQuery(query: String) {
        val q = query.trim()
        if (q.length < 2 || _prefs.value.guestMode) return
        ensureLoaded()
        synchronized(lock) {
            val next = (listOf(q) + _searchHistory.value.filterNot { it.equals(q, ignoreCase = true) }).take(MAX_SEARCH_HISTORY)
            _searchHistory.value = next
            writeStringList("search_history.json", next)
        }
    }

    fun removeSearchQuery(query: String) {
        ensureLoaded()
        synchronized(lock) {
            val next = _searchHistory.value.filterNot { it == query }
            _searchHistory.value = next
            writeStringList("search_history.json", next)
        }
    }

    fun getCatchupDepthDays(sourceId: Long): Int? = catchupDepthDays[sourceId]

    fun needsCatchupDepthProbe(sourceId: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        val last = catchupDepthCheckedAt[sourceId] ?: return true
        return nowMs - last >= UNAVAILABLE_TTL_MS
    }

    fun saveCatchupDepth(sourceId: Long, days: Int?, checkedAtMs: Long = System.currentTimeMillis()) {
        if (days != null && days > 0) catchupDepthDays[sourceId] = days
        catchupDepthCheckedAt[sourceId] = checkedAtMs
        synchronized(lock) {
            val obj = JSONObject()
            catchupDepthDays.forEach { (sid, d) ->
                obj.put(sid.toString(), JSONObject().put("days", d).put("at", catchupDepthCheckedAt[sid] ?: checkedAtMs))
            }
            catchupDepthCheckedAt.forEach { (sid, at) ->
                if (!obj.has(sid.toString())) {
                    obj.put(sid.toString(), JSONObject().put("days", 0).put("at", at))
                }
            }
            safeWriteText("catchup_depth.json", obj.toString())
        }
    }

    /** Zapis rzedu kafelkow z twardym zakazem cachowania pustej listy. */
    fun saveRailCache(profileId: Long, filterId: String, tiles: List<NuvioTile>) {
        if (tiles.isEmpty()) return
        val arr = JSONArray()
        tiles.forEach { t ->
            val p = t.programme
            arr.put(
                JSONObject().apply {
                    put("cid", t.channel.id)
                    put("sid", t.channel.sourceId)
                    put("cname", t.channel.displayName)
                    put("clogo", t.channel.logoUrl ?: "")
                    put("curl", t.channel.streamUrl)
                    put("cepg", t.channel.epgChannelId ?: "")
                    put("ccu", t.channel.catchup)
                    put("ccud", t.channel.catchupDays)
                    put("mark", t.mark.name)
                    put("prog", t.progress ?: -1f)
                    put("series", t.series)
                    put("extra", t.extra ?: "")
                    put("img", t.resolvedImageUrl ?: "")
                    if (p != null) {
                        put("pid", p.id)
                        put("ptitle", p.title)
                        put("pstart", p.startMs)
                        put("pstop", p.stopMs)
                        put("pep", p.episodeLabel ?: "")
                    }
                },
            )
        }
        safeWriteText("niunia_rail_${profileId}_$filterId.json", arr.toString())
    }

    fun loadRailCache(profileId: Long, filterId: String, nowMs: Long): List<NuvioTile> {
        val text = safeReadText("niunia_rail_${profileId}_$filterId.json") ?: return emptyList()
        return runCatching {
            val arr = JSONArray(text)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val cid = o.optLong("cid", -1L)
                    if (cid <= 0L) continue
                    val ch = NuvioChannel(
                        id = cid,
                        sourceId = o.optLong("sid", 0L),
                        categoryId = null,
                        name = o.optString("cname"),
                        displayName = o.optString("cname"),
                        logoUrl = o.optString("clogo").takeIf { it.isNotBlank() },
                        streamUrl = o.optString("curl"),
                        epgChannelId = o.optString("cepg").takeIf { it.isNotBlank() },
                        number = null,
                        catchup = o.optBoolean("ccu", false),
                        catchupDays = o.optInt("ccud", 0),
                        catchupSource = null,
                        catchupType = null,
                    )
                    val ptitle = o.optString("ptitle")
                    val p = if (ptitle.isNotBlank()) {
                        NuvioProgramme(
                            id = o.optLong("pid", 0L),
                            sourceId = ch.sourceId,
                            epgChannelId = ch.epgChannelId ?: "",
                            startMs = o.optLong("pstart", 0L),
                            stopMs = o.optLong("pstop", 0L),
                            title = ptitle,
                            episodeLabel = o.optString("pep").takeIf { it.isNotBlank() },
                        )
                    } else null
                    // Twardy filtr watchable przy odczycie z dysku.
                    val watchable = p == null || p.isLiveAt(nowMs) || (p.isPastAt(nowMs) && ch.catchup)
                    if (!watchable) continue
                    val mark = runCatching { NuvioTileMark.valueOf(o.optString("mark")) }
                        .getOrDefault(NuvioTileMark.LIVE)
                    val prog = o.optDouble("prog", -1.0).toFloat().takeIf { it >= 0f }
                    add(
                        NuvioTile(
                            channel = ch,
                            programme = p,
                            mark = mark,
                            progress = prog,
                            series = o.optBoolean("series", false),
                            extra = o.optString("extra").takeIf { it.isNotBlank() },
                            resolvedImageUrl = o.optString("img").takeIf { it.isNotBlank() },
                        ),
                    )
                }
            }
        }.onFailure {
            Log.w(TAG, "loadRailCache($filterId): ${it.javaClass.simpleName}: ${it.message}")
        }.getOrDefault(emptyList())
    }

    internal fun safeReadText(fileName: String): String? {
        val f = File(dir, fileName)
        if (!f.isFile || f.length() == 0L) return null
        return runCatching { f.readText(Charsets.UTF_8).takeIf { it.isNotBlank() } }
            .onFailure { Log.w(TAG, "read $fileName: ${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull()
    }

    internal fun safeWriteText(fileName: String, content: String) {
        val f = File(dir, fileName)
        val tmp = File(dir, "$fileName.tmp")
        runCatching {
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(f)) {
                f.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure { Log.w(TAG, "write $fileName: ${it.javaClass.simpleName}: ${it.message}") }
    }

    private fun readResumes(): List<NuvioResumeEntry> {
        val txt = safeReadText("resumes.json") ?: return emptyList()
        return runCatching {
            val arr = JSONArray(txt)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        NuvioResumeEntry(
                            channelId = o.getLong("cid"),
                            title = o.getString("title"),
                            startMs = o.getLong("start"),
                            stopMs = o.getLong("stop"),
                            positionMs = o.getLong("pos"),
                            updatedMs = o.getLong("upd"),
                            episodeLabel = o.optString("ep").takeIf { it.isNotBlank() },
                            imageUrl = o.optString("img").takeIf { it.isNotBlank() },
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeResumes(list: List<NuvioResumeEntry>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(
                JSONObject().put("cid", r.channelId).put("title", r.title)
                    .put("start", r.startMs).put("stop", r.stopMs)
                    .put("pos", r.positionMs).put("upd", r.updatedMs)
                    .put("ep", r.episodeLabel ?: "").put("img", r.imageUrl ?: ""),
            )
        }
        safeWriteText("resumes.json", arr.toString())
    }

    private fun readMyList(): List<NuvioMyListEntry> {
        val txt = safeReadText("my_list.json") ?: return emptyList()
        return runCatching {
            val arr = JSONArray(txt)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        NuvioMyListEntry(
                            key = o.getString("key"),
                            title = o.getString("title"),
                            channelId = o.getLong("cid"),
                            channelName = o.getString("cname"),
                            epgChannelId = o.optString("epg").takeIf { it.isNotBlank() },
                            startMs = o.getLong("start"),
                            stopMs = o.getLong("stop"),
                            addedAtMs = o.getLong("at"),
                            episodeLabel = o.optString("ep").takeIf { it.isNotBlank() },
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeMyList(list: List<NuvioMyListEntry>) {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(
                JSONObject().put("key", e.key).put("title", e.title)
                    .put("cid", e.channelId).put("cname", e.channelName)
                    .put("epg", e.epgChannelId ?: "").put("start", e.startMs)
                    .put("stop", e.stopMs).put("at", e.addedAtMs).put("ep", e.episodeLabel ?: ""),
            )
        }
        safeWriteText("my_list.json", arr.toString())
    }

    private fun readRecents(): List<NuvioRecentEntry> {
        val txt = safeReadText("recents.json") ?: return emptyList()
        return runCatching {
            val arr = JSONArray(txt)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        NuvioRecentEntry(
                            channelId = o.getLong("cid"),
                            programmeTitle = o.optString("title").takeIf { it.isNotBlank() },
                            startMs = o.optLong("start", -1L).takeIf { it > 0L },
                            stopMs = o.optLong("stop", -1L).takeIf { it > 0L },
                            watchedAtMs = o.getLong("at"),
                            isArchive = o.optBoolean("arch", false),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeRecents(list: List<NuvioRecentEntry>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(
                JSONObject().put("cid", r.channelId)
                    .put("title", r.programmeTitle ?: "")
                    .put("start", r.startMs ?: -1L)
                    .put("stop", r.stopMs ?: -1L)
                    .put("at", r.watchedAtMs)
                    .put("arch", r.isArchive),
            )
        }
        safeWriteText("recents.json", arr.toString())
    }

    private fun readLongSet(fileName: String): Set<Long> {
        val txt = safeReadText(fileName) ?: return emptySet()
        return runCatching {
            val arr = JSONArray(txt)
            HashSet<Long>(arr.length()).apply {
                for (i in 0 until arr.length()) add(arr.getLong(i))
            }
        }.getOrDefault(emptySet())
    }

    private fun writeLongSet(fileName: String, set: Set<Long>) {
        val arr = JSONArray()
        set.forEach { arr.put(it) }
        safeWriteText(fileName, arr.toString())
    }

    private fun readStringList(fileName: String): List<String> {
        val txt = safeReadText(fileName) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(txt)
            List(arr.length()) { arr.getString(it) }
        }.getOrDefault(emptyList())
    }

    private fun writeStringList(fileName: String, list: List<String>) {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        safeWriteText(fileName, arr.toString())
    }

    private fun readUnavailable(): Map<Long, Long> {
        val txt = safeReadText("unavailable.json") ?: return emptyMap()
        val now = System.currentTimeMillis()
        return runCatching {
            val obj = JSONObject(txt)
            buildMap {
                obj.keys().forEach { k ->
                    val id = k.toLongOrNull() ?: return@forEach
                    val until = obj.optLong(k, 0L)
                    if (until > now) put(id, until)
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun writeUnavailable(map: Map<Long, Long>) {
        val obj = JSONObject()
        map.forEach { (id, until) -> obj.put(id.toString(), until) }
        safeWriteText("unavailable.json", obj.toString())
    }

    private fun readManualEpg(): Map<Long, String> {
        val txt = safeReadText("manual_epg.json") ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(txt)
            buildMap {
                obj.keys().forEach { k ->
                    k.toLongOrNull()?.let { put(it, obj.optString(k, "")) }
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun writeManualEpg(map: Map<Long, String>) {
        val obj = JSONObject()
        map.forEach { (id, epg) -> obj.put(id.toString(), epg) }
        safeWriteText("manual_epg.json", obj.toString())
    }

    private fun readCatchupDepth() {
        val txt = safeReadText("catchup_depth.json") ?: return
        runCatching {
            val obj = JSONObject(txt)
            obj.keys().forEach { k ->
                val sid = k.toLongOrNull() ?: return@forEach
                val entry = obj.optJSONObject(k) ?: return@forEach
                val d = entry.optInt("days", 0)
                val at = entry.optLong("at", 0L)
                if (d > 0) catchupDepthDays[sid] = d
                if (at > 0L) catchupDepthCheckedAt[sid] = at
            }
        }
    }

    companion object {
        private const val TAG = "ForkNuvioStore"
        private const val SP_PREFS = "nuvio_ui_prefs"
        private const val UNAVAILABLE_TTL_MS = 24L * 60 * 60 * 1000L
        private const val MAX_RESUMES = 40
        private const val MAX_MY_LIST = 50
        private const val MAX_RECENTS = 40
        private const val MAX_SEARCH_HISTORY = 12
    }
}
