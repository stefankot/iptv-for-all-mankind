# Niunia DS: spis pod rekomendacje UX dla IPTV (stan 07.12.2026)

Skrót: scena 960×540 dp (1 dp = 2 px przy 1080p), tylko ciemny motyw, font Satoshi 500/700, fokus = biel. Skrót ścieżek: DS = `/Users/milajovovich/Desktop/Nuvio 3/nuvio-tv-interface/design-system/`.

## 1. Źródło prawdy, wersja, dokumentacja
- Źródło wartości: `DS/tokens.json` (ref, v2.x), `DS/tokens-tiers.json` (ref → sys → comp), `DS/tokens.css` (generowany `build-tokens.py`; nie edytować ręcznie).
- Implementacja makiety: `DS/bundle/nuvio.js` + `nuvio.css` (React 18, komponenty `window.Nuvio.N*`). Podgląd każdego komponentu: `DS/components/<N*>/README.md` + `preview.html` (bloki „API v2” generuje `build-docs.py`).
- Dokumenty: `README.md` (zasady wizualne, odchylenia od 7.7b), `architecture.md`, `layout.md`, `focus-and-keys.md`, `presets.md` (wszystkie presety), `naming-map.md` (N* ↔ Kotlin), `interaction-audit.md` (stany komponentów), `ux-fixes.md`, `screens-checklist.md`, `CHANGELOG.md`, `WDROZONE.md` (tag `wdrozone-2026-11-21`).
- Wersja: DS 2.5.0 (CHANGELOG 23.11.2026); NScreen/NNavigation/NMediaCard/NEpgGrid/NIcon 2.5.0. Makieta: 35 ekranów bazowych + 19 z Nuvio KE + Z-15…Z-23 (`nuvio-tv-interface/rebuild/project/*.dc.html`, 79 plików).
- Kod Kotlin (skórka Niunia w forku): `/Users/milajovovich/Desktop/Nuvio 3/NuvioFork/app/src/main/java/com/nuvio/tv/skin/niunia/` (`tokens/` = NiuniaDesignTokens, NiuniaTokens, NiuniaLayout, NiuniaTypePolicy, NiuniaIconPaths; `components/`, `player/`, `live/`, `livetv/`, `nav/` …). Spis szkła: `NuvioFork/plan/glass-spis.md`. Stan wdrożenia KE: `NuvioFork/plan/niunia-ke/STAN.md`.
- Handoffy: `nuvio-tv-interface/HANDOFF-niunia.md`, `-2.md` (stan buildów na JMGO), `-ke.md`.
- Aplikacja demo `com.nuvio.designsystem.demo` NIE jest demem Niuni. Źródło: `/Users/milajovovich/Documents/Codex/2026-11-15/zbuduj-lokalnie-natywn-atrap-aplikacji-vod/outputs/Nuvio-Design-System-Demo/` (moduł `demo/`, wersja 0.1.0-audit, `designsystem/` = katalog Material TV wg Figmy, Roboto). README tam: UI odrzucone, brak zgodności z TV, „integracja z forkiem nie wykonana”. Osobne makiety HTML (`web-preview/`, 29 rodzin). Nie traktować jako wzorca tokenów Niuni.
- Inne: `nuvio-tv-interface/glass-lab/` = `pl.niunia.glasslab` (eksperyment szkła, nie DS).

