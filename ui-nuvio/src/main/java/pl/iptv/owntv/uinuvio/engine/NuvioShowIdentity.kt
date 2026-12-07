package pl.iptv.owntv.uinuvio.engine

import androidx.compose.runtime.Immutable
import java.text.Normalizer
import java.util.Locale

enum class NuvioAiringKind { LIVE, ARCHIVE, SOON }

@Immutable
data class NuvioDetailedAiring(
    val channel: NuvioChannel,
    val programme: NuvioProgramme,
    val kind: NuvioAiringKind,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeKey: String = "",
    val tagLabel: String? = null,
)

/**
 * Kanoniczna tozsamosc programu/serialu i odcinka niezalezna od oznaczen „(196)” / „S01E02” w tytule EPG.
 */
object NuvioShowIdentity {
    private const val MAX_ARCHIVE_AIRINGS = 40
    private const val MAX_SOON_AIRINGS = 20

    private val COMBINING = Regex("""\p{Mn}+""")
    private val SEASON_EPISODE = Regex("""\bs\s?(\d{1,2})\s?[ex]\s?(\d{1,3})\b""", RegexOption.IGNORE_CASE)
    private val X_EPISODE = Regex("""\b(\d{1,2})\s*x\s*(\d{1,3})\b""", RegexOption.IGNORE_CASE)
    private val EPISODE_WORD = Regex("""\b(?:odc|odcinek|ep|episode|folge|cz|czesc)\.?\s*(\d{1,4})\b""", RegexOption.IGNORE_CASE)
    private val SEASON_WORD = Regex("""\b(?:sezon|season|seria|staffel)\s*(\d{1,2})\b""", RegexOption.IGNORE_CASE)
    private val BRACKET_NUMBER = Regex("""[(\[]\s*(\d{1,4})\s*[)\]]""")
    private val BRACKET_ANNOTATION = Regex(
        """[(\[]\s*(?:powt\.?|powtorka|powtorzenie|premiera|retransmisja|live|na zywo|rerun|repeat|bis|hd|uhd|4k)\s*[)\]]""",
        RegexOption.IGNORE_CASE,
    )
    private val DISPLAY_SUFFIX = Regex(
        """\s*(?:[\(\[]\s*(?:(?:odc\.?|odcinek|ep\.?|cz\.?|część|czesc|sez\.?|sezon)\s*)?\d+(?:\s*/\s*\d+)?\s*[\)\]]|\bS\d{1,2}\s*[Ex]\s*\d{1,3}\b|(?:[-–,]?\s*(?:odc\.?|odcinek|ep\.?|cz\.?|część|czesc|sez\.?|sezon)\s*\d+(?:\s*/\s*\d+)?))\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val EP_LABEL_SE = Regex("""[Ss]\s*(\d{1,2})\s*[·\s]*[OoEe]\s*(\d{1,3})""")
    private val EP_LABEL_O = Regex("""^[OoEe]\s*(\d{1,4})$""")
    private val XMLTV_NS = Regex("""^(\d*)\s*\.\s*(\d+)""")
    private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")
    private val SPACES = Regex("""\s+""")

    fun normalizeTitle(raw: String): String {
        var text = fold(raw)
        text = SEASON_EPISODE.replace(text, " ")
        text = X_EPISODE.replace(text, " ")
        text = EPISODE_WORD.replace(text, " ")
        text = SEASON_WORD.replace(text, " ")
        text = BRACKET_NUMBER.replace(text, " ")
        text = BRACKET_ANNOTATION.replace(text, " ")
        text = NON_WORD.replace(text, " ")
        return SPACES.replace(text, " ").trim()
    }

    fun showDisplayTitle(raw: String): String {
        var cur = raw.trim()
        repeat(3) {
            val next = DISPLAY_SUFFIX.replace(cur, "").trim().trimEnd('-', ':', ',', '·')
            if (next.isEmpty() || next == cur) return@repeat
            cur = next
        }
        return cur.ifEmpty { raw.trim() }
    }

    fun parseSeasonEpisode(
        title: String,
        episodeLabel: String? = null,
        description: String? = null,
    ): Pair<Int?, Int?> {
        episodeLabel?.trim()?.takeIf { it.isNotEmpty() }?.let { lbl ->
            EP_LABEL_SE.find(lbl)?.let {
                return it.groupValues[1].toIntOrNull() to it.groupValues[2].toIntOrNull()
            }
            EP_LABEL_O.find(lbl)?.let {
                return null to it.groupValues[1].toIntOrNull()
            }
            XMLTV_NS.find(lbl)?.let { m ->
                val ep = m.groupValues[2].toIntOrNull()?.plus(1)
                if (ep != null) return m.groupValues[1].toIntOrNull()?.plus(1) to ep
            }
        }
        val foldedTitle = fold(title)
        val foldedDesc = description?.let(::fold).orEmpty()
        for (txt in listOf(foldedTitle, foldedDesc)) {
            SEASON_EPISODE.find(txt)?.let {
                return it.groupValues[1].toIntOrNull() to it.groupValues[2].toIntOrNull()
            }
            X_EPISODE.find(txt)?.let {
                return it.groupValues[1].toIntOrNull() to it.groupValues[2].toIntOrNull()
            }
        }
        val season = SEASON_WORD.find(foldedTitle)?.groupValues?.get(1)?.toIntOrNull()
        val ep = EPISODE_WORD.find(foldedTitle)?.groupValues?.get(1)?.toIntOrNull()
            ?: BRACKET_NUMBER.find(foldedTitle)?.groupValues?.get(1)?.toIntOrNull()
            ?: EPISODE_WORD.find(foldedDesc)?.groupValues?.get(1)?.toIntOrNull()
        return if (ep != null) season to ep else null to null
    }

    fun episodeMarker(title: String, description: String?, episodeLabel: String? = null): String? {
        val (s, e) = parseSeasonEpisode(title, episodeLabel, description)
        if (e == null) return null
        return if (s != null) "s%02de%02d".format(Locale.ROOT, s, e) else "e%02d".format(Locale.ROOT, e)
    }

    fun fingerprint(description: String?): String {
        val text = description?.let(::fold)?.let { NON_WORD.replace(it, "") }.orEmpty()
        if (text.length < 12) return ""
        var hash = -0x340d631b7bdddcdbL
        for (ch in text.take(200)) {
            hash = hash xor ch.code.toLong()
            hash *= 0x100000001b3L
        }
        return java.lang.Long.toHexString(hash)
    }

    fun episodeKey(title: String, description: String?, episodeLabel: String? = null): String {
        episodeMarker(title, description, episodeLabel)?.let { return it }
        val fp = fingerprint(description)
        return if (fp.isEmpty()) "" else "d:$fp"
    }

    fun dedupeAndOrderAirings(
        raw: List<Pair<NuvioChannel, NuvioProgramme>>,
        nowMs: Long,
        isPlayableArchive: (NuvioChannel, NuvioProgramme) -> Boolean,
    ): List<NuvioDetailedAiring> {
        if (raw.isEmpty()) return emptyList()
        val groups = LinkedHashMap<String, MutableList<Pair<NuvioChannel, NuvioProgramme>>>()
        for ((ch, p) in raw) {
            val key = NuvioChannelNames.sameChannelKey(ch.name) + "|" + p.startMs
            groups.getOrPut(key) { ArrayList(2) }.add(ch to p)
        }
        val live = ArrayList<NuvioDetailedAiring>()
        val archive = ArrayList<NuvioDetailedAiring>()
        val soonRaw = ArrayList<NuvioDetailedAiring>()
        val pastMarkers = HashSet<String>()

        for (group in groups.values) {
            val first = group.first()
            val prog = group.maxByOrNull { it.second.description?.length ?: 0 }?.second ?: first.second
            val (s, e) = parseSeasonEpisode(prog.title, prog.episodeLabel, prog.description)
            val epKey = episodeKey(prog.title, prog.description, prog.episodeLabel)
            when {
                prog.startMs > nowMs -> {
                    val chosen = group.minByOrNull { if (it.first.catchup) 0 else 1 }?.first ?: first.first
                    soonRaw.add(NuvioDetailedAiring(chosen, prog, NuvioAiringKind.SOON, s, e, epKey))
                }
                prog.stopMs > nowMs -> {
                    val chosen = group.minByOrNull { if (it.first.catchup) 0 else 1 }?.first ?: first.first
                    live.add(NuvioDetailedAiring(chosen, prog, NuvioAiringKind.LIVE, s, e, epKey))
                    if (epKey.isNotEmpty()) pastMarkers.add(epKey)
                }
                else -> {
                    val chosen = group.firstOrNull { isPlayableArchive(it.first, prog) }?.first ?: continue
                    archive.add(NuvioDetailedAiring(chosen, prog, NuvioAiringKind.ARCHIVE, s, e, epKey))
                    if (epKey.isNotEmpty()) pastMarkers.add(epKey)
                }
            }
        }

        val archiveOrdered = archive.sortedByDescending { it.programme.startMs }.take(MAX_ARCHIVE_AIRINGS)
        val soonOrdered = soonRaw.sortedBy { it.programme.startMs }.take(MAX_SOON_AIRINGS).map { item ->
            val tag = when {
                item.episodeKey.isNotEmpty() && item.episodeKey in pastMarkers -> "Powtórka"
                item.episode != null -> "Nowy odcinek"
                item.programme.startMs - nowMs < 2L * 3_600_000L -> "Wkrótce"
                else -> null
            }
            item.copy(tagLabel = tag)
        }
        return live.sortedBy { it.channel.displayName } + archiveOrdered + soonOrdered
    }

    /**
     * Scala trafienia wyszukiwarki po kanonicznej tożsamości tytułu (`normalizeTitle`):
     * każdy program występuje raz z najwyższym dostępnym statusem: LIVE > ARCHIVE > SOON
     * (usuwa duplikaty i naprawia przypadek dostępnego w archiwum tytułu pokazanego tylko jako „Wkrótce”).
     */
    fun mergeSearchResults(
        raw: List<Pair<NuvioChannel, NuvioProgramme>>,
        nowMs: Long,
        isPlayableArchive: (NuvioChannel, NuvioProgramme) -> Boolean,
    ): List<NuvioDetailedAiring> {
        if (raw.isEmpty()) return emptyList()
        val byShow = LinkedHashMap<String, MutableList<Pair<NuvioChannel, NuvioProgramme>>>()
        for (pair in raw) {
            val key = normalizeTitle(pair.second.title).ifEmpty { pair.second.title.lowercase(Locale.ROOT) }
            byShow.getOrPut(key) { ArrayList(4) }.add(pair)
        }
        val merged = ArrayList<NuvioDetailedAiring>(byShow.size)
        for (group in byShow.values) {
            val best = dedupeAndOrderAirings(group, nowMs, isPlayableArchive).firstOrNull() ?: continue
            merged.add(best)
        }
        return merged.sortedWith(
            compareBy<NuvioDetailedAiring>(
                {
                    when (it.kind) {
                        NuvioAiringKind.LIVE -> 0
                        NuvioAiringKind.ARCHIVE -> 1
                        NuvioAiringKind.SOON -> 2
                    }
                },
                { if (it.kind == NuvioAiringKind.ARCHIVE) -it.programme.startMs else it.programme.startMs },
            ),
        )
    }

    private fun fold(text: String): String {
        val lower = text.lowercase(Locale.ROOT)
            .replace('ł', 'l')
            .replace('ø', 'o')
            .replace('đ', 'd')
            .replace('ß', 's')
        return COMBINING.replace(Normalizer.normalize(lower, Normalizer.Form.NFD), "")
    }
}
