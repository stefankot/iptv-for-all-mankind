# Audyt UX aplikacji IPTV (`pl.iptv.owntv`) na JMGO — wyniki i rekomendacje (07.12.2026)

0 poprawek w aplikacji (audyt bez zmian w kodzie); na urządzeniu sprawdzono 22 ścieżki (S01–S21, S24) i 6 powtórek w partii 4 (S06b, S13b, S18b, S21b, S24b, S24c) oraz zmierzono start aplikacji; spójność słów i czytelność oceniono na zrzutach (S22, S23).

- **Nowa makieta (canvas):** https://claude.ai/artifact/7jmauaCFuQ5yLMHoCqK8cE — strona „Nowa makieta IPTV” (31 ekranów N01–N25, przy każdym notatka „co i dlaczego”), strona „Stara makieta IPTV (kopia)” (17 ekranów 1:1).
- **Źródła makiety:** `nuvio-tv-interface/rebuild-iptv/` (`nowa.py` generuje ekrany, `build.py` sprawdza i robi kopię do canvas). Tylko komponenty Niunia (DS 2.6.0), bez stylów na ekranach.
- **Notatki z urządzenia:** `PARTIA1A.md` (S01–S05), `PARTIA1B.md` (S06–S10), `PARTIA2.md` (S11–S20), `PARTIA3-spojnosc.md` (spójność słów i czytelność ze zrzutów: S22, S23), `PARTIA3-urzadzenie.md` (wydajność S21, przypomnienia S24), `PARTIA4.md` (przypomnienia nagrane S24b/S24c, czas do dźwięku w 5 grupach S21b, koniec archiwum S18b, granica archiwum S06b, program bez archiwum S13b), zrzuty 960 px w `shots/`.
- **Persona:** Pani Ewa, 50+, Warszawa, nietechniczna; wieczorem wiadomości i seriale; nie zna słów EPG, catch-up, VOD.

## Stara plansza → nowa (dla wdrożenia)
| Stara makieta | Nowa makieta |
| --- | --- |
| LiveTV, LiveTVRow, LiveTVFav | N02 Przewodnik — teraz, N16 wszystkie kanały i numer z pilota (+ N01 Start, przewodnik nie jest już na starcie) |
| LiveTVDiscover | N01b Start — całość (rzędy z tytułami) |
| LiveTVOptions, PlayerLiveGroup | N14 Więcej / długie OK, N14b potwierdzenie |
| LiveTVGuide (wybór przewodnika EPG) | N18 Ustawienia → „Dane przewodnika”, technika w „Dla zaawansowanych” |
| LiveTVRegion | N17 lista grup kanałów („Pokaż kanały”), N17b Kraj i język |
| LiveTVSearch | N12 Szukaj, N13 literówka / brak wyników |
| TvTiles | N25 stany kafelka i komórki przewodnika |
| Programme, ProgrammeFlat, PlayerLiveInfo | N11 / N11b / N11c (Android 11) opis programu |
| PlayerLive | N05 nakładka, N05b mini-przewodnik, N06 lista kanałów, N04 zmiana kanału |
| PlayerLiveDelay | N07 od początku, N21 pauza |
| PlayerLiveArchive | N08 z archiwum (reklamy) |
| PlayerLiveError | N10 kanał nie działa (+ N09 ładowanie, N24 brak internetu) |
| — (nowe) | N03 przewodnik wstecz z archiwum, N15 dźwięk i napisy, N19 pierwsze uruchomienie, N20 wyjście, N22 przypomnienie, N23 kanał z PIN |

## Najkrócej
Aplikacja ma dobre fundamenty (wyraźny biały fokus, szybkie reakcje na pilota, „Wstecz” wraca na to samo miejsce, podgląd kanału przy fokusie, „Od początku”, pomijanie reklam w archiwum). Ma też szkielety przy starcie (pierwsza klatka po 1 s), ciepły start 0,2 s, czytelny panel INFO i bezpieczne okno wyjścia z „Zostań”. Przegrywa na czterech rzeczach: (1) **czarne ekrany bez słowa** (do 35 s), (2) **niespójne dane** (godziny programu niezgodne z zegarem, kafelki w siatce nie na swoich godzinach i ten sam program dwa razy, „Wznów 362:00” dla kanału na żywo, podgląd innego programu), (3) **brak hierarchii**: na jednym ekranie startowym są 4 pigułki, rząd kart, 14 chipów i siatka, a najprostsze zadania („TVN24”, „co o 20:00”, „wczorajsze Fakty”) wymagają 13–60 naciśnięć; (4) **język techniczny** (Ustawienia „RAM, FTS4, Tidy View, AdSkip”, opcje kanału „EPG ch854, catch-up”).

