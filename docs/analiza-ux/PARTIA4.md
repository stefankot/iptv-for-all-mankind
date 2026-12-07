# PARTIA 4 — urządzenie JMGO, 07.12.2026, od 18:11 (przypomnienia S24b/S24c, TTFF S21b, reszta planu partii 4)

Aplikacja `pl.iptv.owntv` 99.99.99, ekran główny = przewodnik. Narzędzia: `k.sh` (klawisze + zrzut + fokus), `ttff.sh` (czas do dźwięku), `adb shell screenrecord` (ciągłe nagranie 960×540, klatki przez ffmpeg).

## S24b / S24c — przypomnienia
Przebieg: Informacje → TVN 24 BiS → „Fakty o świecie” 18:30 → długie OK → strona programu → ↓ → → (fokus sprawdzany przed OK) → OK „Przypomnij mi” (18:13). To samo dla „Fakty” 19:00 (18:14). Potwierdzenie: przycisk zmienia się na „Przypomnienie ✓”, w siatce dzwonek przy programie (S24b-05, S24b-06). Komunikatu nie ma.
- S24b: ekran główny, bez naciśnięć, nagranie 18:26:30–18:29:30 (okno według kodu: od 18:27:00, sprawdzanie co 30 s, 10 s na ekranie).
- S24c: w trakcie oglądania innego kanału (BBC Earth na żywo, pasek schowany), nagranie 18:56:30–18:59:30.

**Wynik S24b (S24b-07, klatka z nagrania):** w prawym górnym rogu małe okienko z dzwonkiem „Za chwilę: Fakty o świecie · TVN 24 BiS · 18:30”, na ekranie 18:27:00–18:27:10 (10 s, klatki co 0,5 s). Nie ma przycisku ani fokusu, więc OK nic nie włącza. Po 10 s okienko znika i przypomnienie jest usuwane (kod: `NuvioIptvHost.kt`, pętla `dueReminder` → `delay(10_000L)` → `dismissReminder`). O 18:30 nic się już nie dzieje. W pierwszej próbie (S24) okienko zostało przegapione — przy oglądaniu z kanapy 10 s małym drukiem łatwo przeoczyć. Potwierdza pkt 11 na urządzeniu.

**Wynik S24c:** niżej (sekcja „S24c”).

Przy okazji (strona programu, S24b-04):
- [2] „Fakty o świecie” (TVN 24 BiS) ma opis obcego podcastu („Idea tego kanału jest taka… Świat Wciąga”) i dopisek „Serial · 2022”; „Fakty” — „Serial · 2026”. Dane z zewnętrznej bazy dobrane po samym tytule — pkt 3 („jedna prawda o programie”).
- [3] Program, który dopiero będzie: przyciski „Oglądaj z archiwum · Dodaj do ulubionych · Przypomnij mi · Oznacz obejrzane”, fokus na „Przewodnik” (potwierdza pkt 11).
- [3] Po Wstecz ze strony programu siatka zaczyna się od godziny tego programu (18:30); czerwonej linii „teraz” nie widać (S21b-01).

## S21b — czas do dźwięku (TTFF), 5 grup
| Kanał (grupa) | Czas | Uwagi |
| --- | --- | --- |
| TVN 24 BiS (Informacje) | 1,0 s | OK na trwającym programie |
| Canal+ Sport (Sport) | 1,1 s | OK na wierszu „Brak programu TV” |
| Discovery Science (Dokument i nauka) | 3,7 s | podgląd nad listą grał archiwum z 05:30, OK włączyło kanał na żywo (S21b-10, S21b-11) |
| BBC CBeebies (Dla dzieci) | 3,4 s | |
Razem z S21 (Canal+ Sport 2 1,2 s; Ale Kino+ 1,1 s; AXN 1,1 s; Adventure 3,7 s): 8 kanałów z 6 grup — 5 × 1,0–1,2 s, 3 × 3,4–3,7 s (powyżej 2 s, bez wskaźnika ładowania).