## 2. Tokeny (DS/tokens.css, Kotlin: NiuniaTokens/NiuniaDesignTokens)
### Kolory
| token | wartość | rola |
|---|---|---|
| bg | #2C2C2E | tło ekranu |
| surface | #3A3A3C | powierzchnia (karty, wiersze) |
| panel | rgba(58,58,60,.96) | panel/okno |
| glass / tray / chrome | rgba(30,30,34,.55) / rgba(40,40,44,.55) / rgba(40,40,42,.62) | szkło / pigułka nav / pasek |
| button / frost / haze / haze-edge | rgba(22,22,24,.55) / white 12% / white 16% / white 28% | przyciski szklane, tekst na ramce, przyciski nad obrazem |
| text / text-70 / text-50 | white 100 / 70 / 50% | tekst główny / drugi / trzeci |
| fill-12 / fill-24 / fill-36 | white 12 / 24 / 36% | wypełnienie spoczynek / wybrane / aktywne |
| line, border | white 12% (line-strong 70%) | obrys |
| focus / on-focus | #FFFFFF / #111111 | fokus (jedyny akcent fokusu), tekst na fokusie (on-focus-70 = 70%) |
| focus-ring / on-image-ring | white 90% / white 35% | pierścień karty |
| live | #E5484D (live-badge #C8323A, tekst biały, 4,7:1) | LIVE, czerwona linia „teraz” |
| archive | #3DD68C (NiuniaStatus.Archive w Kotlin: #30D158) | archiwum / catch-up |
| delay | #F5C542 (on-delay #1B1500) | odtwarzanie z opóźnieniem (timeshift) |
| switch-on / shift / slider-fill | #30D158 / #F5C518 / #4A7DEB | przełącznik wł., znacznik shift, suwak |
| error / error-container | #FF7B80 / #5A2A2C | błąd |
| rating-1…4 | #F5473C #FF8A1F #F5C518 #3FD070 | skala ocen (OKLab między) |
| scrim / scrim-30 / badge-on-image | black 60 / 30 / 60% | przyciemnienia |
| avatar / on-avatar | #A5DCB0 / #14361F | inicjały |
| night-tint / safe-area | rgba(255,140,40,.16) / rgba(229,72,77,.9) | tryb nocny / debug marginesów |
| *-flat (haze-flat #48484A, glass-flat, tray-flat #3A3A3C, frost-flat #48484A) | pełne kolory | zamienniki szkła (Android 11, `effects="flat"`) |
Role Material: inverse-surface = focus; secondary-container = fill-24 (wybrane); tertiary = archive; inverse-primary = switch-on.
### Typografia (Satoshi; nazwa → rozmiar/waga/interlinia)
caption 12/700/16 · caption-regular 12/500/16 · body-small 14/500/20 · label-small 14/700/20 · body 16/500/22 · label 16/700/22 · title-shelf 18/700/24 · title-section 20/700/26 · title-screen 32/700/38 · display 40/700/44. (Kotlin: NiuniaTextVariant; polityka: NiuniaTypePolicy.)
### Odstępy / promienie
- space-4, 8, 12, 16, 20, 24, 40 dp (12 = przerwa w rzędzie przycisków, 20 = przerwa między kartami, 24 = tytuł półki → karty, 40 = margines ekranu i odstęp półek).
- Kotlin NiuniaSpace: TitleToRow 34, AfterRow 36, TopAfterHero 40, PlayerGap 30 (pasek ↔ przyciski), kafel pod odtwarzaczem 200×113 co 20, TilePeek 22.
- radius-6 tagi · 16 karty, wiersze, klawisze, komórki EPG, kafle dni · 28 panele, dialogi, popovery · full (999) przyciski, pigułki, nav, pola.
### Rozmiary kluczowe
Wysokości: h-36 (chip/tab/klawisz/wiersz ustawień), h-44 (pole, komórka EPG), h-56. Ikony 16/20/24/28 (kreska 2 dp). Przycisk min 160 w. Plakat 130×195; landscape 160×114; YouTube 259×146; featured 230×345; kanał 240×135; next 160×90; dzień 56×64; still 205×115; spotlight 280×350; wynik 280×80 (miniatura 40×60); pager 840; avatary 44/72/84/120/240. Kolumna kanałów EPG 166 (komponent: 108 w README NEpgGrid, rozbieżność), slot EPG 220 (= 30 min), komórka EPG 44. Panel 400, panel odtwarzacza 360, dialog 440, popover 240, sidebar 200, hero 440, peek 56, player-peek 77, pasek 4 (fokus 8, tor 12), gałka 16, kropka 10.
### Cienie, poświaty, rozmycia
shadow-focus `0 22 44 black 60% + ring 3 dp white 90%`; shadow-button-focus `0 10 28 black 45%`; shadow-poster `0 6 18 black 35%`; outline-hair inset 1 dp white 12%. Rozmycia: tray 30 (sat 1,5), glass 48 (sat 1,6), backdrop 40, deep 64 (jasność .45), detail 36, haze 20, poster 2/6/14. Gradienty: scrim-hero, scrim-player (30→100%, do .9), scrim-dim, scrim-side, scrim-caption, scrim-detail(+flat, +bottom), fade-right/bottom, epg-fade-left/right, gloss (karty), tile-1…5.
### Animacje
dur-focus 200 ms (fokus, wejście ekranu) · dur-scroll 320 ms (przewijanie, panele) · dur-bg 500 ms (tło, treść hero) · dur-press 100 ms (skala .97) · long-press 520 ms · krzywa jedyna `cubic-bezier(.2,.8,.2,1)` bez przeregulowania. Skale: focus 1,1 · button 1,08 · press 0,97 · lift −4 dp. Krycie: disabled .5, dim .3, stos serii .7/.4.
### Styl fokusu
1) Karty z obrazem: lift 4 dp, skala 1,1, shadow-focus z pierścieniem 3 dp białym. 2) Przyciski: pełna biel, tekst #111, skala 1,08. 3) Wiersze, pigułki, zakładki, klawisze, komórki EPG: biała wypełniona, bez skali. 4) Wybrane bez fokusu: fill-24, biały tekst. Nigdy dwa białe elementy naraz. Stany: rest, focus, pressed, disabled (50%, pomijany), loading.
### Marginesy bezpieczne
Brak osobnego tokenu „overscan”. Zasady (layout.md): lewy x 40, prawy x 920 (kolumna rail 296, wyniki 306, siatka YouTube 104); góra: pasek y 16–60, treść od y 76 (półki od 84); skala nie wypycha niczego dalej niż 40 dp od boków i 24 dp od dołu; fade krawędzi 40 dp; fade hero 90 dp. `--safe-area` = tylko kolor debugowy.