## Zgodność ze standardami TV (pomiary)
| Standard | Wynik | Stan |
| --- | --- | --- |
| Obraz < 2 s od OK (TTFF) | na żywo: pełny ekran 1,9 s, obraz ok. 4 s; archiwum 4,6–5,0 s; część archiwum nie startuje wcale (> 35 s), błąd po 20–25 s; dźwięk z listy (S21, S21b): 8 kanałów z 6 grup — 5 × 1,0–1,2 s, 3 × 3,4–3,7 s; US FOX 26 4,9 s; archiwum 3,9 s; bez wskaźnika ładowania | ✗ |
| Reakcja fokusu < 100 ms | natychmiast (chipy, wiersze, siatka) | ✓ |
| Zimny start < 4 s | pierwsza klatka 1,0 s (3 pomiary, szkielet ekranu); treść widać po 3,6–5,1 s; ciepły start 0,22 s | ~ |
| Zmiana kanału CH± | S04: dźwięk po 1,4–3,3 s, w tym czasie czarny ekran bez nazwy kanału; S21: 1,1–1,7 s, nakładka z samą nazwą, bez numeru | ✗ |
| Płynność (klatka ≤ 16 ms) | siatka przewodnika: 1,6% zgubionych klatek ✓; lista „Wszystkie”: 30% zgubionych, 90. percentyl 28 ms — odczuwalne szarpanie | ~ |
| ≤ 3 naciśnięcia do oglądania | wznowienie: 1 ✓; kanał po nazwie: ok. 15; program o 20:00: 13–15; wczoraj: 12–60; szukanie „fakty”: 27 + 6 | ✗ |
| Menu 4–5 pozycji z podpisami | 4 pigułki + 14 chipów w jednym rzędzie (ostatni ucięty), „Dziś”/„Odkrywaj” niejasne | ✗ |
| „Oglądaj dalej” jako pierwszy rząd | jest, ale z duplikatami i kanałami na żywo jako „Wznów 362:00” | ~ |
| Archiwum: oznaczenie i okno dostępności | okno widać dopiero w odtwarzaczu; programy kanałów bez archiwum są przygaszone, ale fokus na nich bywa niewidoczny, a OK nie mówi, czemu nie da się oglądać (S13b); archiwum nie kończy się razem z programem (S18b) | ✗ |
| Program na swojej godzinie w przewodniku | na kanałach z powtórzonymi wpisami kafelki przesunięte o 10 min do ponad 2 h, ten sam program dwa razy (S13b, pkt 19) | ✗ |
| Skok „Teraz” w przewodniku | brak (powrót 6 × ◄) | ✗ |
| Wspólne wyszukiwanie odporne na literówki | tylko archiwum EPG, bez kanałów i „na żywo”, bez poprawek | ✗ |
| Błędy prostym językiem + co zrobić | „Uszkodzony strumień lub nieobsługiwany kodek”, „Dodaj listę M3U lub konto Xtream” | ✗ (przycisk „Następny kanał” — dobry) |
| Szkielety/ładowanie zamiast pustki | start aplikacji: szkielety ✓; przy kanałach czarny ekran do 35 s; siatka miga „Brak programu TV” po powrocie | ✗ |
| Ciemny motyw, kontrast fokusu ≥ 3:1 | ciemny, biały fokus | ✓ |
| Mini-przewodnik bez zatrzymania obrazu | panel „Informacje” jest; listy kanałów w odtwarzaczu brak | ✗ |
| Start-Over („Od początku”) | jest | ✓ |

## Rekomendacje — od najważniejszej
Waga: **1** = blokuje albo myli Panią Ewę, **2** = poważnie utrudnia, **3** = drobne. „Makieta” = plansza w nowym canvas. „DS” = czym to zrobić w Niunia.

### 1. Nigdy czarny ekran bez słowa (waga 1)
- **Problem:** po OK czarny ekran 3–4 s (na żywo), 20–25 s (zepsuty kanał, potem błąd), ponad 35 s bez żadnego komunikatu (wczorajsze „Fakty” TVN / TVN 24 BiS z przewodnika i z wyszukiwarki). Pani Ewa nie wie, czy czekać, czy pilot zadziałał, czy telewizor się zepsuł. (S02, S03, S04, S06, S08)
- **Rozwiązanie:** od pierwszej klatki po OK ekran „Włączam 12 · TVN 24” + co leci + wskaźnik; po 8 s „Trwa dłużej niż zwykle” i wyjścia; po 15 s komunikat błędu (pkt 12). Limit czasu dla archiwum taki sam jak dla kanału na żywo.
- **Makieta:** N09, N10. **DS:** istniejące (`NHero blurred`, `NContentBlock`, `NIndicator spinner`, `NButton`).

### 2. Zmiana kanału pokazuje, gdzie jestem (waga 1)
- **Problem:** CH+/CH− przełącza bez numeru i nazwy kanału, z czarnym ekranem 1–3 s; ▲ w odtwarzaczu zmienia głośność zamiast kanału (S04). Cyfra przełącza od razu po pierwszej cyfrze, bez numeru na ekranie — kanału 12 nie da się wpisać; w przewodniku cyfry nic nie robią, a do kanału na literę C trzeba ok. 30 × ▼; lista nie mówi, gdzie jestem (S17, S20).
- **Rozwiązanie:** natychmiast baner: numer + nazwa, co teraz i do której, co potem (4 s, bez fokusu). Cyfry wszędzie = numer kanału: na ekranie wpisany numer, 2 s na kolejną cyfrę; w odtwarzaczu przełączenie z banerem, w przewodniku fokus na tym kanale. Lista kanałów po numerach, numer przy każdym kanale. ▲/▼ przy otwartej nakładce = zmiana kanału, nie głośność.
- **Makieta:** N04, N16. **DS: zmiana Z-24** — `NPlayerControls number` (numer nad nazwą w przełączniku kanałów).

### 3. Jedna prawda o programie (waga 1)
- **Problem:** nakładka podaje „Serwis informacyjny 09:30–09:55” przy zegarze 15:31 (pasek 100%), siatka dla tego kanału „Brak programu TV”, podgląd mówi o jeszcze innym programie; kanał na żywo w „Wznów” jako „362:00” (minuty), który po OK kończy się błędem, choć kanał działa; podgląd na żywo przy programie z 20:20 lub z archiwum (S02, S03, S04, S05, S06). W odtwarzaczu godziny programu są stale przesunięte o ok. 6 h względem zegara (09:30 przy 15:31, 09:30–10:25 przy 16:15, 10:20 przy 16:27), a na Głównej te same kanały mają godziny poprawne — dwa źródła czasu; kanał z czerwonym „Niedostępny” po OK normalnie gra (S11, S13). To samo w S20 (10:25–11:20 przy 16:37), a dolna belka w „Dla dzieci” opisuje program innego kanału (S19); dla TVN 7 godziny są poprawne (S18), więc błąd dotyczy części kanałów. Partia 4: siatka stawia kafelki nie na ich godzinach i pokazuje ten sam program dwa razy (pkt 19); „Fakty o świecie” (TVN 24 BiS) mają opis obcego podcastu i „Serial · 2022” — dane z zewnętrznej bazy dobrane po samym tytule; dolny pasek przewodnika pokazuje dla 13 Ulica inny program niż siatka (S13b, S18b, S24b).
- **Rozwiązanie:** reguły danych: (a) kafelek kanału na żywo pokazuje to, co leci TERAZ (bez „Wznów”); „Wznów” tylko dla nagrań z archiwum, z czasem „zostało 12 min”; (b) brak danych przewodnika = jedna komórka „Brak opisu programu — OK, aby oglądać”, nie stary program; (c) podgląd wideo tylko dla programu „teraz”, przy innych kadr + „Z archiwum” / godzina; (d) zła pozycja archiwum → włącz kanał na żywo zamiast błędu; (e) jedno źródło czasu dla całej aplikacji — programista sprawdza strefę czasową źródła rozpiski w odtwarzaczu (stałe 6 h wskazuje na błąd strefy, nie na dane dostawcy); (f) „Niedostępny” tylko po prawdziwej nieudanej próbie i tylko do następnej próby (bez blokady na 24 h), szarym tekstem, a OK zawsze próbuje włączyć; (g) opis, rok i rodzaj z zewnętrznej bazy tylko wtedy, gdy zgadza się kanał i godzina, a nie sam tytuł — w razie wątpliwości opis z przewodnika.
- **Makieta:** N01, N02 (wiersz 13 · TVN 24 BiS), N03. **DS:** istniejące.

