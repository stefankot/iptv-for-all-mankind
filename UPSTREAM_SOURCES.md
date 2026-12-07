# UPSTREAM_SOURCES — Nuvio 3 (`pl.iptv.owntv`)

Rejestr pochodzenia bazy oraz modułów przejętych 1:1 / zaadaptowanych z otwartych forków i źródeł zewnętrznych (zgodnie z `AGENTS.md`).

| Moduł / Funkcja | Repozytorium dawcy | Commit SHA / Ref | Licencja | Zakres / Łatki |
|---|---|---|---|---|
| Baza aplikacji | `https://github.com/ahXN00/OwnTV` (`OwnTV` + `OwnTV_Core`) | `61ef7d6` / `3372050` + `3edf94b` | GPL-3.0 | Zero-Touch Upstream (izole w `:ext`, `:ui-nuvio`, SPI `ExtHooks`) |
| Optymalizacje `:ext` | `fijerena`, `ReSeq`, `NuvioTV-Lite`, `Reshaped / NuvioFork`, `NuvioPlusIPTV`, `strix`, `plasma`, `opentv`, `ultra-tv`, `ottplay-android`, `XtreamlyTV`, `clubTivi` | patrz `UPSTREAM_MANIFEST.json` | GPL-3.0 / Apache-2.0 / MIT | Bez zmian wersji schematu Room 57 (`ext_*`) |
| Optymalizacja 1. klatki (`FLAG_ALLOW_NON_IDR_KEYFRAMES`, `allowChunklessPreparation`, bufor podglądu) | `NuvioFork` (`com.nuvio.tv.ui.reshaped.livetv.LiveTvPreview`, `LiveTvTsFlags`) | lokalny `NuvioFork` HEAD | GPL-3.0 | Wpięte w `LivePreviewEngine.kt` bez regresji `LiveBufferTest` |
| Kaskada okładek i normalizacja tytułów (`TvCovers`) | `NuvioFork` (`TvCovers.kt`) | lokalny `NuvioFork` HEAD | GPL-3.0 | Odwrócony priorytet HQ API > EPG, TVDB v4, pre-fetch Coil |
| Design System Niunia i Kategorie EPG (`ForgeCategoryRules`, `NiuniaOrganisms`, `NiuniaRatings`, `NativeBlur`) | `NuvioFork` (`skin/niunia`, `skin/kicia`, `fork/images`) | lokalny `NuvioFork` HEAD | GPL-3.0 | Warstwa organizmów (`NuvioOrganisms.kt`), `NuvioEpgCategories.kt`, OKLab oceny, statyczny CPU blur `480×270` (`NuvioBlurBitmap.kt`) |
| Darmowe kanały TV (KE / `iptv-org` + `broadcasters.m3u` + `ChannelIdentity`) | `_audyt-forkow/nuvio-ke` (`Nuvio-KE`) | `29c70d5653b8fbe3a2b8464686bf3f99c57d149d` | GPL-3.0 | Asset `app/src/main/assets/livetv/broadcasters.m3u`, `KeFreeChannels.kt`, import M3U przez `SourceImporter` |
| Listy publicznych kanałów | `https://github.com/iptv-org/iptv` | `main` (`countries/pl.m3u`, `index.m3u`) | CC0-1.0 / MIT | Integracja w Ustawieniach -> Darmowe kanały |
| Polskie EPG + PICONY (`pl.gz`, `plar.gz`, `pltv.gz`) | `https://epg.ovh/` | publiczny feed | Freeware EPG | Pełna ekstrakcja `<icon>`, `<star-rating>`, `<credits>`, `<country>`, `<rating>`, `<sub-title>` + parser `pltv` w `ext_epg_extra` |
