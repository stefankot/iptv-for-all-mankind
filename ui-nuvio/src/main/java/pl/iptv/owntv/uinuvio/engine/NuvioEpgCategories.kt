package pl.iptv.owntv.uinuvio.engine

import java.text.Normalizer
import java.util.Locale

/**
 * Klasyfikacja programów i kanałów na polskie kategorie EPG na podstawie `<category>`
 * przewodnika (adaptacja reguł `ForgeCategoryRules.kt` / `NuvioFork` pod Zero-Touch).
 */
enum class NuvioEpgCategory(
    val id: String,
    val filterId: Long,
    val labelPl: String,
) {
    INFORMACJE("informacje", -101L, "Informacje"),
    FILMY("filmy", -102L, "Filmy"),
    SERIALE("seriale", -103L, "Seriale"),
    SPORT("sport", -104L, "Sport"),
    DOKUMENT("dokument", -105L, "Dokument i nauka"),
    ROZRYWKA("rozrywka", -106L, "Rozrywka"),
    DZIECI("dzieci", -107L, "Dla dzieci"),
    MUZYKA("muzyka", -108L, "Muzyka"),
    STYL("styl", -109L, "Styl życia"),
    EDUKACJA("edukacja", -110L, "Edukacja"),
    REGIONALNE("regionalne", -111L, "Regionalne"),
    ;

    companion object {
        fun fromFilterId(filterId: Long): NuvioEpgCategory? =
            entries.firstOrNull { it.filterId == filterId }
    }
}

object NuvioEpgCategories {
    private val diacriticsRegex = Regex("\\p{Mn}+")
    private val whitespaceRegex = Regex("\\s+")

    private val movieRx = Regex(
        "^(?!.*serial)(?=.*(film|komedi|dramat|thriller|horror|western|kryminal|sensac|melodramat|przygod|fantasy|akcja|familijn|comedy|drama\\b|movie|kino|biograf|\\bsf\\b|sci-fi|animac|anime\\s*film))",
    )
    private val seriesRx = Regex(
        "serial|series|telenowel|anthology|sitcom|serie\\b|seriale|odcinek|sezon|soap",
    )
    private val sportRx = Regex(
        "sport|football|basketball|\\bnba\\b|ncaa|hockey|\\bnhl\\b|hokej|boxing|boks|tennis|tenis|rugby|golf|\\bpga\\b|motorsport|wyscig|racing|futsal|baseball|pilk|koszyk|siatk|zuzel|narciar|kolarstw|lekkoatlet|lyzwiar|gimnastyk|triathlon|swimming|olimpi|\\bmma\\b|combat|wrestling|dakar|formul|grand prix|league|\\bliga|championship|\\bcup\\b|puchar|soccer|snooker|biathlon|skoki",
    )
    private val infoRx = Regex(
        "informac|news|wiadomo|publicys|felieton|dziennik|serwis|wywiad|reportaz|reporter|interwencyjn|biznes|ekonom|fakty|wydarzenia|panorama|teleexpress|pogoda|debat|sejm",
    )
    private val docRx = Regex(
        "dokument|documentar|popularnonauk|przyrodnicz|historycz|naukow|nature|krajoznaw|heritage|medyczn|ekolog|doku-|docu|nat\\s*geo|discovery|animal|planet",
    )
    private val kidsRx = Regex(
        "^(?!.*dla doroslych)(?=.*(dzieci|animowan|kids|bajk|cartoon|anime|junior|mini))",
    )
    private val entertainmentRx = Regex(
        "rozrywk|teleturniej|talk|show|kabaret|reality|widowisko|estradow|variety|quiz|studyjne|kulturaln",
    )
    private val musicRx = Regex(
        "muzy|music|koncert|concert|opera|musical|classical|club and dance|radio|eska|polo|4fun|mtv|stars tv",
    )
    private val styleRx = Regex(
        "kulinar|turystycz|podroz|motoryz|\\bmod[ay]\\b|poradnik|ogrodnicz|wedkarsk|rolnicz|komputerow|lifestyle|zdrow|kuchnia|domo|hgtv|uroda|travel",
    )
    private val eduRx = Regex(
        "edukac|kurs|religij|lekcj|jezyk|wiedzy|kosciol|szkol|nauka",
    )
    private val regionalRx = Regex(
        "regional|tvp\\s*3|lokaln|polonia|belsat|wilno",
    )