### 4. Start: jedno pytanie na rząd, bez siatki (waga 1)
- **Problem:** ekran startowy łączy rząd kart, 4 pigułki, 14 chipów i siatkę przewodnika, która w filtrze startowym to same „Brak programu TV”; rząd kart zmienia znaczenie zależnie od chipa (Wznów / jeden kanał / obce kanały „na żywo”) bez tytułu; dwie identyczne karty „Gry małżeńskie”; „Ostatnie” to alfabetyczna lista wszystkich kanałów (S01, S03, S09, S10). Karty z „Wznów” nie da się usunąć — długie OK otwiera stronę programu bez takiej opcji; podpisy „Wznów · 413:53” (minuty) (S16).
- **Rozwiązanie:** start = rzędy z tytułami: „Oglądaj dalej” (pierwszy, fokus na ostatnim kanale, bez duplikatów) · „Teraz na Twoich kanałach” · „Przegapione — obejrzyj z archiwum” (plakietka „jeszcze N dni”) · „Dziś wieczorem” (godzina) · „Teraz: filmy/sport/informacje” (tylko niepuste). Nad rzędami opis tego, co ma fokus, i podpowiedź „OK — oglądaj · przytrzymaj OK — więcej”. Przewodnik osobno (pkt 6). U góry 3 akcje z podpisem: Szukaj · Przewodnik · Ustawienia. W menu „Więcej” kafelka: „Usuń z Oglądaj dalej”.
- **Makieta:** N01, N01b. **DS:** istniejące (`NCollection rail title`, `ProgrammeTile`, `NHero preview`, `NContentBlock info`).

### 5. Odtwarzacz: OK nie zatrzymuje telewizji, przyciski z podpisami, lista kanałów (waga 1)
- **Problem:** po OK fokus stoi na „Pauza” — kolejne OK zatrzymuje telewizję na żywo bez komunikatu; 7–9 okrągłych ikon bez podpisów (↺, ✓, „i” — opisy tylko dla czytnika ekranu), ostatnia ucięta przy krawędzi; nakładka znika po ok. 6 s także w trakcie chodzenia po przyciskach i fokus wraca wtedy na „Pauzę”, więc do „i” trudno dojść; listy kanałów w trakcie oglądania nie ma (jest tylko w oknie błędu); panel „Informacje” nie znika, Wstecz działa za drugim razem; w „Audio” jeden pusty wiersz bez nazwy ścieżki, karty Audio / Napisy / Opcje zmieniają listę dopiero po OK. (S01, S02, S04, S11, S12)
- **Rozwiązanie:** 5 przycisków z podpisami w kolejności częstości: Kanały · Od początku · Pauza · Dźwięk i napisy · Więcej; fokus startowy na „Kanały”; nakładka znika po 8 s BEZ naciśnięć (każde naciśnięcie liczy od nowa). Lista kanałów z boku (numer · nazwa, co leci, ✓ przy bieżącym), obraz gra dalej. Pauza pokazuje „Wstrzymane · 2 min za transmisją” + „Wznów” / „Na żywo”. „Dźwięk i napisy” = dwie krótkie listy jedna pod drugą, nazwy po polsku, ścieżka bez nazwy jako „Dźwięk 1” (nigdy pusty wiersz).
- **Makieta:** N05, N06, N21, N15. **DS:** istniejące — podpis pod ikoną to `NButton kind="icon" caption`, lista to `NOverlay panel` + `NListRow track`.

### 6. Przewodnik: „Teraz” jednym OK, dzień i archiwum widoczne (waga 1–2)
- **Problem:** do 20:00 ok. 13 naciśnięć, powrót 6 × ◄; do wczoraj 35–60 × ◄; pasek dni w nielogicznej kolejności (czw. 10, śr. 9, Jutro, Dziś, Wczoraj…), startuje na „Jutro” albo zapamiętanej pozycji „czw. 3 01:30”; „Dziś” to w praktyce przewodnik; brak oznaczenia, które minione programy można obejrzeć i do kiedy; pierwsze ▼ z chipa pomija pierwszy wiersz; po powrocie z odtwarzacza siatka miga „Brak programu TV”. (S02, S05, S06, S10) Po Wstecz ze strony programu z wczoraj przycisk dnia pokazuje „Dziś”, a siatka dalej wczoraj — powrót ustawia godzinę programu, ale nie dzień (S13b; `NuvioLiveTvScreen.kt`, blok `consumeReturnFocus("GUIDE")`).
- **Rozwiązanie:** jeden pasek: najpierw KIEDY („● Teraz”, „Dziś” z kalendarzem: Wczoraj · Dziś · Jutro w kolejności), potem KTÓRE kanały; przewodnik zawsze otwiera się na „teraz” i pierwszym kanale; minione programy z archiwum = zielona kropka + „Do obejrzenia jeszcze 7 dni” nad siatką, bez archiwum = przygaszone (fokus na nich tak samo widoczny jak na innych); numer kanału przy nazwie; dane z pamięci podręcznej zamiast migania; powrót ze strony programu przywraca dzień i godzinę razem.
- **Makieta:** N02, N03. **DS: zmiana Z-25** — `NEpgCell archive` + stan minionego programu (`NEpgGrid now`), nowy token `text-56` (4,8:1 na `surface`; `text-50` dawał 4,14:1).

