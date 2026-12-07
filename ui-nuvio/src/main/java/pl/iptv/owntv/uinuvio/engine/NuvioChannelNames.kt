package pl.iptv.owntv.uinuvio.engine

import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Czyszczenie nazw kanalow z dopiskow dostawcy, kraju i jakosci oraz punktacja wariantow (4K > FHD > HD > SD).
 * Zmienia wylacznie etykiete wyswietlana (`displayName`), zachowujac surowe `name` dla dopasowan EPG.
 */
object NuvioChannelNames {
    private const val MEMO_MAX = 20_000
    private val memo = ConcurrentHashMap<String, String>()
    private val keyMemo = ConcurrentHashMap<String, String>()

    private const val PACK = "VIP|RAW|4K|8K|UHD|FHD|HD|HEVC|SD|PPV|HDR|50FPS"
    private val PROVIDER_BEFORE_COUNTRY = Regex(
        """^\s*[\p{L}\p{N}+._\-\s]{2,28}?[:|·•\-–]\s*(?=(?:\|\s*[A-Za-z]{2,3}\s*\||\[\s*[A-Za-z]{2,3}\s*]|\(\s*[A-Za-z]{2,3}\s*\)|[A-Za-z]{2,3}(?:[\s\-–]+(?:$PACK))?\s*[:|\-–]))""",
        RegexOption.IGNORE_CASE,
    )
    private val KNOWN_PROVIDER_HEAD = Regex(
        """^\s*(?:(?:DINO|DREAM|STRONG|TREX|CLOUD|FLIXNEST|PLUS|GOLD|MEGA|ULTRA|VIP|PL|UK|US|DE|FR|EU|INT)(?:[\s\-–]+(?:IPTV|4K|8K|UHD|FHD|HD|VIP|RAW|PRO|PLUS|TV|PL))*\s*[:|·•]+\s*)""",
        RegexOption.IGNORE_CASE,
    )
    private val COUNTRY_HEAD = Regex(
        """^\s*(?:\|\s*[A-Za-z]{2,3}(?:[\s\-–]+(?:$PACK))?\s*\||\[\s*[A-Za-z]{2,3}(?:[\s\-–]+(?:$PACK))?\s*]|\(\s*[A-Za-z]{2,3}\s*\)|(?:[A-Za-z]{2}|VIP|RAW|4K|8K|UHD|FHD|HD|HEVC|SD|EU|INT)(?:[\s\-–]+(?:$PACK))?\s*[:|]|(?:PL|UK|US|DE|FR|ES|IT|NL|BE|RU|UA|IN|CA|AU|TR|CZ|SK|EU|INT)(?:[\s\-–]+(?:$PACK))?\s*[-–]\s)\s*""",
        RegexOption.IGNORE_CASE,
    )
    private val INLINE_BRACKET_TAG = Regex(
        """\s*[\(\[]\s*(?:4K|8K|UHD|F?HD|FULL\s*HD|SD|HQ|LQ|HDR(?:10)?|HEVC|H\.?26[45]|RAW|VIP|BACKUP|BK|PL|UK|US|DE|FR|EU|50FPS|60FPS|25FPS|ᴴᴰ|ᶠᴴᴰ|ᵁᴴᴰ|⁴ᴷ|ˢᴰ|ᴿᴬᵂ)\s*[\)\]]""",
        RegexOption.IGNORE_CASE,
    )
    private val QUALITY_TAIL = Regex(
        """\s*[\(\[]?\s*(?<![\p{L}\p{N}])(?:FULL\s*HD|F?HD|UHD|SD|HQ|LQ|4K|8K|HDR(?:10)?|HEVC|H\.?26[45]|\d{3,4}\s*[pi](?:\s*\d{2,3}\s*fps)?|\d{2,3}\s*fps|RAW|VIP|BACKUP|BK|MULTI|AUTO|ᴴᴰ|ᶠᴴᴰ|ᵁᴴᴰ|⁴ᴷ|ˢᴰ|ᴿᴬᵂ)\s*[\)\]]?(?:\s*[•★⭐◉])*\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val COUNTRY_TAIL = Regex("""\s*(?:[\(\[]\s*[A-Za-z]{2,3}\s*[\)\]]|[|:]\s*[A-Za-z]{2,3}|[•★⭐◉]+)\s*$""")
    private val TRIM_CHARS = charArrayOf(' ', '|', ':', '-', '–', '·', '•', '_', '/', ',', '.', '★', '⭐', '◉')
    private val MULTI_SPACE = Regex("""\s{2,}""")
    private val COMBINING = Regex("""\p{Mn}+""")
    private val NON_ALNUM = Regex("""[^\p{L}\p{N}]+""")

    private val SCORE_4K_RX = Regex("""\b(?:4K|8K|UHD|2160P?)\b|⁴ᴷ""", RegexOption.IGNORE_CASE)
    private val SCORE_FHD_RX = Regex("""\b(?:FHD|FULL\s*HD|1080P?|RAW)\b|ᶠᴴᴰ""", RegexOption.IGNORE_CASE)
    private val SCORE_HD_RX = Regex("""\b(?:HD|720P?)\b|ᴴᴰ""", RegexOption.IGNORE_CASE)
    private val SCORE_SD_RX = Regex("""\b(?:SD|LQ|LOW)\b|ˢᴰ""", RegexOption.IGNORE_CASE)
    private val SCORE_HEVC_RX = Regex("""\b(?:HEVC|H\.?265)\b""", RegexOption.IGNORE_CASE)
    private val SCORE_FPS_RX = Regex("""\b(?:50|60)\s*FPS\b""", RegexOption.IGNORE_CASE)
    private val SCORE_HDR_RX = Regex("""\bHDR(?:10)?\b""", RegexOption.IGNORE_CASE)
    private val SCORE_BACKUP_RX = Regex("""\b(?:BACKUP|BK|LOW)\b""", RegexOption.IGNORE_CASE)

    fun shown(name: String, enabled: Boolean = true): String {
        if (!enabled) return name.trim()
        memo[name]?.let { return it }
        val out = clean(name)
        if (memo.size > MEMO_MAX) memo.clear()
        memo[name] = out
        return out
    }

    /** Usuwa prefiksy dostawcy („DINO IPTV:”, „Dream 4K ·”) oraz tagi kraju/pakietu („|PL|”, „Pl-vip|”). */
    fun stripProviderPrefix(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return ""
        repeat(4) {
            val prev = s
            s = s.replace(PROVIDER_BEFORE_COUNTRY, "")
            s = s.replace(KNOWN_PROVIDER_HEAD, "")
            s = s.replace(COUNTRY_HEAD, "")
            s = s.trimStart(*TRIM_CHARS)
            if (s == prev || s.isEmpty()) return@repeat
        }
        return s.ifEmpty { raw.trim() }
    }

    /**
     * Punktacja jakosci kanalu dla wyboru najlepszego wariantu: 4K > FHD > HD > bez dopisku > SD.
     * Prefiks dostawcy (np. „Dream 4K”) jest usuwany przed ocena, aby nie zawyzal wyniku wersji SD/HD.
     */
    fun qualityScore(
        rawName: String,
        catchup: Boolean = false,
        catchupDays: Int = 0,
        streamUrl: String = "",
    ): Int {
        val core = stripProviderPrefix(rawName)
        var score = when {
            SCORE_4K_RX.containsMatchIn(core) -> 4000
            SCORE_FHD_RX.containsMatchIn(core) -> 3000
            SCORE_HD_RX.containsMatchIn(core) -> 2000
            SCORE_SD_RX.containsMatchIn(core) -> 1000
            else -> 1500
        }
        if (SCORE_HEVC_RX.containsMatchIn(core)) score += 25
        if (SCORE_FPS_RX.containsMatchIn(core)) score += 30
        if (SCORE_HDR_RX.containsMatchIn(core)) score += 10
        if (SCORE_BACKUP_RX.containsMatchIn(core)) score -= 500
        if (catchup || catchupDays > 0) score += 40
        if (streamUrl.contains("hls.gd", ignoreCase = true) || streamUrl.contains("/hlsgd/", ignoreCase = true)) {
            score += 60
        }
        return score
    }

    internal fun clean(name: String): String {
        var s = stripProviderPrefix(name)
        if (s.isEmpty()) return ""
        s = INLINE_BRACKET_TAG.replace(s, " ")
        repeat(6) {
            val t = s.trimEnd(*TRIM_CHARS)
            val m = QUALITY_TAIL.find(t) ?: COUNTRY_TAIL.find(t) ?: return@repeat
            val cut = t.substring(0, m.range.first).trimEnd(*TRIM_CHARS)
            if (cut.isEmpty()) return@repeat
            s = cut
        }
        s = s.trim(*TRIM_CHARS).replace(MULTI_SPACE, " ")
        s = normalCase(s)
        return s.ifEmpty { name.trim() }
    }

    internal fun normalCase(s: String): String {
        val letters = s.filter { it.isLetter() }
        if (letters.length < 4 || letters.any { it.isLowerCase() }) return s
        val words = s.split(' ')
        if (words.count { w -> w.any { it.isLetter() } } <= 1 && letters.length <= 4) return s
        return words.joinToString(" ") { w ->
            val l = w.count { it.isLetter() }
            if (l <= 3 || (l == 4 && words.count { it.any { c -> c.isLetter() } } <= 1) ||
                w.any { it.isDigit() } || w.none { it.lowercaseChar() in "aeiouyąęó" }
            ) {
                w
            } else {
                w.lowercase(Locale.getDefault()).replaceFirstChar { it.titlecase(Locale.getDefault()) }
            }
        }
    }

    /** Kanoniczny klucz kanalu do deduplikacji kopii („DINO IPTV: |PL| TVN HD” == „Dream 4K · |PL| TVN 4K”). */
    fun sameChannelKey(name: String): String {
        keyMemo[name]?.let { return it }
        val cleaned = clean(name)
            .replace('ł', 'l').replace('Ł', 'l')
        val folded = COMBINING.replace(Normalizer.normalize(cleaned, Normalizer.Form.NFD), "")
            .lowercase(Locale.ROOT)
        val out = NON_ALNUM.replace(folded, " ").trim()
        if (keyMemo.size > MEMO_MAX) keyMemo.clear()
        keyMemo[name] = out
        return out
    }
}

object NuvioCountryDetector {
    private val ISO_SET = Locale.getISOCountries().toHashSet() + setOf("UK")
    private val HEAD_TAG = Regex("""(?:^|[\s|:·•\[(\-])([A-Z]{2})(?:[\s|:·•\])\-]|$)""")
    private val TAG_BOUNDARY = Regex("""(^|[\s|:\-\[\(])([A-Z]{2})([\s|:\-\]\)]|$)""")

    fun canonicalCode(code: String): String {
        val up = code.trim().uppercase(Locale.ROOT)
        return if (up == "UK") "GB" else up
    }

    fun detect(channelName: String, categoryName: String? = null): String? {
        val cat = categoryName.orEmpty().uppercase(Locale.ROOT)
        when {
            cat.contains("POLAND") || cat.contains("POLSK") -> return "PL"
            cat.contains("UNITED KINGDOM") || cat.contains("UK ") || cat.contains("|UK|") || cat.contains("BRIT") -> return "UK"
            cat.contains("USA") || cat.contains("|US|") -> return "US"
            cat.contains("GERMAN") || cat.contains("DEUTSCH") || cat.contains("|DE|") -> return "DE"
            cat.contains("FRANC") || cat.contains("|FR|") -> return "FR"
        }
        val combined = "$cat ${channelName.uppercase(Locale.ROOT)}"
        HEAD_TAG.findAll(combined).forEach { m ->
            val code = m.groupValues[1]
            if (code in ISO_SET) return if (code == "GB") "UK" else code
        }
        return null
    }

    fun matchesCategoryName(categoryName: String, countryCode: String): Boolean {
        val rawCode = countryCode.trim().uppercase(Locale.ROOT)
        if (rawCode == "ALL" || rawCode.isEmpty()) return true
        val canon = canonicalCode(rawCode)
        val u = categoryName.trim().uppercase(Locale.ROOT)
        if (when (canon) {
                "PL" -> u.contains("POLAND") || u.contains("POLSK")
                "GB" -> u.contains("UNITED KINGDOM") || u.contains("BRIT") || u.contains("UK")
                "US" -> u.contains("USA") || u.contains("UNITED STATES")
                "DE" -> u.contains("GERMAN") || u.contains("DEUTSCH") || u.contains("NIEMC")
                "FR" -> u.contains("FRANC")
                else -> {
                    val enName = Locale("", canon).getDisplayCountry(Locale.ENGLISH).uppercase(Locale.ROOT)
                    val plName = Locale("", canon).getDisplayCountry(Locale("pl")).uppercase(Locale.ROOT)
                    (enName.length >= 3 && u.contains(enName)) || (plName.length >= 3 && u.contains(plName))
                }
            }
        ) {
            return true
        }
        TAG_BOUNDARY.findAll(u).forEach { m ->
            val found = canonicalCode(m.groupValues[2])
            if (found == canon) return true
        }
        return false
    }
}
