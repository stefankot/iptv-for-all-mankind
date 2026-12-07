package pl.iptv.owntv.uinuvio.engine

import java.util.Calendar
import kotlin.math.abs

data class NuvioHabitSuggestion(
    val showKey: String,
    val title: String,
    val channelId: Long,
    val score: Double,
    val hits: Int,
)

data class NuvioUpcomingFavorite(
    val channel: NuvioChannel,
    val programme: NuvioProgramme,
    val minutesUntilStart: Int,
)

data class NuvioStartedShowAlert(
    val alertKey: String,
    val channel: NuvioChannel,
    val programme: NuvioProgramme,
    val reason: String,
)

/**
 * Silnik uczenia nawyków czasowych użytkownika (B7):
 * - zapamiętuje porę dnia i dzień tygodnia oglądanych programów,
 * - promuje programy oglądane cyklicznie o bieżącej porze dnia jako #1 w „Ostatnie”,
 * - wykrywa ulubione programy zaczynające się w ciągu 15 minut,
 * - wykrywa nowo rozpoczęte odcinki/wydania programów ulubionych i nawykowych.
 */
object NuvioHabitEngine {
    private const val WINDOW_MINUTES = 45
    private const val UPCOMING_BOOST_MS = 15L * 60_000L
    private const val STARTED_WINDOW_MS = 10L * 60_000L

    fun minuteDistance(a: Int, b: Int): Int {
        val diff = abs(a - b)
        return minOf(diff, 1440 - diff)
    }

    fun dayTimeParts(ms: Long): Pair<Int, Int> {
        val cal = Calendar.getInstance().apply { timeInMillis = ms }
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val mod = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return dow to mod
    }

    private fun isWeekend(dayOfWeek: Int): Boolean =
        dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY

    /**
     * Ocenia programy oglądane w oknie ±45 min od bieżącej pory dnia.
     * Dodatkowa waga za ten sam dzień tygodnia (+0.5) lub tę samą grupę dni roboczy/weekend (+0.25)
     * oraz świeżość zdarzenia. Wymaga min. 2 powtórzeń w oknie czasowym.
     */
    fun scoreForWindow(
        events: List<NuvioHabitEvent>,
        nowMs: Long = System.currentTimeMillis(),
    ): List<NuvioHabitSuggestion> {
        if (events.isEmpty()) return emptyList()
        val (nowDow, nowMin) = dayTimeParts(nowMs)
        val nowWeekend = isWeekend(nowDow)

        val byShow = LinkedHashMap<String, MutableList<Pair<NuvioHabitEvent, Double>>>()
        for (ev in events) {
            if (ev.showKey.isBlank()) continue
            val dist = minuteDistance(ev.minuteOfDay, nowMin)
            if (dist > WINDOW_MINUTES) continue
            val timeWeight = 1.0 - (dist.toDouble() / (WINDOW_MINUTES + 15.0))
            val dowBonus = when {
                ev.dayOfWeek == nowDow -> 0.5
                isWeekend(ev.dayOfWeek) == nowWeekend -> 0.25
                else -> 0.0
            }
            val ageDays = ((nowMs - ev.watchedAtMs).coerceAtLeast(0L) / 86_400_000.0)
            val recency = (1.0 / (1.0 + ageDays / 14.0)).coerceIn(0.25, 1.0)
            val w = (timeWeight + dowBonus) * recency
            byShow.getOrPut(ev.showKey) { ArrayList() }.add(ev to w)
        }

        val out = ArrayList<NuvioHabitSuggestion>(byShow.size)
        for ((showKey, list) in byShow) {
            if (list.size < 2) continue
            val totalScore = list.sumOf { it.second }
            if (totalScore < 1.2) continue
            val latest = list.maxByOrNull { it.first.watchedAtMs }!!.first
            val topChannelId = list
                .groupingBy { it.first.channelId }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key ?: latest.channelId
            out.add(
                NuvioHabitSuggestion(
                    showKey = showKey,
                    title = latest.title,
                    channelId = topChannelId,
                    score = totalScore,
                    hits = list.size,
                ),
            )
        }
        return out.sortedByDescending { it.score }
    }

    /** Wykrywa ulubione programy zaczynające się w ciągu najbliższych 15 minut. */
    fun findUpcomingFavoritesWithin15Min(
        followedShows: List<NuvioFollowedShow>,
        candidateAirings: List<Pair<NuvioChannel, NuvioProgramme>>,
        nowMs: Long = System.currentTimeMillis(),
    ): List<NuvioUpcomingFavorite> {
        if (followedShows.isEmpty() || candidateAirings.isEmpty()) return emptyList()
        val followedKeys = followedShows.mapTo(HashSet()) { it.showKey }
        val seenShows = HashSet<String>()
        val out = ArrayList<NuvioUpcomingFavorite>()
        for ((ch, pr) in candidateAirings.sortedBy { it.second.startMs }) {
            val delta = pr.startMs - nowMs
            if (delta <= 0L || delta > UPCOMING_BOOST_MS) continue
            val sk = NuvioShowIdentity.normalizeTitle(pr.title)
            if (sk.isEmpty() || sk !in followedKeys) continue
            if (!seenShows.add(sk)) continue
            val mins = ((delta + 59_999L) / 60_000L).toInt().coerceIn(1, 15)
            out.add(NuvioUpcomingFavorite(channel = ch, programme = pr, minutesUntilStart = mins))
        }
        return out
    }

    /**
     * Wyszukuje rozpoczęty w ostatnich 10 minutach nowy odcinek / nowe wydanie programu ulubionego
     * lub silnego programu nawykowego (do pokazania sterowalnego D-padem dialogu przełączenia).
     */
    fun findNewlyStartedAlert(
        followedShows: List<NuvioFollowedShow>,
        habits: List<NuvioHabitSuggestion>,
        liveAirings: List<Pair<NuvioChannel, NuvioProgramme>>,
        watchRecords: List<NuvioWatchRecord>,
        nowMs: Long,
        dismissedKeys: Set<String>,
    ): NuvioStartedShowAlert? {
        if (liveAirings.isEmpty()) return null
        val followedKeys = followedShows.mapTo(HashSet()) { it.showKey }
        val habitKeys = habits.mapTo(HashSet()) { it.showKey }
        val watchedByKey = watchRecords.associateBy { it.key }

        for ((ch, pr) in liveAirings) {
            val elapsed = nowMs - pr.startMs
            if (elapsed !in 0L..STARTED_WINDOW_MS) continue
            val sk = NuvioShowIdentity.normalizeTitle(pr.title)
            if (sk.isEmpty()) continue
            val isFollowed = sk in followedKeys
            val isHabit = sk in habitKeys
            if (!isFollowed && !isHabit) continue
            if (NuvioEpgCategories.isMovie(pr.title, pr.category, pr.description)) continue

            val epKey = NuvioShowIdentity.episodeKey(pr.title, pr.description, pr.episodeLabel)
                .ifEmpty { "${sk}_${pr.startMs}" }
            if (watchedByKey["$sk|$epKey"]?.status == NuvioWatchStatus.WATCHED) continue

            val alertKey = "${ch.id}|${pr.startMs}"
            if (alertKey in dismissedKeys) continue

            val reason = when {
                NuvioEpgCategories.isCyclicNews(pr.title, pr.category) -> "Nowe wydanie"
                isFollowed -> "Ulubiony program"
                else -> "Twój stały program"
            }
            return NuvioStartedShowAlert(
                alertKey = alertKey,
                channel = ch,
                programme = pr,
                reason = reason,
            )
        }
        return null
    }
}