    private val channelSportRx = Regex(
        "sport|eurosport|eleven|dazn|ufc|\\bmma\\b|ksw|fight|espn|\\bnba\\b|\\bnhl\\b|polsat sport|canal\\+ sport|tvp sport",
    )
    private val channelInfoRx = Regex(
        "news|info|tvn ?24|tvp info|polsat news|wydarzenia|republika|euronews|cnn|bbc news|bbc world|biznes",
    )
    private val channelFilmRx = Regex(
        "film|kino|cinema|hbo|cinemax|canal\\+ (film|premium|1)|stopklatka|ale kino|paramount|amc|warner|filmax|tvn fabula",
    )
    private val channelSeriesRx = Regex(
        "seriale|serial|axn|\\bfx\\b|13 ulica|comedy central|comedy|bbc first|romance|fox|epic drama|sci fi",
    )
    private val channelDocRx = Regex(
        "discovery|nat ?geo|national geo|history|historia|viasat|planete|animal|bbc earth|fokus|tlc|id\\b|dtx|crime",
    )
    private val channelKidsRx = Regex(
        "kids|mini|junior|cartoon|nick|disney|boomerang|baby|jimjam|teletoon|cbeebies|tvp abc|polsat rodzina",
    )
    private val channelMusicRx = Regex(
        "music|muzyk|mtv|vevo|eska|polo tv|4fun|nuta|vox|stars\\.?tv|kino polska muzyka|disco",
    )
    private val channelStyleRx = Regex(
        "kuchnia|food|hgtv|domo|style|cafe|tvn turbo|motowizja|travel|lifetime|kobieta",
    )

    private val cyclicNewsTitlesRx = Regex(
        "\\b(fakty|wiadomosci|wydarzenia|teleexpress|panorama|19\\.30|dzisiaj|kropka nad i|szklo kontaktowe|kawa na lawe|fakty po faktach|fakty po poludniu|dzien dobry|pytanie na sniadanie|halo tu polsat|serwis informacyjny|informacje dnia|biznes dla ludzi|pogoda|telewizyjny kurier|raport|express)\\b",
    )

    private val movieTitleHintRx = Regex(
        "^(film\\b|premiera filmowa|kino\\b|seans\\b)",
    )
    private val nonMovieSeriesHintRx = Regex(
        "(odcinek|odc\\.?\\s*\\d|\\bs\\d{1,2}e\\d{1,2}\\b|\\bep\\.?\\s*\\d|serial|telenowela|sitcom)",
    )