### 7. Mniej filtrów, prostsze nazwy (waga 2)
- **Problem:** 14 chipów w rzędzie (ostatni ucięty), „Ostatnie” = alfabet wszystkich kanałów, puste kategorie („Dla dzieci”, „Sport”) pokazują same „Brak programu TV”, „Rozrywka” — „Dodaj listę M3U lub konto Xtream”; nazwy grup dostawcy „Dream 4K: |PL| ✪ OGÓLNE”; obce kanały w „Sport”; zaznaczony chip nie zgadza się z fokusem; „Seriale” nie ukrywa kanałów bez seriali, a skróty „S1 · O17”, „S27E1741” nic nie mówią. (S02, S09, S10, S18, S19) Chip przełącza listę samym fokusem (bez OK), a ▲ z siatki ląduje na chipie, który akurat jest nad fokusem, nie na wybranym — przechodząc do góry, zmienia się filtr; na pustej kategorii fokus przeskakuje na „Szukaj” (S21b).
- **Rozwiązanie:** nad przewodnikiem 3 przyciski: ● Teraz · Dziś | jeden przycisk z nazwą obecnej grupy („Ulubione”); OK otwiera listę grup „Pokaż kanały”: Ulubione · Wszystkie kanały · kategorie po polsku (tylko niepuste, z liczbą kanałów) · Kraj i język; filtr języka domyślnie „polski”. Więcej przycisków nie mieści się obok podglądu (sprawdzone w makiecie).
- **Makieta:** N02, N16, N17. **DS:** istniejące (`NButton chip`, `NOverlay panel`, `NListRow`).

### 8. Wyszukiwanie: kanały i „teraz” najpierw, literówki, podpowiedzi (waga 2)
- **Problem:** „fakty” = 27 naciśnięć; wyniki tylko z archiwum (bez kanałów, „na żywo”, filmów); brak poprawek literówek i rankingu; pusty wynik „Brak pasujących programów w tej sekcji”; „Ostatnio szukane” zapisuje każdą literę; Wstecz z wyniku wraca na literę „A”. (S08)
- **Rozwiązanie:** po 2–3 literach podpowiedzi; wyniki w grupach Kanały · Teraz w telewizji · Z archiwum · Później; literówka → „Wyniki dla »fakty«” + „Szukaj dokładnie »fatky«”; historia tylko zatwierdzonych haseł; Wstecz wraca na wynik. Szukanie głosem z pilota (jeśli pilot ma mikrofon).
- **Makieta:** N12, N13. **DS:** istniejące (`NCollection search-keyboard`, `NListRow suggestion/track`, `NButton chip`). **Luka DS:** brak ikony mikrofonu.

### 9. Ulubione: widać, co się stało, nic nie znika przypadkiem (waga 1–2)
- **Problem:** dodanie tylko długim OK, którego nic nie podpowiada; brak potwierdzenia; znaczek „2” na chipie przy 6 kanałach, nie zmienia się po dodaniu; lista „Ulubione” startuje przewinięta (S07). W oknie „Opcje: 13 Ulica” fokus ląduje od razu na przełączniku „Usuń kanał z ulubionych” — jedno przypadkowe OK usuwa kanał bez pytania i bez komunikatu (S12).
- **Rozwiązanie:** zamiast przełącznika — pozycja, która mówi, co zrobi. Kanał spoza ulubionych: „Dodaj do ulubionych” pierwsza, z fokusem. Kanał w ulubionych: „Usuń z ulubionych” niżej, nigdy pod domyślnym fokusem (fokus na „Opis programu”). Każda zmiana: komunikat z liczbą zgodną z listą („Dodano TVN do ulubionych · 7 kanałów”, „Usunięto TVN z ulubionych · zostało 6 kanałów”); bez liczników na chipach; lista od pierwszego kanału.
- **Makieta:** N14, N14b. **DS:** istniejące (`NOverlay panel`, `NContentBlock toast`).

### 10. Archiwum: wznawianie z miejsca, reklamy, powrót na żywo (waga 2)
- **Problem:** karta „Wznów” otwiera archiwum od 00:00; żółta etykieta „Reklamy: 4” bez wyjaśnienia; długie zdanie „Emisja programu dostępna do …” małą czcionką (S01, S03). Przy cofaniu na żywo: „Opóźnienie −01:00” bez wyjaśnienia, czarny ekran bez „Ładuję”, pasek postępu nie pokazuje cofnięcia, a po „Na żywo” licznik jeszcze ok. 3 s pokazuje „−01:32” i fokus skacze na Pauzę (S11). Archiwum nie kończy się razem z programem: obraz leci dalej (następny program), a pasek dalej pokazuje „Fakty · 19:00–19:20”, licznik „20:47 / 20:00” i pełny pasek; karta „Co dalej” się nie pokazuje (S18b). Program na kanale bez archiwum: OK otwiera stronę bez „Oglądaj” i bez słowa, dlaczego (S13b).
- **Rozwiązanie:** wznowienie zawsze z miejsca przerwania; bloki reklam na pasku + w trakcie reklamy przycisk „Pomiń reklamę” z fokusem; w nagłówku „Z ARCHIWUM · wczoraj 21:00–22:00 · jeszcze 6 dni”; przy oglądaniu z opóźnieniem żółty pasek „−41 min” + słowami, co to znaczy („oglądasz od początku”, „1 min za transmisją”), pasek z pozycją i krawędzią „NA ŻYWO”, pierwszy przycisk „Na żywo”; po nim od razu plakietka NA ŻYWO. Koniec programu według przewodnika = koniec oglądania: karta „Co dalej” (następny program z archiwum · „Wróć na żywo”); licznik nigdy nie większy niż długość programu. Program bez archiwum: OK pokazuje „Ten kanał nie ma archiwum — ten program można było obejrzeć tylko na żywo” + „Oglądaj kanał teraz”.
- **Makieta:** N07, N08. **DS: zmiana Z-26** — `NInput seek ads` (bloki reklam), token `ad-segment`.