## 3. Komponenty (21 N* w DS; Kotlin: NiuniaXxx w `skin/niunia/…`)
Ścieżka README: DS/components/<nazwa>/README.md. Kotlin: katalog `…/skin/niunia/`.
| nazwa | do czego | warianty / stany | Kotlin |
|---|---|---|---|
| NButton | przyciski, chipy, zakładki, klawisze, komórki EPG | kind: standard, icon, bare, chip, tab, segment, key, key-wide, action, epg-cell (+ rating-cell); surface=haze; presety PlayButton, ResumeButton, SkipButton, PlayerIconButton, FilterChip, SuggestionChip, PersonChip, SeasonTab, SectionTab, KeyboardKey, PanelTab, StandardButton, IconButton, LongButton, EpgCell, SectionTabIcon, EpgChannel; stany rest/focus/pressed/selected/disabled | components/NiuniaButtons.kt (NiuniaButton, NiuniaIconButton, NiuniaPillButton, NiuniaChip, NiuniaStateChip) |
| NMediaCard | wszystkie karty | PosterCard, ShelfPosterCard, PosterTitledCard, LandscapeCard, ContinueWatchingCard, NowCard, EpisodeCard, EpisodeCompactCard, CastCard, ProfileCard, AvatarCard, FolderCard, ImmersiveCard, TileCard, LogoCard, CommentCard, ColorCard, StandardCard, StreamCard, VideoCard, HistoryCard, FeaturedPosterCard, ChannelCard, UpNextCard, DayCard, SpotlightCard, StillCard, TrailerCard, ResultCard, ChapterCard, ScheduleCard, ProgrammeTile, YouTubeCard, MoreCard; state ready/loading(shimmer)/error; inactive 30% | components/NiuniaCards.kt, NiuniaPoster.kt (NiuniaMediaCard, NiuniaEpisodeCard, NiuniaCastCard, NiuniaWideTile, NiuniaProfileCard, NiuniaMoreCard, NiuniaResultCard) |
| ProgrammeTile (część NMediaCard) | kafel programu 160×114: tytuł · skrócony kanał, mini pasek | state live (czerwony pasek) / archive (biały, tylko obejrzane) / future (bez); skracanie „PL: Trwam TV” → „Trwam” | components/NiuniaShortChannel.kt, NiuniaStatusDot.kt, livetv/NiuniaLiveTiles.kt |
| NCollection | rzędy/półki, siatki, listy, klawiatura | kind: rail, grid, chips, tabs, segmented, actions, icon-row, controls, split-row, columns, list, settings, tree, keyboard, keys, search-keyboard, meta, facts, about, comments, sidebar, pager, awards; presety Rail, Grid, ChipBar, TabBar, ActionRow, ActionColumn, Transport, TagRow, SettingsList, StreamList, TrackList, NavList, Keyboard, PinBoxes, FormFields, RatingsHeatmap, DayRow, EpgGrid; stan `empty` | components/NiuniaOrganisms.kt (NiuniaCollection, NiuniaCollectionHeader, NiuniaShelfTitle, NiuniaRowScroll) |
| NNavigation | nawigacja | kind: tab-pill (szklana pigułka u góry), top-actions (+clock), sidebar (200 dp), channel-switch (przełącznik kanałów), icon-rail; presety MainDrawer, ClassicDrawer, MainTopBar, ContentTabs | nav/NiuniaNav.kt, components/NiuniaOrganisms.kt (NiuniaTabPill, NiuniaSidebarPanel, NiuniaNavBar), NiuniaClock.kt |
| NScreen | szablon ekranu + menedżer fokusu | layout: stack, stack-tight, bleed, hero, page, player, player-peek, sheet, split, settings, center, rail; effects blur/flat; sloty backdrop, decor, nav, top-actions, header, aside, main, overlay | components/NiuniaAtoms.kt (NiuniaStage), NiuniaFocus*.kt |
| NHero | nagłówek/hero ekranu | kind: immersive, blurred, deep, player, ambient, preview, detail; frame=card; presety FeaturedImmersive, FeaturedCard, ImmersiveRows, DetailHeader, DetailBackdrop, PersonHeader, StreamHeader, PauseScene, LoadingScene, Splash, Ambient; `inert` pod overlayem | components/NiuniaHeroPage.kt, NiuniaBlurBackdrop.kt, NiuniaOrganisms.kt (NiuniaHeroBackdrop) |
| NListRow | wiersze list i ustawień | kind: setting, track, suggestion, tree, nav, account, header, fact, stat, award; presety SettingRow, StreamRow, AddonRow, TrackRow, NavItem, AccountItem, SectionHeader, SectionSubheader, DenseTrackRow; wysokość 36 | components/NiuniaMolecules.kt (NiuniaListRow) |
| NEpgGrid (+ NEpgRow, NEpgCell) | siatka EPG | oś czasu (start, ticks, now-line czerwona 2 dp z kropką 8), okno 192 min, row-select (chevrony, fade), komórka: rest/now(fill-24)/focused/clipped, status kanału („Niedostępny”, „Źródło zniknęło”), loading (szkielet), empty; preset EpgGuide | livetv/NiuniaLiveTv.kt (DayPicker, EPG), NiuniaLiveRail.kt |
| NPlayerControls | dolny panel odtwarzacza (przyciski nad paskiem) | kind: film, youtube, live, delay, archive (archiwum bez przełącznika kanałów); sloty info, actions, seek | player/NiuniaPlayerChrome.kt, live/NiuniaLivePlayer.kt |
| NInput | pola i pasek przewijania | kind: search, seek (kolor = stan: biały/czerwony/żółty; znaczniki live-edge, delay, rozdziały), text, password, pin, url, range; presety SearchField, EmailField, PasswordField, PinField, UrlField, SeekBar, ValueSlider, TextField | components/NiuniaMolecules.kt, NiuniaAtoms.kt (NiuniaSeekBar, NiuniaTrack) |
| NOverlay | okna, panele, toasty | kind: panel, profiles, sidebar, toast, dialog; presety Snackbar, SkipPrompt, OptionsMenu, Picker, MultiPicker, PlayerPanel (Audio, Subtitles, Sources, Episodes, Chapters, Speed, Display, StreamInfo), ProfileSwitcher, StillWatching, KeyboardSheet, ParentalGuide, Confirm, Error, QrAuth, WebPage, PlayerHud, MiniGuide | components/NiuniaDialog.kt (NiuniaDialog, NiuniaActionsDialog), NiuniaOrganisms.kt (NiuniaPanelOverlay), player/NiuniaPlaybackNotice.kt, NiuniaPlayerOverlays.kt |
| NContentBlock | bloki treści, stany puste/błędu/toast | kind: info, panel, fact, credits, toast, empty, comment, status, profile-head, full; presety HeroInfo, CardInfo, DetailInfo, EmptyState, QrPanel, SyncCode, KeyHint | components/NiuniaMolecules.kt (NiuniaContentBlock, NiuniaMetaLine, NiuniaFact) |
| NTag | odznaki i metki | kind: quality, age, live, delay, archive, badge, badge-strong, chip, status, rating, score, award, text; presety QualityTag, RatingTag, AgeTag, CountBadge, IconFrame, RatingCell, LiveTag, ArchiveTag, SoonTag; niefokusowalne | components/NiuniaAtoms.kt (NiuniaTag, NiuniaStatusTag), NiuniaStatusDot.kt |
| NIndicator | postęp, ładowanie | kind: progress (mini/bar), dot (tone live/archive/delay), dots (pager), spinner, shimmer (szkielet) | NiuniaAtoms.kt (NiuniaProgress, NiuniaDot, NiuniaDots) |
| NControl | przełączniki | kind: switch (44×24, gałka 20, wł. #30D158), check, chevron | NiuniaAtoms.kt (NiuniaSwitch) |
| NText | typografia | variant 10 stylów; tone primary/secondary/tertiary/live/archive/delay; lines 1–4; presety SectionTitle, ScreenTitle, MenuTitle, Eyebrow | NiuniaAtoms.kt (NiuniaText, NiuniaTextVariant, NiuniaTone) |
| NSurface | tła i szkło | kind: scrim-hero, scrim-player, scrim-dim, scrim-side, panel, glass, tray, frost, divider, rule | NiuniaAtoms.kt (NiuniaSurface) |
| NMedia | obraz, logo, avatar | kind: image, logo, avatar, thumb, thumb-wide, silhouette; fallback z napisem + log błędu | NiuniaPoster.kt (NiuniaMedia, NiuniaLogo, NiuniaAvatar, NiuniaChannelAvatar) |
| NIcon | ikony liniowe | zestaw: m.in. play, live, globe, channels, news, sport, music, games, shorts, 16 cat-*, award-* | tokens/NiuniaIconPaths.kt (NiuniaIcon, NiuniaIconCircle) |
| NRatings | oceny | kind: row, table (sezon × odcinek, filtr top 20%), average | components/NiuniaRatings.kt |
| NAwards | nagrody | kind: strip, list, summary, text | components/NiuniaAwards.kt, awards/* |
| Cover | okładka plakatu (tylko preview) | – | – |
Listy pozostałych elementów wymagających sprawdzenia: ekrany błędu/ładowania odtwarzacza w Kotlinie: NiuniaPlayerLoading, NiuniaPlayerError, NiuniaPlayerNext, NiuniaPlayerSources, live/NiuniaPlayerLiveError.kt (okno „Kanał nie odpowiada”), livetv/NiuniaLiveOptions.kt (długie OK na kanale), NiuniaLiveSearch.kt (klawiatura abc/123), profile/NiuniaProfiles.kt (okno PIN, `NiuniaPinDialog`), live/NiuniaArchiveOffer.kt (plakietka archiwum).
Stany specjalne IPTV w DS: NTag live/archive/delay/status, NIndicator dot (live/archive/delay), NEpgRow status, NPlayerControls live/delay/archive, NNavigation channel-switch, NMediaCard ChannelCard/ScheduleCard/ProgrammeTile, NOverlay MiniGuide, PlayerHud.

## 4. Zasady i wytyczne
- Struktura wygrywa konflikt, wartości z 7.7b; nowa potrzeba = nowa wartość osi, preset lub token, nigdy nowy komponent ani styl per ekran (wyjątki: NPlayerControls, NRatings, NAwards).
- Hierarchia warstw: atomy (NSurface, NText, NIcon, NMedia, NIndicator, NControl) → molekuły → organizmy → szablon NScreen. Ekran składa tylko komponenty i sloty, bez własnego CSS.
- Jeden język fokusu, jedna biel: dokładnie jeden element fokusowany; zaznaczony nie-fokusowany = fill-24; nigdy dwa białe naraz.
- Tylko ciemny motyw; jedyny kolor akcentowy to biel (fokus); kolory semantyczne tylko dla statusu: live czerwony, archiwum zielony, opóźnienie żółty, błąd różowo-czerwony, oceny 4 odcienie.
- Teksty: krótkie, angielskie w DS, polskie w ekranach; przyciski = czasowniki („Odtwórz”, „Wznów”), karty/zakładki = rzeczowniki; zdanie z dużej litery, bez wykrzykników; liczby zwykłe („S1 · E4”, 20:30). Tekst na obrazie zawsze na gradiencie.
- Skala typograficzna tylko 12/14/16/18/20/32/40; skala odstępów 4–40; wysokości 36/44/56; promienie 6/16/28/full. Wartości spoza skali dopisuje się najpierw jako token.
- Pilot: OK = akcja główna; długie OK 520 ms = akcja wtórna, nigdy jedyna droga; strzałki przestrzenne bez zawijania, na krawędzi fokus stoi; Back: nakładka → stan ekranu → poprzedni ekran → Home → dialog wyjścia. Fokus początkowy ustawiany raz przed pierwszą klatką, po Back wraca na element, z którego wyszliśmy. Ukryte kontrolki odtwarzacza nie reagują na klawisze.
- Odtwarzacz: przyciski nad paskiem postępu we wszystkich odtwarzaczach, kolejność Dźwięk → Lektor → Napisy → Więcej; archiwum bez przełącznika kanałów; pierwsze ▲ tylko pokazuje nakładkę.
- Gęstość: karty co 20 dp, półki co 40, tytuł półki 24 dp nad kartami; powiększona karta nie bliżej niż 4 dp do tytułu półki; kafel programu bez kropek i ▶, status kodowany paskiem/kolorem, nie etykietą.
- Overlay: focus trap, tło `inert`; szkło (blur 48) tylko na nakładkach i nawigacji; treść (plakaty, kafle, EPG, tagi) bez szkła; tryb płaski (Android 11/bez blur) = pełne kolory *-flat.
- Stany obowiązkowe dla kart: loading (shimmer), error (podpis + log), empty (komunikat w rzędzie); wyłączone = 50% i pomijane przez fokus.
- Kontrast: LIVE biały na #C8323A (≥4,5:1); tekst 50% tylko tam, gdzie nie jest jedyną informacją (70% na surface = 6,3:1).
- Ocena zgodności z 7.7b: 188/194 (96,9%), sześć znanych odchyłek (README DS, „Deviations”).

## 5. Luki względem typowej aplikacji IPTV
Niżej: brak w DS (komponent/wariant/token), choć IPTV go zwykle potrzebuje. Co istnieje częściowo, zaznaczono.
- Mini-EPG w odtwarzaczu (teraz/następne z paskiem postępu): jest tylko preset NOverlay `MiniGuide` i PlayerHud bez opisu wartości; brak specyfikacji układu, czasu auto-ukrycia.
- Odznaka catch-up/archiwum na kafelku i w komórce EPG: jest NTag archive i kropka archive; brak wariantu „catch-up dostępny N dni”, „nagrywane”, „przypomnienie”, ikony zegara/replay.
- Stan „brak sygnału”/offline kanału w odtwarzaczu: jest NEpgRow status („Niedostępny”) i Kotlin NiuniaPlayerLiveError, brak odpowiednika w DS/makiecie jako komponentu (Z-14 do wdrożenia); brak wariantów „buforowanie”, „przełączam na strumień 2 z N”, „ponawiam”.
- Kod PIN (blokada rodzicielska kanałów): jest preset PinField/PinBoxes i `NiuniaPinDialog` dla profili; brak wzorca „odblokuj kanał/kategorię”, licznika błędnych prób, ikony kłódki na kafelku.
- Szybka zmiana kanału: brak nakładki numerycznej (wpisywanie numeru kanału pilotem), brak paska „kanał + numer + logo” przy zmianie ▲▼ (jest tylko channel-switch).
- Lista kanałów w odtwarzaczu (boczny panel z grupami, ulubionymi, wyszukiwaniem): jest ChannelCard, OptionsMenu, sidebar; brak dedykowanego presetu PlayerPanel „Kanały”.
- Grupy/kategorie playlisty i filtr (kraj, język, kategoria), ulubione, ostatnio oglądane: są chipy i NCollection tabs; brak wskaźnika liczby kanałów w grupie i ikony gwiazdki/serca ulubionych na kafelku kanału.
- Siatka EPG: brak skoku do „teraz”, nawigacji dniami z paska (jest DayCard/DayPicker tylko w Kotlinie), szkieletu komórek (wymieniony, brak makiety), wskaźnika postępu w komórce poza linią upływu, ikony przypomnienia/nagrania, wiersza „brak danych EPG” (empty cell).
- Brak ekranu/komponentu: ustawienia źródła playlisty (URL M3U/Xtream, kod QR, import), status odświeżania EPG, wygasanie subskrypcji; jest QrPanel/SyncCode i UrlField.
- Odznaki techniczne strumienia (HD/FHD/4K, HDR, kodek, audio, napisy, język): NTag quality jest, brak standardu zestawu i kolejności.
- Przewijanie na żywo: znaczniki live-edge i delay w NInput seek są; brak „Wróć na żywo” jako preset przycisku i komunikatu o opóźnieniu.
- Tokeny: brak tokenu marginesu bezpiecznego (overscan 5%/48 dp); brak tokenów rozmiaru logo kanału (jest tylko avatar-44 i ~28 dp w EpgChannel); brak koloru „nagrywanie” i „przypomnienie”; brak skali odstępów 32/48.
- Dostępność: brak w DS specyfikacji powiększenia tekstu (dla odległości TV) i trybu wysokiego kontrastu; fokus tylko biały (nie ma wariantu na jasnych obrazach, poza cieniem).
- Niezgodność do rozstrzygnięcia: szerokość kolumny kanałów EPG 166 (token) vs 108 (opis komponentu); kolor archiwum #3DD68C (token) vs #30D158 (Kotlin NiuniaStatus).