Problemy zauważone po drodze:
- [2] ▲ z siatki do chipów ląduje na chipie, który akurat jest nad fokusem (Seriale, Rozrywka), a nie na wybranym (Sport, Dokument i nauka). Chip przełącza listę samym fokusem, więc lista zmienia się bez OK (S21b-08, S21b-09).
- [2] Na pustej kategorii „Rozrywka” → z chipa przeniosło fokus na „Szukaj” u góry ekranu (skok fokusu).
- [3] Pierwsze ▼ z chipa „Dokument i nauka” trafiło na zapamiętany wiersz w środku listy (Discovery Science), nie na pierwszy.
- [2] Podgląd i dolny pasek przy wierszu „Brak programu TV” pokazują program z rana z archiwum („Mojo megawóz 05:25–05:35” przy 18:20, Discovery Science 05:30) — pkt 3.
- [3] Nazwa grupy dostawcy nad podglądem: „Trex: PL| SPORTOWE” — pkt 7.
- [2] Wyjście z odtwarzacza zaraz po starcie kanału (pasek widoczny): 3 × Wstecz (S21b-13); gdy pasek zdążył zniknąć: 1 × Wstecz.
- [—] Wstecz w przewodniku (okno czasu przesunięte) wróciło do „teraz” zamiast pytać o wyjście — dobre zachowanie, inne niż w S15.

## S18b — koniec programu w archiwum
Przebieg: Wczoraj → Informacje → TVN 24 BiS → „Fakty” 06.12 19:00–19:20 → OK (archiwum, czas do dźwięku 3,9 s; S18b-05) → przewinięcie pod koniec i oglądanie dalej.
- [1] Archiwum nie kończy się razem z programem. Obraz leci dalej (następny program, zegar stacji 19:20+), a pasek dalej pokazuje „Fakty · 19:00–19:20”, licznik „20:47 / 20:00” i pełny pasek postępu (S18b-07, S18b-08). Karta końca („Co dalej”) się nie pokazuje, bo strumień się nie kończy — pkt 10.
- [3] Plakietka „Reklamy: 1” bez wyjaśnienia, co znaczy (S18b-08).
- [3] Okno archiwum („Emisja programu dostępna do: 27.12 19:00 (zostało 20 d 0 godz.)”) widać dopiero w odtwarzaczu — pkt 10.
- [2] Dolny pasek przewodnika przy 13 Ulica w oknie 19:00 pokazuje „Stock Show 19:00–20:00”, a siatka w tym miejscu „Kasandra” (S18b-03); w S13b-02 ten sam pasek: „Niewidomy detektyw 04:00–06:40”. Pasek i siatka mówią co innego o tym samym kanale i godzinie — pkt 3.

## S06b — granica archiwum
Pasek dni sięga co najmniej do „sob. 28” (9 dni wstecz), ale tam we wszystkich wierszach jest „Brak programu TV” (S06b-01). Granicy archiwum nie widać, bo nie ma przewodnika tak daleko wstecz. Wyszarzenie programów jest — dla kanałów bez archiwum (Filmbox Action, S13b-03); dotąd w raporcie stało „brak wyszarzenia”.

## S13b — program bez archiwum
Przebieg: Wczoraj → Ulubione → Filmbox Action (kanał bez archiwum) → wyszarzony program „Czarownik i biały wąż” 06.12 18:05–20:00 → OK.
- [2] Fokusu na wyszarzonym programie prawie nie widać: zamiast białego tła kafelek robi się ciemniejszy niż sąsiednie (S13b-04; tło 44 zamiast 58 w skali 0–255), tylko opis u góry zdradza, co jest wybrane. Po powrocie ze strony programu ten sam kafelek miał już zwykły biały fokus (S13b-07) — raz widać, raz nie.
- [2] OK otwiera stronę programu tylko z przyciskami „Dodaj do ulubionych · Oznacz obejrzane” (S13b-05). Nie ma „Oglądaj” ani słowa, dlaczego: „Ten kanał nie ma archiwum — ten program można było obejrzeć tylko na żywo”. Pani Ewa nie wie, czy to awaria — pkt 9 i 10.
- [3] ▼ na stronie programu nic nie robi; sekcji „Informacje” na dole nie da się przewinąć pilotem (S13b-06).
- [1] **Nowe — siatka kłamie o godzinach.** Na części kanałów kafelki nie stoją na swoich godzinach. Przykład: BBC Earth, „Życie na pustkowiu 7” — OK włączył archiwum 17:40–18:40 (S13b-08), a w siatce kafelek stał na ok. 17:50–18:50, w oknie 17:00 nawet na 18:20 (S13b-07, S13b-09). Za nim drugi kafelek „Życie na pustkowiu” z tą samą godziną 17:40, w miejscu, gdzie naprawdę leci „Szlakiem wulkanów” (18:40). Tak samo 13 Ulica („Kasandra” i „Kasandra 10”, obie 18:00; drugi kafelek stoi na 20:00), AXN (dwa razy „CSI…” 19:05), AXN Spin (dwa razy „Instynkt mordercy” 19:00), Ale Kino+ („Nowa fala” 18:00 stoi na 20:10). Kanały bez powtórzonych wpisów (Filmbox Action, Polsat Cafe, AXN Black) wyglądają poprawnie.
  Przyczyna w kodzie: `EpgGuideRow` w `NuvioLiveTvScreen.kt` układa kafelki jeden za drugim (`Row` + odstęp 4 dp), szerokość = długość programu, ale co najmniej 48 dp. Programy nakładające się w czasie (ten sam program z dwóch źródeł, z numerem odcinka i bez) i programy bardzo krótkie przesuwają wszystkie następne w prawo; przerwę liczy się tylko „do przodu”, zakładki nie są cofane. Rozwiązanie: nowy pkt 19 w `WYNIKI.md`.
