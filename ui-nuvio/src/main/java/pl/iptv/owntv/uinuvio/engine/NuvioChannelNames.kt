package pl.iptv.owntv.uinuvio.engine

import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Czyszczenie nazw kanalow z dopiskow dostawcy, kraju i jakosci oraz wykrywanie kraju.
 * Zmienia wylacznie etykiete wyswietlana (`displayName`), zachowujac surowe `name` dla dopasowan EPG.
 */
object NuvioChannelNames {
    private const val MEMO_MAX = 20_000
    private val memo = ConcurrentHashMap<String, String>()
    private val keyMemo = ConcurrentHashMap<String, String>()

    private const val PACK = "VIP|RAW|4K|8K|UHD|FHD|HD|HEVC|SD|PPV|HDR|50FPS"
    private val PROVIDER = Regex(
        """^\s*[\p{L}\p{N}+._-]{2,24}\s*[:|·•]?\s+(?=[A-Z]{2,3}(?:\s+(?:$PACK))?\s*[:|\]\-–])""",
    )
    private val COUNTRY_HEAD = Regex(
        """^\s*(?:\|\s*[A-Z]{2,3}\s*\||\[\s*[A-Z]{2,3}\s*]|\(\s*[A-Z]{2,3}\s*\)|[A-Z]{2,3}(?:\s+(?:$PACK))?\s*[:|]|[A-Z]{2,3}\s+[-–]\s)\s*""",
    )
    private val QUALITY_TAIL = Regex(
        """\s*[\(\[]?\s*(?<![\p{L}\p{N}])(?:F?HD|UHD|SD|HQ|LQ|4K|8K|HDR(?:10)?|HEVC|H\.?26[45]|\d{3,4}\s*[pi](?:\s*\d{2,3}\s*fps)?|\d{2,3}\s*fps|RAW|VIP|BACKUP|ᴴᴰ|ᶠᴴᴰ|ᵁᴴᴰ|ˢᴰ|ᴿᴬᵂ)\s*[\)\]]?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val COUNTRY_TAIL = Regex("""\s*(?:[\(\[]\s*[A-Z]{2,3}\s*[\)\]]|[|:]\s*[A-Z]{2,3})\s*$""")
    private val TRIM_CHARS = charArrayOf(' ', '|', ':', '-', '–', '·', '•', '_', '/', ',', '.')
    private val MULTI_SPACE = Regex("""\s{2,}""")
    private val COMBINING = Regex("""\p{Mn}+""")
    private val NON_ALNUM = Regex("""[^\p{L}\p{N}]+""")

    fun shown(name: String, enabled: Boolean = true): String {
        if (!enabled) return name.trim()
        memo[name]?.let { return it }
        val out = clean(name)
        if (memo.size > MEMO_MAX) memo.clear()
        memo[name] = out
        return out
    }

    internal fun clean(name: String): String {
        var s = name.trim()
        if (s.isEmpty()) return ""
        s = s.replace(PROVIDER, "")
        s = s.replace(COUNTRY_HEAD, "")
        repeat(5) {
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
        if (words.count { w -> w.any { it.isLetter() } } <= 1) return s
        return words.joinToString(" ") { w ->
            val l = w.count { it.isLetter() }
            if (l <= 3 || w.any { it.isDigit() } || w.none { it.lowercaseChar() in "aeiouyąęó" }) {
                w
            } else {
                w.lowercase(Locale.getDefault()).replaceFirstChar { it.titlecase(Locale.getDefault()) }
            }
        }
    }

    /** Kanoniczny klucz kanalu do deduplikacji kopii („PL: TVN 7 HD” == „Strong8K · TVN 7 FHD”). */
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
    private val SUPPORTED = setOf("PL", "UK", "US", "DE", "FR", "ES", "IT", "NL", "BE", "RU", "UA")
    private val HEAD_TAG = Regex("""(?:^|[\s|:·•\[(\-])([A-Z]{2})(?:[\s|:·•\])\-]|$)""")

    fun detect(channelName: String, categoryName: String? = null): String? {
        val cat = categoryName.orEmpty().uppercase(Locale.ROOT)
        when {
            cat.contains("POLAND") || cat.contains("POLSK") -> return "PL"
            cat.contains("UNITED KINGDOM") || cat.contains("UK ") || cat.contains("|UK|") -> return "UK"
            cat.contains("USA") || cat.contains("|US|") -> return "US"
            cat.contains("GERMAN") || cat.contains("DEUTSCH") || cat.contains("|DE|") -> return "DE"
            cat.contains("FRANC") || cat.contains("|FR|") -> return "FR"
        }
        val combined = "$cat ${channelName.uppercase(Locale.ROOT)}"
        HEAD_TAG.findAll(combined).forEach { m ->
            val code = m.groupValues[1]
            if (code in SUPPORTED) return code
        }
        return null
    }

    fun matchesCategoryName(categoryName: String, countryCode: String): Boolean {
        val u = categoryName.trim().uppercase(Locale.ROOT)
        return when (countryCode.uppercase(Locale.ROOT)) {
            "ALL" -> true
            "PL" -> u.contains("POLAND") || u.contains("POLSK") ||
                Regex("""(^|[\s|:\-\[\(])PL([\s|:\-\]\)]|$)""").containsMatchIn(u)
            "UK" -> u.contains("UNITED KINGDOM") || u.contains("UK") || u.contains("BRIT")
            "US" -> u.contains("USA") || Regex("""(^|[\s|:\-\[\(])US([\s|:\-\]\)]|$)""").containsMatchIn(u)
            "DE" -> u.contains("GERMAN") || u.contains("DEUTSCH") ||
                Regex("""(^|[\s|:\-\[\(])DE([\s|:\-\]\)]|$)""").containsMatchIn(u)
            "FR" -> u.contains("FRANC") ||
                Regex("""(^|[\s|:\-\[\(])FR([\s|:\-\]\)]|$)""").containsMatchIn(u)
            else -> Regex("""(^|[\s|:\-\[\(])${Regex.escape(countryCode.uppercase(Locale.ROOT))}([\s|:\-\]\)]|$)""")
                .containsMatchIn(u)
        }
    }
}
