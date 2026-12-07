package pl.iptv.owntv.uinuvio.engine

import androidx.compose.runtime.Immutable

@Immutable
data class NuvioChannel(
    val id: Long,
    val sourceId: Long,
    val categoryId: Long?,
    val name: String,
    val displayName: String,
    val logoUrl: String?,
    val streamUrl: String,
    val epgChannelId: String?,
    val number: Int?,
    val catchup: Boolean,
    val catchupDays: Int,
    val catchupSource: String?,
    val catchupType: String?,
    val categoryName: String? = null,
    val sourceName: String? = null,
) {
    val guideKey: String get() = epgChannelId?.trim()?.lowercase().orEmpty()
}

@Immutable
data class NuvioProgramme(
    val id: Long,
    val sourceId: Long,
    val epgChannelId: String,
    val startMs: Long,
    val stopMs: Long,
    val title: String,
    val description: String? = null,
    val category: String? = null,
    val categories: List<String> = emptyList(),
    val episodeLabel: String? = null,
    val imageUrl: String? = null,
    val hasSubtitles: Boolean = false,
    val hasAudioDescription: Boolean = false,
    val hasSignLanguage: Boolean = false,
    val isSports: Boolean = false,
    val year: Int? = null,
    val ageRating: String? = null,
    val starRating: String? = null,
    val lengthMin: Int? = null,
    val country: String? = null,
    val directors: List<String> = emptyList(),
    val actors: List<String> = emptyList(),
    val subTitle: String? = null,
    val channelIconUrl: String? = null,
) {
    fun isLiveAt(nowMs: Long): Boolean = nowMs in startMs until stopMs
    fun isPastAt(nowMs: Long): Boolean = stopMs <= nowMs
    fun isFutureAt(nowMs: Long): Boolean = startMs > nowMs
    fun progressAt(nowMs: Long): Float =
        if (stopMs <= startMs) 0f else ((nowMs - startMs).toFloat() / (stopMs - startMs)).coerceIn(0f, 1f)
}

@Immutable
data class NuvioCategory(
    val id: Long,
    val sourceId: Long,
    val name: String,
    val channelCount: Int,
)

enum class NuvioTileMark { LIVE, ARCHIVE, NEW, RESUME, SOON, NONE }

@Immutable
data class NuvioTile(
    val channel: NuvioChannel,
    val programme: NuvioProgramme?,
    val mark: NuvioTileMark,
    val progress: Float? = null,
    val series: Boolean = false,
    val extra: String? = null,
    val withChannel: Boolean = true,
    val expiresHours: Int? = null,
    val resolvedImageUrl: String? = null,
) {
    val key: String get() = "${channel.id}|${programme?.startMs ?: 0L}"
}

enum class NuvioPlayState { LIVE, DELAY, ARCHIVE }

@Immutable
data class NuvioAiring(
    val channel: NuvioChannel,
    val programme: NuvioProgramme,
    val isLive: Boolean,
    val isArchive: Boolean,
)

@Immutable
data class VodMatch(
    val id: String,
    val title: String,
    val type: String,
    val season: Int? = null,
    val episode: Int? = null,
)

enum class NuvioStartDestination { GUIDE, RECENTS }

@Immutable
data class NuvioUiPrefsState(
    val nuvioUiEnabled: Boolean = true,
    val startOn: NuvioStartDestination = NuvioStartDestination.GUIDE,
    val previewEnabled: Boolean = true,
    val reducedMotion: Boolean = false,
    val highContrast: Boolean = false,
    val hideSportsScores: Boolean = false,
    val guestMode: Boolean = false,
    val cleanChannelNames: Boolean = true,
    val preferredCountry: String = "PL",
    val onlyPreferredCountry: Boolean = false,
    val autoFollowShows: Boolean = true,
    val remindersEnabled: Boolean = true,
    val liveNoAskInArchive: Boolean = false,
    val hiddenDiscoverRows: Set<String> = emptySet(),
    val adSkipEnabled: Boolean = true,
    val adSkipAuto: Boolean = false,
    val adSkipParallel: Int = 6,
    val adSkipBlackDetect: Boolean = true,
)

@Immutable
data class NuvioResumeEntry(
    val channelId: Long,
    val title: String,
    val startMs: Long,
    val stopMs: Long,
    val positionMs: Long,
    val updatedMs: Long,
    val episodeLabel: String? = null,
    val imageUrl: String? = null,
) {
    val fraction: Float
        get() {
            val dur = (stopMs - startMs).coerceAtLeast(1L)
            return ((positionMs - startMs).toFloat() / dur).coerceIn(0.02f, 0.98f)
        }
    val started: Boolean get() = positionMs - startMs >= 30_000L && fraction < 0.90f
}