### 11. Opis programu i przypomnienia: główny przycisk zależy od czasu (waga 1–2)
- **Problem:** fokus startuje na „Przewodnik” (wstecz); „Oglądaj z archiwum” i „Oznacz obejrzane” przy programie, który jeszcze się nie zaczął; opis innego programu ucięty „k…”; w „Odkrywaj” OK otwiera szczegóły zamiast odtwarzania (S05, S10). Przypomnienia o CSI (AXN, 17:10) tester nie zauważył, choć patrzył na ekran co 12–20 s (S24). Nagranie ekranu potwierdziło przyczynę (S24b): okienko „Za chwilę: Fakty o świecie · TVN 24 BiS · 18:30” było na ekranie tylko 18:27:00–18:27:10 — małe, w prawym górnym rogu, bez przycisku (nie da się z niego przełączyć). Test w trakcie oglądania (S24c) przerwało przełączenie projektora na HDMI 1 o 18:57:05, przed spodziewanym okienkiem — zostaje nierozstrzygnięty. Z kodu: pętla przypomnień nie sprawdza, czy aplikacja jest na ekranie, więc przypomnienie, które wypadnie, gdy na projektorze jest inne źródło albo inna aplikacja, zostaje skasowane bez pokazania. Potem aplikacja sama skasowała przypomnienie, stąd przycisk znów „Przypomnij mi”. Działa tylko przy otwartej aplikacji. „Przypomnij mi” jest tylko na stronie programu otwieranej długim OK w siatce (w menu kanału go nie ma), potwierdzeniem jest sama zmiana przycisku, listy przypomnień nie ma; dla trwającego programu fokus startuje na „Oglądaj z archiwum” (S24).
- **Rozwiązanie:** trwa → „Oglądaj na żywo” (fokus) + „Od początku”; później → „Przypomnij mi” (fokus) + „Oglądaj kanał teraz”; minął z archiwum → „Oglądaj” + „jeszcze N dni”; minął bez archiwum → „Nie da się już obejrzeć” + następna emisja. Bez „Oznacz obejrzane”. Przypomnienie: „Przypomnij o następnym programie” także w menu „Więcej” kanału; po ustawieniu komunikat „Przypomnę 2 minuty przed startem”; okno przypomnienia 2 min przed startem, także w trakcie oglądania innego kanału (OK = przełącz, Wstecz = zostań). Okno zostaje do startu programu albo do naciśnięcia, jak istniejące już okno „Zaczyna się Twój program”. Przypomnienie znika z listy dopiero po reakcji widza. Gdy aplikacji nie ma na ekranie (inne źródło, inna aplikacja), okno pokazuje się zaraz po powrocie: „Przegapiłeś: Fakty, 19:00” + „Oglądaj z archiwum”. Lista w Ustawieniach → Przypomnienia.
- **Makieta:** N11, N11b, N14, N22 (przypomnienie), N18. **DS:** istniejące (`NHero detail`, `NButton haze`, `NContentBlock toast`).

### 12. Błędy i puste stany prostym językiem (waga 2)
- **Problem:** „Uszkodzony strumień lub nieobsługiwany kodek”, „zostanie pominięty przy przełączaniu przez 24 godziny”, „Dodaj listę M3U lub konto Xtream w źródłach”, „Te kanały nie mają jeszcze programu EPG”; w opcjach kanału „Dopasuj przewodnik EPG ch854”, „catch-up”, „Archiwum 7 dni”, „Widok kinowy”, „Skróty pilota (Live TV)”; pierwsze Wstecz w oknie błędu i w oknie opcji kanału nie działa. (S03, S05, S09, S10, S12)
- **Rozwiązanie:** każdy komunikat: co się stało · czy to wina telewizora · co zrobić (2–3 przyciski); słownik (sekcja „Słownik” niżej): EPG → „przewodnik”, catch-up → „archiwum”, źródło/M3U/Xtream → „lista kanałów od dostawcy”; Wstecz zawsze za pierwszym razem. Brak internetu ≠ zepsuty kanał.
- **Makieta:** N10, N19, N24. **DS:** istniejące.

### 13. Ustawienia: krótka lista słowami widza, technika za jednym wierszem (waga 2)
- **Problem:** tytuł „Ustawienia Live TV i :ext”, ok. 30 pozycji na 4 ekranach, przewijanie po jednej; na górze blok „RAM: MID_RAM, PSI, WAL, FTS4 EPG, Tidy View”, dalej „AdSkip v2.1, HIGH/LOW”, „Silnik :ext”, „iptv-org/KE/EPG.OVH”, „Podgląd wideo w przewodniku (640×360)”; przyciski „Dodaj / odśwież EPG.OVH”, „Przebuduj grupy Tidy View” obok zwykłych przełączników, bez ostrzeżenia; na tym ekranie brak rozmiaru tekstu, napisów i PIN-u. (S14)
- **Rozwiązanie:** 5 grup: Kanały i programy · Wygląd i dźwięk · Bezpieczeństwo · Pomoc · Dla zaawansowanych; każdy wiersz z obecną wartością po prawej; wszystko techniczne (pamięć, źródła rozpiski, przebudowa grup, klasyczny wygląd) za jednym wierszem „Ustawienia techniczne” na końcu; czynności, które coś przebudowują, pytają przed startem.
- **Makieta:** N18. **DS:** istniejące (`NCollection settings`, `NListRow setting/header`).

### 14. „Dziś” i „Odkrywaj” — połączyć ze startem i przewodnikiem (waga 2)
- **Problem:** „Dziś” = przewodnik z paskiem dni i pustym panelem; „Odkrywaj” = filtry „Dostępność”, „Typ: Wszystkie”, treści po hiszpańsku/francusku, opisy po angielsku z plakatem innego programu. (S10)
- **Rozwiązanie:** usunąć obie pigułki; ich zadania przejmują rzędy startu (N01b) i wybór dnia w przewodniku (N02); dane z innych języków za filtrem „Kraj i język”.
- **Makieta:** N01b, N02, N17.

