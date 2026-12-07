package pl.iptv.owntv.uinuvio.engine

import android.content.Context
import androidx.annotation.StringRes
import pl.iptv.owntv.uinuvio.R
import java.io.File
import java.text.Normalizer
import java.util.Locale

/**
 * Integracja darmowych kanalow z forka `nuvio-ke` (`iptv-org` + wbudowana lista `broadcasters.m3u`)
 * oraz pelnych polskich feedow `epg.ovh`.
 *
 * Pochodzenie (GPL-3.0 / CC0-1.0 / MIT — patrz `UPSTREAM_MANIFEST.json` i `UPSTREAM_SOURCES.md`):
 * - `_audyt-forkow/nuvio-ke` SHA `29c70d5653b8fbe3a2b8464686bf3f99c57d149d`:
 *   `assets/livetv/broadcasters.m3u`, `ChannelIdentity` (normalizacja `tvg-id` / kodu kraju `.uk`/`.gb`),
 *   integracja playlist i metadanych `https://iptv-org.github.io/`.
 */
object KeFreeChannels {
    const val PRESET_IPTV_ORG_PL = "iptv_org_pl"
    const val PRESET_IPTV_ORG_WORLD = "iptv_org_world"
    const val PRESET_KE_BROADCASTERS = "ke_broadcasters"

    const val URL_IPTV_ORG_PL = "https://iptv-org.github.io/iptv/countries/pl.m3u"
    const val URL_IPTV_ORG_WORLD = "https://iptv-org.github.io/iptv/index.m3u"
    const val ASSET_KE_BROADCASTERS = "livetv/broadcasters.m3u"

    const val EPG_OVH_PLAR = "plar"
    const val EPG_OVH_PLTV = "pltv"
    const val EPG_OVH_PL = "pl"

    const val URL_EPG_OVH_PLAR = "https://epg.ovh/plar.gz"
    const val URL_EPG_OVH_PLTV = "https://epg.ovh/pltv.gz"
    const val URL_EPG_OVH_PL = "https://epg.ovh/pl.gz"

    const val SYNC_REASON_FREE = "nuvio_free_add"
    const val SYNC_REASON_EPG_OVH = "nuvio_epg_ovh"

    data class FreePreset(
        val id: String,
        @StringRes val labelRes: Int,
        val url: String,
        val defaultName: String,
        val pairedEpgUrl: String,
    ) {
        val pairedEpgName: String
            get() = if (pairedEpgUrl.isBlank()) "" else "$defaultName EPG"
    }

    data class EpgPreset(
        val id: String,
        @StringRes val labelRes: Int,
        val defaultName: String,
        val url: String,
    )

    val presets: List<FreePreset> = listOf(
        FreePreset(
            id = PRESET_IPTV_ORG_PL,
            labelRes = R.string.nuvio_free_pl,
            url = URL_IPTV_ORG_PL,
            defaultName = "iptv-org Polska",
            pairedEpgUrl = URL_EPG_OVH_PLAR,
        ),
        FreePreset(
            id = PRESET_IPTV_ORG_WORLD,
            labelRes = R.string.nuvio_free_world,
            url = URL_IPTV_ORG_WORLD,
            defaultName = "iptv-org World",
            pairedEpgUrl = URL_EPG_OVH_PL,
        ),
        FreePreset(
            id = PRESET_KE_BROADCASTERS,
            labelRes = R.string.nuvio_free_broadcasters,
            url = ASSET_KE_BROADCASTERS,
            defaultName = "KE Broadcasters",
            pairedEpgUrl = "",
        ),
    )

    val epgPresets: List<EpgPreset> = listOf(
        EpgPreset(
            id = EPG_OVH_PLAR,
            labelRes = R.string.nuvio_epg_preset_plar,
            defaultName = "EPG.OVH Archiwum + Obsada (plar.gz)",
            url = URL_EPG_OVH_PLAR,
        ),
        EpgPreset(
            id = EPG_OVH_PLTV,
            labelRes = R.string.nuvio_epg_preset_pltv,
            defaultName = "EPG.OVH Oceny i Kategorie (pltv.gz)",
            url = URL_EPG_OVH_PLTV,
        ),
        EpgPreset(
            id = EPG_OVH_PL,
            labelRes = R.string.nuvio_epg_preset_pl,
            defaultName = "EPG.OVH Polska (pl.gz)",
            url = URL_EPG_OVH_PL,
        ),
    )

    /** Kopiuje wbudowany asset `livetv/broadcasters.m3u` do lokalnego pliku dla `SourceImporter.m3u`. */
    fun materializeBroadcastersPlaylist(context: Context): String {
        val dir = File(context.applicationContext.filesDir, "nuvio_ui").apply { mkdirs() }
        val out = File(dir, "ke_broadcasters.m3u")
        context.assets.open(ASSET_KE_BROADCASTERS).use { input ->
            out.outputStream().use { stream -> input.copyTo(stream) }
        }
        return out.absolutePath
    }

    /** Wyodrebnia kod kraju zgodny z konwencja `iptv-org` (z mapowaniem `gb` -> `uk`). */
    fun countryOfTvgId(raw: String?): String? {
        val clean = raw?.trim()?.substringBefore('@')?.trim()?.lowercase(Locale.ROOT)?.ifEmpty { return null }
            ?: return null
        val dot = clean.lastIndexOf('.')
        if (dot <= 0 || dot >= clean.length - 1) return null
        val tail = clean.substring(dot + 1)
        val alpha = tail.takeWhile { it in 'a'..'z' }
        if (alpha.length != 2) return null
        return if (alpha == "gb") "UK" else alpha.uppercase(Locale.ROOT)
    }

    fun normalizeTvgId(raw: String?): String? =
        raw?.trim()?.substringBefore('@')?.trim()?.lowercase(Locale.ROOT)?.ifEmpty { null }

    fun normalizeChannelKey(raw: String?): String =
        Normalizer.normalize(raw.orEmpty(), Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .replace('ł', 'l')
            .replace(Regex("""[^a-z0-9]+"""), "")
}