@Immutable
data class NuvioMyListEntry(
    val key: String,
    val title: String,
    val channelId: Long,
    val channelName: String,
    val epgChannelId: String?,
    val startMs: Long,
    val stopMs: Long,
    val addedAtMs: Long,
    val episodeLabel: String? = null,
)

@Immutable
data class NuvioRecentEntry(
    val channelId: Long,
    val programmeTitle: String?,
    val startMs: Long?,
    val stopMs: Long?,
    val watchedAtMs: Long,
    val isArchive: Boolean,
)

@Immutable
data class NuvioFollowedShow(
    val showKey: String,
    val title: String,
    val addedAtMs: Long,
    val autoAdded: Boolean = false,
)

enum class NuvioWatchStatus { UNWATCHED, IN_PROGRESS, WATCHED }

@Immutable
data class NuvioWatchRecord(
    val key: String,
    val showKey: String,
    val episodeKey: String,
    val watchedMs: Long,
    val durationMs: Long,
    val status: NuvioWatchStatus,
    val updatedAtMs: Long,
)

@Immutable
data class NuvioReminder(
    val key: String,
    val channelId: Long,
    val channelName: String,
    val title: String,
    val startMs: Long,
    val stopMs: Long,
)

@Immutable
data class NuvioReturnFocus(
    val channelId: Long,
    val programmeStartMs: Long,
    val fromRail: Boolean = false,
    val screenTag: String = "GUIDE",
)

@Immutable
data class NuvioHabitEvent(
    val showKey: String,
    val title: String,
    val channelId: Long,
    val dayOfWeek: Int,
    val minuteOfDay: Int,
    val watchedAtMs: Long,
)

/** Ekstrakcja znacznikow dostepnosci S/AD/SL oraz oczyszczanie HTML/spoilerow sportowych. */
object NuvioProgrammeDecorators {
    private val TAG_SUBS = Regex("""(\[S\]|\(S\)|\bsubtitles\b|\bnapisy\b|\bCC\b)""", RegexOption.IGNORE_CASE)
    private val TAG_AD = Regex("""(\[AD\]|\(AD\)|\baudio ?description\b|\baudiodeskrypcja\b)""", RegexOption.IGNORE_CASE)
    private val TAG_SL = Regex("""(\[SL\]|\(SL\)|\bsign ?language\b|\bmigowy\b|\bPJM\b)""", RegexOption.IGNORE_CASE)
    private val SPORTS_CAT = Regex("""\b(sport|sports|piłka|pilka|football|soccer|tennis|nba|nhl|f1|box|mma|ufc)\b""", RegexOption.IGNORE_CASE)
    private val SCORE_RX = Regex("""\b\d{1,3}\s*[-:]\s*\d{1,3}\b""")
    private val RECORD_WL_RX = Regex("""\b\d{1,3}\s*-\s*\d{1,3}\s*\((W-L|bilans|rekord)\)|\b(?:W-L|bilans)\s*:?\s*\d{1,3}-\d{1,3}\b""", RegexOption.IGNORE_CASE)
    private val SPOILER_WORD_RX = Regex("""\b(wygrał|wygrala|zwycięstwo|zwyciestwo|przegrał|przegrala|remis|pokonał|pokonala|wynik\s*:)\b""", RegexOption.IGNORE_CASE)
    private val HTML_BR_RX = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val HTML_TAG_RX = Regex("""<[^>]+>""")

    fun cleanHtml(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val text = raw
            .replace(HTML_BR_RX, " ")
            .replace(HTML_TAG_RX, "")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("\\\"", "\"")
            .replace("\\'", "'")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return text.ifBlank { null }
    }

    fun hasSubtitles(title: String, desc: String?): Boolean =
        TAG_SUBS.containsMatchIn(title) || (desc != null && TAG_SUBS.containsMatchIn(desc))

    fun hasAudioDescription(title: String, desc: String?): Boolean =
        TAG_AD.containsMatchIn(title) || (desc != null && TAG_AD.containsMatchIn(desc))

    fun hasSignLanguage(title: String, desc: String?): Boolean =
        TAG_SL.containsMatchIn(title) || (desc != null && TAG_SL.containsMatchIn(desc))

    fun isSports(title: String, category: String?, desc: String?): Boolean =
        (category != null && SPORTS_CAT.containsMatchIn(category)) ||
            SPORTS_CAT.containsMatchIn(title) ||
            (desc != null && SPORTS_CAT.containsMatchIn(desc))

    fun maskSportsText(text: String, replacement: String): String {
        var out = SCORE_RX.replace(text, "▪:▪")
        out = RECORD_WL_RX.replace(out, replacement)
        if (SPOILER_WORD_RX.containsMatchIn(out)) {
            out = replacement
        }
        return out
    }
}
