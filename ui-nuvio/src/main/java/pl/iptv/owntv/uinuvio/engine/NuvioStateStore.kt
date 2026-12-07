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

    private val _followedShows = MutableStateFlow<List<NuvioFollowedShow>>(emptyList())
    val followedShows: StateFlow<List<NuvioFollowedShow>> = _followedShows.asStateFlow()

    private val _dismissedAutoFollow = MutableStateFlow<Set<String>>(emptySet())

    private val _watchRecords = MutableStateFlow<List<NuvioWatchRecord>>(emptyList())
    val watchRecords: StateFlow<List<NuvioWatchRecord>> = _watchRecords.asStateFlow()

    private val _reminders = MutableStateFlow<List<NuvioReminder>>(emptyList())
    val reminders: StateFlow<List<NuvioReminder>> = _reminders.asStateFlow()

    private val _habitEvents = MutableStateFlow<List<NuvioHabitEvent>>(emptyList())
    val habitEvents: StateFlow<List<NuvioHabitEvent>> = _habitEvents.asStateFlow()

    private val _recentCountries = MutableStateFlow<List<String>>(emptyList())
    val recentCountries: StateFlow<List<String>> = _recentCountries.asStateFlow()

    private val _lastSearchQuery = MutableStateFlow(prefsSp.getString("last_search_query", "") ?: "")
    val lastSearchQuery: StateFlow<String> = _lastSearchQuery.asStateFlow()

    private val _returnFocus = MutableStateFlow<NuvioReturnFocus?>(null)
    val returnFocus: StateFlow<NuvioReturnFocus?> = _returnFocus.asStateFlow()

    @Volatile
    var selectedGuideFilterId: Long = -1L

    private val firedReminderKeys = ConcurrentHashMap.newKeySet<String>()

    private val catchupDepthDays = ConcurrentHashMap<Long, Int>()
    private val catchupDepthCheckedAt = ConcurrentHashMap<Long, Long>()

    @Volatile
    private var loaded = false

    fun ensureLoaded() {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            _resumes.value = readResumes()
            val loadedMyList = readMyList()
            _myList.value = loadedMyList
            _recents.value = readRecents()
            _disabledCategoryIds.value = readLongSet("disabled_categories.json")
            _hiddenChannelIds.value = readLongSet("hidden_channels.json")
            _unavailableUntil.value = readUnavailable()
            _manualEpg.value = readManualEpg()
            _searchHistory.value = readStringList("search_history.json")
            val loadedFollowed = readFollowedShows()
            val mergedFollowed = loadedFollowed.toMutableList()
            val seenShowKeys = loadedFollowed.mapTo(HashSet()) { it.showKey }
            var migrated = false
            for (item in loadedMyList) {
                val showKey = NuvioShowIdentity.normalizeTitle(item.title)
                if (showKey.isNotEmpty() && seenShowKeys.add(showKey)) {
                    mergedFollowed.add(
                        NuvioFollowedShow(
                            showKey = showKey,
                            title = NuvioShowIdentity.showDisplayTitle(item.title),
                            addedAtMs = item.addedAtMs,
                            autoAdded = false,
                        ),
                    )
                    migrated = true
                }
            }
            if (migrated) {
                val capped = mergedFollowed.take(MAX_FOLLOWED_SHOWS)
                _followedShows.value = capped
                writeFollowedShows(capped)
            } else {
                _followedShows.value = loadedFollowed
            }
            _dismissedAutoFollow.value = readStringList("dismissed_follow.json").toSet()
            _watchRecords.value = readWatchRecords()
            _reminders.value = readReminders()
            _habitEvents.value = readHabitEvents()
            _recentCountries.value = readStringList("recent_countries.json").map { NuvioCountryDetector.canonicalCode(it) }.distinct()
            readCatchupDepth()
            loaded = true
        }
    }

    private fun defaultPreviewByRam(): Boolean {
        val snap = memoryRegulator.snapshot(appContext)
        return snap.totalBytes >= 2_500L * 1024L * 1024L && snap.tier != PhysicalMemoryRegulator.RamTier.LOW_RAM
    }

    private fun loadPrefs(): NuvioUiPrefsState {
        val startName = prefsSp.getString("start_on", NuvioStartDestination.GUIDE.name)
        val startOn = runCatching { NuvioStartDestination.valueOf(startName ?: "GUIDE") }
            .getOrDefault(NuvioStartDestination.GUIDE)
        val hiddenDiscover = prefsSp.getStringSet("hidden_discover_rows", emptySet())?.toSet().orEmpty()
        val rawPar = prefsSp.getInt("live_tv_adskip_parallel", 6)
        val par = if (rawPar == 4 || rawPar == 6 || rawPar == 8) rawPar else 6
        return NuvioUiPrefsState(
            nuvioUiEnabled = prefsSp.getBoolean("nuvio_ui_enabled", true),
            startOn = startOn,
            previewEnabled = prefsSp.getBoolean("preview_enabled", true),
            reducedMotion = prefsSp.getBoolean("reduced_motion", false),
            highContrast = prefsSp.getBoolean("high_contrast", false),
            hideSportsScores = prefsSp.getBoolean("hide_sports_scores", false),
            guestMode = prefsSp.getBoolean("guest_mode", false),
            cleanChannelNames = prefsSp.getBoolean("clean_channel_names", true),
            preferredCountry = prefsSp.getString("preferred_country", "PL") ?: "PL",
            onlyPreferredCountry = prefsSp.getBoolean("only_preferred_country", false),
            autoFollowShows = prefsSp.getBoolean("auto_follow_shows", true),
            remindersEnabled = prefsSp.getBoolean("reminders_enabled", true),
            liveNoAskInArchive = prefsSp.getBoolean("live_no_ask_archive", false),
            hiddenDiscoverRows = hiddenDiscover,
            adSkipEnabled = prefsSp.getBoolean("live_tv_adskip_enabled", true),
            adSkipAuto = prefsSp.getBoolean("live_tv_adskip_auto", false),
            adSkipParallel = par,
            adSkipBlackDetect = prefsSp.getBoolean("live_tv_adskip_black", true),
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
            .putBoolean("clean_channel_names", next.cleanChannelNames)
            .putString("preferred_country", next.preferredCountry)
            .putBoolean("only_preferred_country", next.onlyPreferredCountry)
            .putBoolean("auto_follow_shows", next.autoFollowShows)
            .putBoolean("reminders_enabled", next.remindersEnabled)
            .putBoolean("live_no_ask_archive", next.liveNoAskInArchive)
            .putStringSet("hidden_discover_rows", next.hiddenDiscoverRows)
            .putBoolean("live_tv_adskip_enabled", next.adSkipEnabled)
            .putBoolean("live_tv_adskip_auto", next.adSkipAuto)
            .putInt("live_tv_adskip_parallel", next.adSkipParallel)
            .putBoolean("live_tv_adskip_black", next.adSkipBlackDetect)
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

    fun recordHabitEvent(
        title: String?,
        channelId: Long,
        watchedAtMs: Long = System.currentTimeMillis(),
    ) {
        ensureLoaded()
        if (_prefs.value.guestMode) return
        val cleanTitle = title?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val showKey = NuvioShowIdentity.normalizeTitle(cleanTitle)
        if (showKey.isEmpty()) return
        val (dow, mod) = NuvioHabitEngine.dayTimeParts(watchedAtMs)
        synchronized(lock) {
            val dup = _habitEvents.value.firstOrNull {
                it.showKey == showKey && kotlin.math.abs(watchedAtMs - it.watchedAtMs) < 20 * 60_000L
            }
            if (dup != null) return
            val ev = NuvioHabitEvent(
                showKey = showKey,
                title = NuvioShowIdentity.showDisplayTitle(cleanTitle),
                channelId = channelId,
                dayOfWeek = dow,
                minuteOfDay = mod,
                watchedAtMs = watchedAtMs,
            )
            val next = (listOf(ev) + _habitEvents.value).take(MAX_HABIT_EVENTS)
            _habitEvents.value = next
            writeHabitEvents(next)
        }
    }

    fun recordCountryPick(code: String) {
        ensureLoaded()
        if (code.equals("ALL", ignoreCase = true)) return
        val canon = NuvioCountryDetector.canonicalCode(code)
        if (canon.isBlank()) return
        synchronized(lock) {
            val next = (listOf(canon) + _recentCountries.value.filterNot { it.equals(canon, true) }).take(16)
            _recentCountries.value = next
            writeStringList("recent_countries.json", next)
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

    fun isGuideDisabled(channelId: Long): Boolean {
        ensureLoaded()
        return _manualEpg.value[channelId] == MANUAL_EPG_NONE
    }

    fun effectiveEpgId(channel: NuvioChannel): String? {
        val manual = _manualEpg.value[channel.id]
        return when {
            manual == null -> channel.epgChannelId
            manual == MANUAL_EPG_NONE || manual.isEmpty() -> null
            else -> manual
        }
    }

    fun setLastSearchQuery(query: String) {
        val q = query.trim()
        _lastSearchQuery.value = q
        prefsSp.edit().putString("last_search_query", q).apply()
    }

    fun setReturnFocus(focus: NuvioReturnFocus?) {
        _returnFocus.value = focus
    }

    fun saveReturnFocus(
        screenTag: String,
        channelId: Long,
        programmeStartMs: Long,
        fromRail: Boolean = false,
    ) {
        setReturnFocus(
            NuvioReturnFocus(
                channelId = channelId,
                programmeStartMs = programmeStartMs,
                fromRail = fromRail,
                screenTag = screenTag,
            ),
        )
    }

    fun consumeReturnFocus(screenTag: String = "GUIDE"): NuvioReturnFocus? {
        val cur = _returnFocus.value ?: return null
        if (cur.screenTag != screenTag) return null
        _returnFocus.value = null
        return cur
    }

    fun toggleFollowShow(title: String): Boolean {
        ensureLoaded()
        val key = NuvioShowIdentity.normalizeTitle(title)
        if (key.isEmpty()) return false
        val displayTitle = NuvioShowIdentity.showDisplayTitle(title)
        synchronized(lock) {
            val existing = _followedShows.value.any { it.showKey == key }
            if (existing) {
                val next = _followedShows.value.filterNot { it.showKey == key }
                _followedShows.value = next
                writeFollowedShows(next)
                val dismissed = _dismissedAutoFollow.value + key
                _dismissedAutoFollow.value = dismissed
                writeStringList("dismissed_follow.json", dismissed.toList())
                return false
            }
            val added = NuvioFollowedShow(key, displayTitle, System.currentTimeMillis(), autoAdded = false)
            val next = (listOf(added) + _followedShows.value).take(MAX_FOLLOWED_SHOWS)
            _followedShows.value = next
            writeFollowedShows(next)
            if (key in _dismissedAutoFollow.value) {
                val dismissed = _dismissedAutoFollow.value - key
                _dismissedAutoFollow.value = dismissed
                writeStringList("dismissed_follow.json", dismissed.toList())
            }
            return true
        }
    }

    fun isFollowingShow(title: String): Boolean {
        ensureLoaded()
        val key = NuvioShowIdentity.normalizeTitle(title)
        return key.isNotEmpty() && _followedShows.value.any { it.showKey == key }
    }

    fun recordWatchProgress(
        showTitle: String,
        epKey: String,
        watchedMs: Long,
        durationMs: Long,
    ) {
        ensureLoaded()
        if (_prefs.value.guestMode) return
        val showKey = NuvioShowIdentity.normalizeTitle(showTitle)
        if (showKey.isEmpty() || durationMs <= 0L) return
        val effectiveEpKey = epKey.ifEmpty { showKey }
        val key = "$showKey|$effectiveEpKey"
        val frac = (watchedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        val status = when {
            frac >= 0.85f -> NuvioWatchStatus.WATCHED
            watchedMs >= 90_000L -> NuvioWatchStatus.IN_PROGRESS
            else -> return
        }
        synchronized(lock) {
            val prev = _watchRecords.value.firstOrNull { it.key == key }
            val nextStatus = if (prev?.status == NuvioWatchStatus.WATCHED) NuvioWatchStatus.WATCHED else status
            val rec = NuvioWatchRecord(
                key = key,
                showKey = showKey,
                episodeKey = effectiveEpKey,
                watchedMs = maxOf(watchedMs, prev?.watchedMs ?: 0L),
                durationMs = durationMs,
                status = nextStatus,
                updatedAtMs = System.currentTimeMillis(),
            )
            val next = (listOf(rec) + _watchRecords.value.filterNot { it.key == key }).take(MAX_WATCH_LOG)
            _watchRecords.value = next
            writeWatchRecords(next)

            if (_prefs.value.autoFollowShows && showKey !in _dismissedAutoFollow.value &&
                _followedShows.value.none { it.showKey == showKey }
            ) {
                val watchedEps = next.count { it.showKey == showKey && it.status == NuvioWatchStatus.WATCHED }
                if (watchedEps >= 2) {
                    val autoEntry = NuvioFollowedShow(
                        showKey = showKey,
                        title = NuvioShowIdentity.showDisplayTitle(showTitle),
                        addedAtMs = System.currentTimeMillis(),
                        autoAdded = true,
                    )
                    val nextFollowed = (listOf(autoEntry) + _followedShows.value).take(MAX_FOLLOWED_SHOWS)
                    _followedShows.value = nextFollowed
                    writeFollowedShows(nextFollowed)
                }
            }
        }
    }

    fun markEpisodeWatched(showTitle: String, epKey: String, watched: Boolean) {
        ensureLoaded()
        val showKey = NuvioShowIdentity.normalizeTitle(showTitle)
        if (showKey.isEmpty()) return
        val effectiveEpKey = epKey.ifEmpty { showKey }
        val key = "$showKey|$effectiveEpKey"
        synchronized(lock) {
            val next = if (!watched) {
                _watchRecords.value.filterNot { it.key == key }
            } else {
                val rec = NuvioWatchRecord(
                    key = key,
                    showKey = showKey,
                    episodeKey = effectiveEpKey,
                    watchedMs = 1L,
                    durationMs = 1L,
                    status = NuvioWatchStatus.WATCHED,
                    updatedAtMs = System.currentTimeMillis(),
                )
                (listOf(rec) + _watchRecords.value.filterNot { it.key == key }).take(MAX_WATCH_LOG)
            }
            _watchRecords.value = next
            writeWatchRecords(next)
        }
    }

    fun watchStatusFor(showTitle: String, epKey: String): NuvioWatchStatus {
        ensureLoaded()
        val showKey = NuvioShowIdentity.normalizeTitle(showTitle)
        if (showKey.isEmpty()) return NuvioWatchStatus.UNWATCHED
        val key = "$showKey|${epKey.ifEmpty { showKey }}"
        return _watchRecords.value.firstOrNull { it.key == key }?.status ?: NuvioWatchStatus.UNWATCHED
    }

    fun toggleReminder(channel: NuvioChannel, programme: NuvioProgramme): Boolean {
        ensureLoaded()
        val key = "${channel.id}|${programme.startMs}"
        synchronized(lock) {
            val exists = _reminders.value.any { it.key == key }
            val next = if (exists) {
                _reminders.value.filterNot { it.key == key }
            } else {
                val rem = NuvioReminder(
                    key = key,
                    channelId = channel.id,
                    channelName = channel.displayName,
                    title = programme.title,
                    startMs = programme.startMs,
                    stopMs = programme.stopMs,
                )
                (listOf(rem) + _reminders.value).filter { it.stopMs > System.currentTimeMillis() }
                    .sortedBy { it.startMs }
                    .take(MAX_REMINDERS)
            }
            _reminders.value = next
            writeReminders(next)
            return !exists
        }
    }

    fun isReminded(channelId: Long, startMs: Long): Boolean {
        ensureLoaded()
        return _reminders.value.any { it.channelId == channelId && it.startMs == startMs }
    }

    fun dueReminder(nowMs: Long = System.currentTimeMillis()): NuvioReminder? {
        ensureLoaded()
        if (!_prefs.value.remindersEnabled) return null
        return _reminders.value.firstOrNull { rem ->
            rem.key !in firedReminderKeys && nowMs in (rem.startMs - 180_000L)..(rem.startMs + 60_000L)
        }
    }

    fun dismissReminder(key: String) {
        firedReminderKeys.add(key)
        synchronized(lock) {
            val next = _reminders.value.filterNot { it.key == key || it.stopMs <= System.currentTimeMillis() }
            if (next.size != _reminders.value.size) {
                _reminders.value = next
                writeReminders(next)
            }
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

    private fun readFollowedShows(): List<NuvioFollowedShow> {
        val txt = safeReadText("followed_shows.json") ?: return emptyList()
        return runCatching {
            val arr = JSONArray(txt)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val key = o.optString("k").takeIf { it.isNotBlank() } ?: continue
                    add(NuvioFollowedShow(key, o.optString("t", key), o.optLong("at", 0L), o.optBoolean("auto", false)))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeFollowedShows(list: List<NuvioFollowedShow>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("k", it.showKey).put("t", it.title).put("at", it.addedAtMs).put("auto", it.autoAdded))
        }
        safeWriteText("followed_shows.json", arr.toString())
    }

    private fun readWatchRecords(): List<NuvioWatchRecord> {
        val txt = safeReadText("watch_log.json") ?: return emptyList()
        return runCatching {
            val arr = JSONArray(txt)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val k = o.optString("k").takeIf { it.isNotBlank() } ?: continue
                    val st = runCatching { NuvioWatchStatus.valueOf(o.optString("st")) }
                        .getOrDefault(NuvioWatchStatus.UNWATCHED)
                    add(
                        NuvioWatchRecord(
                            key = k,
                            showKey = o.optString("sk"),
                            episodeKey = o.optString("ek"),
                            watchedMs = o.optLong("wm", 0L),
                            durationMs = o.optLong("dm", 1L),
                            status = st,
                            updatedAtMs = o.optLong("at", 0L),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeWatchRecords(list: List<NuvioWatchRecord>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(
                JSONObject().put("k", r.key).put("sk", r.showKey).put("ek", r.episodeKey)
                    .put("wm", r.watchedMs).put("dm", r.durationMs).put("st", r.status.name)
                    .put("at", r.updatedAtMs),
            )
        }
        safeWriteText("watch_log.json", arr.toString())
    }

    private fun readReminders(): List<NuvioReminder> {
        val txt = safeReadText("reminders.json") ?: return emptyList()
        val now = System.currentTimeMillis()
        return runCatching {
            val arr = JSONArray(txt)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val stopMs = o.optLong("stop", 0L)
                    if (stopMs <= now) continue
                    add(
                        NuvioReminder(
                            key = o.optString("k"),
                            channelId = o.optLong("cid"),
                            channelName = o.optString("cname"),
                            title = o.optString("t"),
                            startMs = o.optLong("start"),
                            stopMs = stopMs,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeReminders(list: List<NuvioReminder>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(
                JSONObject().put("k", r.key).put("cid", r.channelId).put("cname", r.channelName)
                    .put("t", r.title).put("start", r.startMs).put("stop", r.stopMs),
            )
        }
        safeWriteText("reminders.json", arr.toString())
    }

    private fun readHabitEvents(): List<NuvioHabitEvent> {
        val txt = safeReadText("habit_log.json") ?: return emptyList()
        return runCatching {
            val arr = JSONArray(txt)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val sk = o.optString("sk").takeIf { it.isNotBlank() } ?: continue
                    add(
                        NuvioHabitEvent(
                            showKey = sk,
                            title = o.optString("t"),
                            channelId = o.optLong("cid"),
                            dayOfWeek = o.optInt("dow"),
                            minuteOfDay = o.optInt("mod"),
                            watchedAtMs = o.optLong("at"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeHabitEvents(list: List<NuvioHabitEvent>) {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(
                JSONObject().put("sk", e.showKey).put("t", e.title).put("cid", e.channelId)
                    .put("dow", e.dayOfWeek).put("mod", e.minuteOfDay).put("at", e.watchedAtMs),
            )
        }
        safeWriteText("habit_log.json", arr.toString())
    }

    companion object {
        private const val TAG = "ForkNuvioStore"
        private const val SP_PREFS = "nuvio_ui_prefs"
        const val MANUAL_EPG_NONE = "NONE"
        private const val UNAVAILABLE_TTL_MS = 24L * 60 * 60 * 1000L
        private const val MAX_RESUMES = 40
        private const val MAX_MY_LIST = 50
        private const val MAX_RECENTS = 40
        private const val MAX_SEARCH_HISTORY = 12
        private const val MAX_FOLLOWED_SHOWS = 60
        private const val MAX_WATCH_LOG = 200
        private const val MAX_REMINDERS = 40
        private const val MAX_HABIT_EVENTS = 400
    }
}