### 15. Czytelność z 3 m (waga 2)
- **Problem:** ucięte tytuły („Serwis informacyjny, Pr…”, „Krop… 20:00”, „Estonia: Katastrofa na mor…”) i chipy; na zrzutach 960 px (= dp sceny) wiele tekstów ma 9–11 dp, czyli mniej niż najmniejszy rozmiar w DS (12): godziny w siatce, podpisy kart i „Wznów · 44:25”, „Emisja programu dostępna do…”, „Opóźnienie −01:00”, „INFORMACJE O PROGRAMIE” (10 dp kapitalikami), drugie zdania w oknie błędu, podpisy w Ustawieniach; szare „Brak programu TV” na ok. 90% siatki; dolny pasek z opisem nachodzi na ostatni wiersz siatki (tekst na tekście); nakładka zasłania paski stacji, podgląd zasłania zegar; Główna ok. 30, Szukaj ok. 40 elementów naraz. (S01–S05, S08, S10, S11, S14; `PARTIA3-spojnosc.md`)
- **Rozwiązanie:** tylko skala DS: najmniej 14 dp dla wszystkiego, co widz ma przeczytać (12 dp wyłącznie na meta obok większego tytułu), godziny w przewodniku 14 dp; tekst na obrazie zawsze na ciemnym przejściu z kontrastem ≥ 4,5:1; tytuł w 2 liniach bez ucinania; jedna linia meta (stan · godziny · kanał · do końca); opis elementu z fokusem w stałym miejscu nad treścią, nigdy na siatce; nakładka tylko na dole; zegar zawsze widoczny; mniej elementów naraz (pkt 4, 7, 8).
- **Makieta:** N01, N02, N05, N12. **DS:** istniejące (typografia DS, `lines`, `NNavigation top-actions clock`).

### 16. Długie OK i MENU: zawsze „Więcej” (waga 2–3)
- **Problem:** nic nie mówi, że długie OK otwiera opcje (S07); na kanale i na programie otwiera to samo okno „Opcje: kanał”, bez opcji programu (S16); w odtwarzaczu długie OK działa jak zwykłe OK (pauza), a MENU nic nie robi (S20).
- **Rozwiązanie:** długie OK i MENU wszędzie otwierają „Więcej” dla tego, co ma fokus (kanał, program, kafelek, odtwarzacz); podpowiedź pod opisem na starcie („przytrzymaj OK — więcej”) i ta sama treść w przycisku „Więcej” w odtwarzaczu.
- **Makieta:** N01, N05, N14.

### 17. Wyjście, dzieci, PIN, brak sieci (waga 2)
- **Problem:** okno „Wyjść z aplikacji?” z fokusem na „Zostań” jest dobre, ale z głębi listy jedno Wstecz od razu o nie pyta, jego tekst odwołuje się do nazw klawiszy („Naciśnij Wyjdź… lub Wstecz”), a po HOME fokus wraca na „Szukaj” zamiast tam, gdzie był (S15). „Dla dzieci” to tylko filtr — jeden ruch do wszystkich kanałów; PIN-u nie ma na ekranie Ustawień (S19, S14).
- **Rozwiązanie:** okno wyjścia zostaje; Wstecz w liście najpierw na górę, dopiero tam pytanie; tekst bez nazw klawiszy; po HOME fokus tam, gdzie był. „Tryb dla dzieci” w Ustawieniach (tylko kanały dla dzieci, wyjście PIN-em); kanał z PIN-em od razu z klawiaturą (cyfry pilota działają); brak internetu sam próbuje ponownie.
- **Makieta:** N20, N18, N23, N24. **DS:** istniejące (`NOverlay dialog`, `NCollection keys`, `NListRow setting`).

### 18. Lista kanałów bez szarpania (waga 2)
- **Problem:** przy przewijaniu listy „Wszystkie” w dół ginie 30% klatek (90. percentyl 28 ms przy normie 16 ms). Lista skacze, choć fokus nadąża. Siatka w bok jest płynna: 1,6% (S21).
- **Prawdopodobna przyczyna (z kodu, niezmierzona):**
  - Każde ▼ zmienia wspólny stan ekranu (wybrany kanał i program). Czyta go każdy widoczny wiersz i podgląd, więc przy każdym naciśnięciu przerysowuje się wszystko.
  - Ok. 80 ms później aplikacja wczytuje program dla nowych wierszy, od razu z opisami i z okna wielu godzin. Wpisuje go do jednej wspólnej mapy, więc wszystkie wiersze przerysowują się drugi raz, w trakcie przewijania.
  - Miejsce w kodzie: `NuvioLiveTvScreen.kt` (`selectedChannel`, `rowGuides`, `loadGuideRow(…, withDescription = true)`).
- **Rozwiązanie:**
  - Wiersz przerysowuje się tylko wtedy, gdy zmienia się on sam.
  - Program dla wierszy wczytywany z wyprzedzeniem (ekran w przód) i bez opisów. Opis wczytywany tylko dla programu z fokusem.
  - Cel jak w siatce: poniżej 5% zgubionych klatek na JMGO. Pomiar tym samym przebiegiem (25 × ▼, `dumpsys gfxinfo`).
- **Makieta:** nie dotyczy. **DS:** nie dotyczy.

### 19. Przewodnik: program zawsze na swojej godzinie (waga 1)
- **Problem:** na części kanałów kafelki w siatce nie stoją na swoich godzinach, a ten sam program bywa dwa razy. BBC Earth: „Życie na pustkowiu 7” leci 17:40–18:40 (tak pokazał odtwarzacz po OK), w siatce stoi na ok. 17:50–18:50, a w oknie od 17:00 nawet na 18:20. Za nim drugi kafelek „Życie na pustkowiu” z tą samą godziną 17:40 — w miejscu, gdzie naprawdę leci „Szlakiem wulkanów”. Tak samo 13 Ulica, AXN, AXN Spin, Ale Kino+ (przesunięcia od 10 min do ponad 2 h: „Nowa fala” z 18:00 stoi na 20:10). Pani Ewa szuka „co leci o 20:00” i trafia na program z 19:00 albo nie widzi tego, który właśnie leci (S13b).
- **Przyczyna (z kodu):** `EpgGuideRow` w `NuvioLiveTvScreen.kt` stawia kafelki jeden za drugim (`Row`, odstęp 4 dp). Szerokość = długość programu, ale co najmniej 48 dp. Gdy przewodnik ma dwa wpisy na tę samą godzinę (z dwóch źródeł: z numerem odcinka i bez) albo bardzo krótkie programy, wszystkie następne kafelki przesuwają się w prawo. Przerwa między programami jest liczona tylko do przodu, zakładka nigdy.
- **Rozwiązanie:**
  - Miejsce kafelka liczone z jego godziny (od lewej krawędzi okna), nie z poprzedniego kafelka. Bardzo krótki program = wąski kafelek bez tytułu (tytuł w opisie nad siatką po fokusie).
  - Wpisy nakładające się w czasie łączone przy wczytaniu w jeden: wygrywa ten z numerem odcinka i opisem.
  - Sprawdzenie: dla 20 losowych kanałów program pod czerwoną linią „teraz” = program w odtwarzaczu po OK.