    fun norm(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val lower = raw.lowercase(Locale.ROOT).replace('ł', 'l').replace('Ł', 'l')
        val decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD)
        return diacriticsRegex.replace(decomposed, "").replace(whitespaceRegex, " ").trim()
    }

    /** Klasyfikuje surowy tekst kategorii z EPG (`<category>`) na polską kategorię `NuvioEpgCategory`. */
    fun classifyProgrammeCategory(rawCategory: String?, title: String? = null): NuvioEpgCategory? {
        val c = norm(rawCategory)
        if (c.isNotEmpty()) {
            return when {
                sportRx.containsMatchIn(c) -> NuvioEpgCategory.SPORT
                kidsRx.containsMatchIn(c) -> NuvioEpgCategory.DZIECI
                infoRx.containsMatchIn(c) -> NuvioEpgCategory.INFORMACJE
                seriesRx.containsMatchIn(c) -> NuvioEpgCategory.SERIALE
                docRx.containsMatchIn(c) -> NuvioEpgCategory.DOKUMENT
                movieRx.containsMatchIn(c) -> NuvioEpgCategory.FILMY
                entertainmentRx.containsMatchIn(c) -> NuvioEpgCategory.ROZRYWKA
                musicRx.containsMatchIn(c) -> NuvioEpgCategory.MUZYKA
                styleRx.containsMatchIn(c) -> NuvioEpgCategory.STYL
                eduRx.containsMatchIn(c) -> NuvioEpgCategory.EDUKACJA
                regionalRx.containsMatchIn(c) -> NuvioEpgCategory.REGIONALNE
                else -> null
            }
        }
        val t = norm(title)
        if (t.isNotEmpty() && cyclicNewsTitlesRx.containsMatchIn(t)) {
            return NuvioEpgCategory.INFORMACJE
        }
        return null
    }

    /** Klasyfikacja kanału (gdy brak kategorii EPG lub przy uzupełnianiu listy kanałów dla kategorii). */
    fun classifyChannelName(channelName: String, rawChannelGroup: String? = null): NuvioEpgCategory? {
        val text = norm("$channelName ${rawChannelGroup.orEmpty()}")
        if (text.isEmpty()) return null
        return when {
            channelSportRx.containsMatchIn(text) -> NuvioEpgCategory.SPORT
            channelKidsRx.containsMatchIn(text) -> NuvioEpgCategory.DZIECI
            channelInfoRx.containsMatchIn(text) -> NuvioEpgCategory.INFORMACJE
            channelSeriesRx.containsMatchIn(text) -> NuvioEpgCategory.SERIALE
            channelDocRx.containsMatchIn(text) -> NuvioEpgCategory.DOKUMENT
            channelFilmRx.containsMatchIn(text) -> NuvioEpgCategory.FILMY
            channelMusicRx.containsMatchIn(text) -> NuvioEpgCategory.MUZYKA
            channelStyleRx.containsMatchIn(text) -> NuvioEpgCategory.STYL
            regionalRx.containsMatchIn(text) -> NuvioEpgCategory.REGIONALNE
            else -> null
        }
    }

    /**
     * Wykrywa filmy (pełnometrażowe / fabularne), aby NIGDY nie dostawały numeru odcinka (B8).
     * Jeśli kategoria jednoznacznie mówi Film (a nie Serial), traktujemy jako film nawet gdy
     * parser XMLTV wyciągnął np. numer części/roku jako `episode-num`.
     */
    fun isMovie(title: String, category: String?, description: String? = null): Boolean {
        val c = norm(category)
        val t = norm(title)
        val d = norm(description)
        if (c.isNotEmpty() && seriesRx.containsMatchIn(c)) return false
        if (c.isNotEmpty() && movieRx.containsMatchIn(c) && !nonMovieSeriesHintRx.containsMatchIn("$t $d")) {
            return true
        }
        if (movieTitleHintRx.containsMatchIn(t) && !nonMovieSeriesHintRx.containsMatchIn(t)) {
            return true
        }
        if (d.contains("film fabularny") || d.contains("feature film") || d.contains("komedia romantyczna") ||
            d.contains("thriller") || d.contains("dramat obyczajowy")
        ) {
            if (!seriesRx.containsMatchIn("$c $t $d")) return true
        }
        return false
    }

    fun isSeries(title: String, category: String?, episodeLabel: String? = null): Boolean {
        if (isMovie(title, category)) return false
        val c = norm(category)
        val t = norm(title)
        if (seriesRx.containsMatchIn(c) || nonMovieSeriesHintRx.containsMatchIn(t)) return true
        return !episodeLabel.isNullOrBlank()
    }

    /** Wykrywa programy informacyjne / cykliczne (gdzie każde kolejne wydanie traktujemy jak nowy odcinek). */
    fun isCyclicNews(title: String, category: String?): Boolean {
        if (isMovie(title, category)) return false
        val t = norm(title)
        val c = norm(category)
        if (cyclicNewsTitlesRx.containsMatchIn(t)) return true
        return infoRx.containsMatchIn(c)
    }
}