- [2] **Nowe — „Dziś” nad wczorajszą siatką.** Po Wstecz ze strony programu z wczoraj przycisk dnia pokazuje „Dziś”, a siatka dalej pokazuje „niedz. 6” (S13b-07). Kod: powrót ustawia okno na godzinę programu (`NuvioLiveTvScreen.kt`, blok `consumeReturnFocus("GUIDE")`: `winStartMs = snapHalfHour(...) - 30 min`), ale nie ustawia dnia (`dayOffset` zostaje 0). To samo tłumaczy S24b: „siatka zaczyna się od godziny programu”.
- Wstecz w przewodniku wróciło do „Teraz” — dziś wszystkie kanały mają „Brak programu TV” (S13b-10); wczorajszy przewodnik jest, dzisiejszego nie ma (przewodnik nie odświeżył się dziś).

## Inne z tej partii
- [2] US FOX 26 (Houston): czarny ekran z paskiem „Na żywo”, dźwięk po 4,9 s (S13b-01) — kolejny kanał powyżej 2 s bez wskaźnika ładowania (pkt 5).
- [3] Przycisk „ostatni kanał” w pasku odtwarzacza ma techniczną nazwę dostawcy: „US-P| FOX 26 (kriv) Houston” (S24c-02) — pkt 7.
- [2] Szybkie ▼▼▼ z górnego paska (bez czekania) zmieniło filtr i przeniosło fokus na „Szukaj” — fokus „przeskakuje”, gdy lista przeładowuje się w trakcie naciskania (pkt 7, 18).

## S24c — przypomnienie w trakcie oglądania (nierozstrzygnięte)
Przygotowanie: przypomnienie o „Faktach” (TVN 24 BiS, 19:00) ustawione o 18:14. O 18:45 włączony BBC Earth na żywo z przewodnika (S24c-02); pasek odtwarzacza schował się sam (S24c-03). Nagranie ekranu 18:56:29–18:59:29, bez naciśnięć.
- Do 18:57:00 na ekranie BBC Earth (reklamy), okienka nie ma — zgodnie z kodem (okno od 3 min przed startem).
- 18:57:00–18:57:05 ktoś pilotem otworzył panel systemowy projektora i przełączył źródło na HDMI1 (S24c-04). Od 18:57:05 projektor pokazuje HDMI 1, aplikacja jest w tle (na wierzchu systemowa `com.jmgo.tv/.TvActivity`, żadna aplikacja nie gra dźwięku — odczyt `dumpsys`). Od tej chwili nie naciskałem niczego na projektorze; skasowałem tylko swoje pliki z pamięci i zwolniłem blokadę.
- W tych 5 s okienka nie było. Pętla sprawdza co 30 s, a po pokazaniu przypomnienia w S24b (18:27:00) przesunęła się o 10 s: kolejne sprawdzenia wypadały o :10 i :40 każdej minuty, więc okienko wypadłoby ok. 18:57:10, gdy aplikacja była już schowana. Czy okienko pokazuje się nad odtwarzaczem — nierozstrzygnięte, do powtórzenia, gdy projektor będzie wolny.
- [1] Z kodu (niezmierzone): pętla przypomnień (`LaunchedEffect` w `NuvioIptvHost.kt`) nie sprawdza, czy aplikacja jest na ekranie. Przypomnienie, które wypadnie, gdy na projektorze jest inne źródło (HDMI) albo inna aplikacja, zostanie „pokazane” w tle i po 10 s skasowane — widz nie dowie się o nim wcale (pkt 11). Najpewniej tak stało się z „Faktami” o 18:57:10; sprawdzenie wymaga pilota (dane aplikacji niedostępne przez ADB: wersja nie jest debugowalna).
- Stan projektora po teście: wejście HDMI 1 (wybrane przez domownika), aplikacja w tle na odtwarzaczu BBC Earth, bez dźwięku.