- **Makieta:** N02, N25 (stany komórki). **DS:** istniejące (`NEpgGrid`, `NEpgCell`).

## Co już jest w kodzie — do podłączenia
Części rekomendacji nie trzeba pisać od zera. Kod jest w tej aplikacji (bez wejścia w interfejsie) albo w forku Nuvio. Szczegóły: `STRUKTURA-APLIKACJI.md`, § 3 i § 7 („poz.” = wiersz tabeli § 7.1).

| Pkt | Co jest | Gdzie | Uwagi |
| --- | --- | --- | --- |
| 2 | baner przy zmianie kanału: numer, nazwa, teraz / potem, parametry obrazu | fork: `ui/reshaped/livetv/LiveTvPlayerOverlay`, `LiveTvStreamDetails` (poz. 1) | tu pasek z nazwą, bez numeru, widać tylko wtedy, gdy był już na ekranie |
| 5 | lista kanałów w odtwarzaczu | tu: „Szybka lista kanałów” (przytrzymane ▲ albo Opcje); fork: lista z kategoriami i ramówką kanału (poz. 2) | dziś tylko nazwa i kategoria, bez programu |
| 7 | lista grup „Pokaż kanały”, ukrywanie i kolejność grup | tu: panel „Filtry grup playlisty” (`NuvioChannelFiltersPanel`) — nic go nie otwiera; fork: poz. 3 | |
| 7 | filtr języka | fork: słownik przedrostków list i filtr języka (poz. 9) | tu tylko kraj |
| 4 | rząd „Teraz na Twoich kanałach” | fork: „Twoje kanały” = oglądane ≥ 3 razy w 14 dni (`fork/tv/Following`, poz. 5) | tu zostało obserwowanie seriali po 2 odcinkach i nawyki (`NuvioHabitEngine`) |
| 4, 16 | „Usuń z Oglądaj dalej” | fork: usuwanie z historii (poz. 10) | |
| 6 | przewodnik bez pustych wierszy na górze | fork: kanały bez programu na końcu grupy (poz. 6), automatyczny przewodnik epg.ovh dla polskich kanałów (poz. 7) | |
| 8 | szukanie głosem | fork: `fork/voice` (poz. 16) | luka DS: brak ikony mikrofonu |
| 11 | okno przypomnienia z przyciskami | tu: okno „Zaczyna się Twój program” (`NuvioDialogOverlay`: „Przełącz teraz” / „Zamknij”, fokus na pierwszym) | dziś przypomnienie to 10 s napisu bez przycisku |
| 11 | strona programu: inne emisje, „Obserwuj”, „Obejrzyj teraz w VOD” | tu: panel programu (`NuvioProgrammePanel`) — nic go nie otwiera | |
| 13, 14 | jedno ustawienie mniej | tu: „Widoczność półek w Odkrywaj” nic nie zmienia (ekran Odkrywaj go nie czyta) | usunąć razem z pigułką „Odkrywaj” |
| 17 | tryb dla dzieci z PIN-em, blokada przypadkowego wyjścia | fork: profile z PIN-em (poz. 20), 5 × Wstecz → menu z PIN-em (poz. 19) | |
| 4 | rząd „Moja lista” (jeśli projekt go przewidzi) | tu: dane „Moja Lista” są, wejścia brak | |

## Słownik — jedna nazwa na jedną rzecz
Dziś ta sama rzecz ma 3–5 nazw albo znaków (pełna tabela: `PARTIA3-spojnosc.md`). W całej aplikacji i w makiecie:

| Dziś | Jedna nazwa |
| --- | --- |
| archiwum, catch-up, „Emisja programu dostępna do…”, „Archiwum 7 dni”, „Poprzednie odcinki” | „Z archiwum” + „jeszcze N dni” |
| LIVE, czerwona kropka bez tekstu, „Teraz” w różnych znaczeniach | „Na żywo” (kropka tylko obok tekstu); „Teraz” tylko jako skok w przewodniku |
| ulubione jako „+”, ✓, serce, chip „Ulubione 2” | „Ulubione” + gwiazdka; ✓ tylko „wybrane / teraz oglądasz” |
| „Wznów · 44:25”, „Ostatnie”, „Obserwowany”, „Nowy” | rząd „Oglądaj dalej”, przycisk i plakietka „Wznów” |
| EPG, ramówka, rozpiska, „Pełna ramówka i archiwum”, „Programy EPG (5)” | „Przewodnik” (w Ustawieniach „Dane przewodnika”) |
| „Opóźnienie −01:00” | „−1 min” + słowami „1 min za transmisją”, przycisk „Na żywo” |
| „Audio”, „Audio i napisy”, karty Audio / Napisy / Opcje | „Dźwięk i napisy” |
| „Opcje: Biznes24”, „Informacje o kanale”, długie OK bez podpowiedzi | „Więcej” (+ „przytrzymaj OK — więcej”) |
| „Niedostępny”, „nie odpowiada”, „Uszkodzony strumień lub nieobsługiwany kodek”, „zostanie pominięty” | „Ten kanał teraz nie działa” + co zrobić |
| „Brak programu TV”, „Te kanały nie mają jeszcze programu EPG”, „Brak pasujących programów w tej sekcji” | „Brak opisu programu — OK, aby oglądać”; w szukaniu „Nic nie znaleziono dla »…«” |
| pigułka „Dziś” (zmienia się w „Wczoraj”) i dzień „Dziś” | pigułka znika; Wczoraj · Dziś · Jutro tylko jako dzień w przewodniku |
| M3U, Xtream, źródło, QR, EPG.OVH, iptv-org | „Lista kanałów” (od dostawcy); reszta w „Dla zaawansowanych” |
| „Reklamy: 4”, AdSkip, HIGH/LOW | bloki reklam na pasku + „Pomiń reklamę”; ustawienie „Reklamy w archiwum” |
| Live TV, Tidy View, VOD, :ext | „Telewizja”, „Łączenie powtórzonych kanałów”, „Filmy i seriale”; reszta ukryta |
| daty „niedz. 6”, „sob. 05.12”, „06.12 19:45” | „wczoraj 21:00”, „sob. 5.12, 19:45” — zawsze dzień tygodnia + data |
| „S1 · O17”, „S27E1741”, „S11 · O745” | „sezon 11, odcinek 745” |

## Pilot — jeden przycisk, jedno znaczenie
| Przycisk | Dziś (S01–S20) | Wszędzie tak samo |
| --- | --- | --- |
| OK | lista: oglądaj; odtwarzacz: pasek, a drugie OK = pauza (fokus na Pauzie) | lista: oglądaj; odtwarzacz: nakładka z fokusem na „Kanały”, pauza świadomie |
| długie OK | lista: okno „Opcje” albo strona programu; odtwarzacz: jak OK | zawsze „Więcej” dla tego, co ma fokus |
| MENU | odtwarzacz: nic | jak długie OK |
| INFO | czytelny panel o programie (dobry); nie znika po zmianie kanału | jak dziś; po zmianie kanału baner zamiast panelu |
| Wstecz | działa za pierwszym razem (poza oknem błędu i „Opcje”); w odtwarzaczu pierwsze Wstecz otwiera nakładkę, dopiero drugie wychodzi (S21), a zaraz po starcie kanału trzeba 3 × Wstecz (S21b); z głębi listy od razu „Wyjść?” | zamyka warstwę; w odtwarzaczu bez nakładki od razu wraca do listy; w liście najpierw na górę; na starcie pytanie z „Zostań” |
| cyfry | odtwarzacz: przełącza po 1 cyfrze, bez numeru; przewodnik: nic | numer kanału na ekranie, 2 s na kolejną cyfrę; odtwarzacz przełącza, przewodnik przenosi fokus |
| CH+ / CH− | odtwarzacz: kanał (1,4–3,3 s czarnego ekranu); przewodnik: strona ok. 6 kanałów | odtwarzacz: kanał z banerem od razu; przewodnik: strona — numery pokazują, gdzie jestem |
| ▲ / ▼ w odtwarzaczu | głośność | zmiana kanału jak CH±; głośność tylko klawiszami głośności |
| ◄ w odtwarzaczu | cofa o ok. 1 min, „Opóźnienie −01:00” | cofa, a na pasku słowami „1 min za transmisją” i przycisk „Na żywo” |

## Design system Niunia — zmiany zrobione (2.6.0, w `nuvio-tv-interface`, niezacommitowane)
- **Z-24** `NPlayerControls` / `NNavigation channel-switch` `number` — numer kanału nad nazwą (label 16/22, text-70).
- **Z-25** `NEpgCell archive` + stan minionego programu z `NEpgGrid now`; nowy token `text-56` (ref) → `comp.epg.past-text`.
- **Z-26** `NInput seek ads` — bloki reklam; nowy token `ad-segment` → `comp.seek.ad`.
- Opisy: `ZMIANY-DO-WDROZENIA.md` (Z-24…Z-26), `design-system/CHANGELOG.md` 2.6.0, README trzech komponentów (generowane z `build-docs.py`). `rebuild/sync.py`: 64 błędy lint w głównej makiecie to brakujące lokalnie obrazy innych ekranów (Awards*, Studio, Library*…), istniały wcześniej.

## Luki w DS (do decyzji, nie zmieniane)
- `ProgrammeTile` ma prop `time`, ale go nie rysuje (tylko w aria-label) — w makiecie godzina/„jeszcze N dni” trafia do plakietki `badge`; lepiej: czas emisji w podpisie kafelka.
- Komunikat z jednym przyciskiem i fokusem (przypomnienie, „Pomiń reklamę”) — `NContentBlock toast` jest dziś „bez fokusu” (Z-22); makieta N22 kładzie w nim `NButton` — potrzebna decyzja, czy toast może brać fokus.
- `QrPanel` jest w spisie presetów, ale paczka nie ma kodu QR — przy pierwszym uruchomieniu dane od dostawcy wygodniej wpisać telefonem.
- Brak ikony mikrofonu (szukanie głosem).
- `NListRow` nie ma miejsca na numer kanału (makieta: „2 · TVN” w etykiecie).
- Brak wskaźnika pozycji na długiej liście („12 z 812”) — w makiecie N16 zastępują go numery kanałów i zdanie nad siatką; przy setkach kanałów warto dodać wariant `NIndicator` (np. `kind="position"`).

## Nie sprawdzono / do pomiaru
- „Pełne ustawienia systemowe OwnTV” (S14) — wejście zablokowały uprawnienia w teście; PIN, rozmiar tekstu i język mogą być tam.
- Biblioteka filmów i seriali z odcinkami i „następnym odcinkiem” (S18) — poza „Odkrywaj” nie znaleziona; sprawdzono tylko seriale na żywo.
- Prawdziwy błąd strumienia (S13) — kanał „Niedostępny” zagrał; działanie ↺ „od początku” na żywo (S11).
- Przypomnienia: okno potwierdzone nagraniem (S24b, 10 s, potem znika); w trakcie oglądania — nierozstrzygnięte, bo o 18:57:05 ktoś przełączył projektor na HDMI 1, zanim okienko miało się pojawić (S24c, `PARTIA4.md`); do powtórzenia. Niesprawdzona utrata sieci (S25): test wymaga wyłączenia Wi-Fi na projektorze — czeka na zgodę właściciela.
- Skutki testów: w „Wznów” zostały karty „Fakty” (TVN), „Fakty” (TVN 24 BiS) i „Ranking Mazura” — aplikacja nie pozwala ich usunąć (S16). 13 Ulica jest w ulubionych (w S12 przypadkowe OK na przełączniku; stan po teście sprawdzony na liście). Strefa czasowa JMGO: Europe/Warsaw (zmieniona na początku audytu).
- Granica archiwum: przewodnik nie sięga tak daleko wstecz (9 dni: same „Brak programu TV”, S06b), więc nie widać, co aplikacja pokazuje za granicą. Przygaszenie programów kanałów bez archiwum jest (S13b).
- Dzisiejszy przewodnik był pusty w czasie partii 4 (ok. 18:45 „Brak programu TV” na wszystkich kanałach w Ulubionych), wczorajszy jest — prawdopodobnie przewodnik nie odświeżył się dziś; przyczyny nie sprawdzono.
- Wpisywanie tekstu z adb nie działa w polu Szukaj (literówki sprawdzone strzałkami).
