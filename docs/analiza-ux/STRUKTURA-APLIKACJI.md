# Aplikacja IPTV „Niunia” (`pl.iptv.owntv`) — struktura, funkcje, wyróżniki i braki względem forka (07.12.2026)

0 poprawek w aplikacji (sam opis). Źródła: kod, 22 ścieżki sprawdzone na JMGO 07.12 (S01–S21, S24) i kod forka NuvioFork.

**Po co ten plik:** to materiał wejściowy dla modelu, który ma od nowa zaprojektować optymalną strukturę aplikacji. Opisuje stan obecny i nie proponuje rozwiązań. Propozycje są tylko w starszej makiecie (pkt 9) i nie są wiążące.

**Zakres:** tylko interfejs „Niunia”, czyli to, co widz widzi po starcie aplikacji. Klasyczna część OwnTV jest celowo pominięta: dawne menu boczne, biblioteka filmów i seriali, nagrywanie, multiview, profile, sport i pełne ustawienia. Niunia ma do niej tylko 3 wyjścia w Ustawieniach (pkt 2.7).

**Źródła:**
- kod `iptv-owntv` (commit `d003b5e` z 07.12; moduły `ui-nuvio` i `ext`),
- audyt UX na JMGO z 07.12 (`WYNIKI.md`, `PARTIA1A/1B/2.md`, `PARTIA3-spojnosc.md`, `PARTIA3-urzadzenie.md` w tym folderze),
- fork `NuvioFork` (gałąź `aktualizacja-1205`, moduły IPTV),
- decyzje właściciela (`NuvioFork/plan/DECYZJE.md`, sekcje „IPTV / Live TV” i „Niunia”).

---

## 0. Najkrócej

- **Co to jest.** Telewizja z własnych list od dostawców IPTV (M3U, Xtream), z kilku list naraz: dziesiątki tysięcy kanałów, przewodnik (XMLTV) i archiwum do 7 dni, a u części dostawców 14–21 dni. Nie ma tu biblioteki filmów ani nagrywania, bo to klasyczna część.
- **Budowa.** 6 ekranów, odtwarzacz z 4 trybami i 3 poziomami nakładki oraz ok. 10 okien i paneli. Ekran startowy to przewodnik, nad którym są rząd kafelków i 14 filtrów.
- **Najmocniejsza strona: aplikacja myśli programami, nie kanałami.**
  - Rozpoznaje ten sam serial na wielu kanałach i w archiwum.
  - Sama szuka działającej kopii programu.
  - Omija reklamy w archiwum.
  - Uczy się, o której godzinie widz co ogląda.
  - Łączy w jeden kanał te same kanały od różnych dostawców i wybiera najszybszy.

  Zwykły odtwarzacz IPTV (np. TiviMate) tego nie robi. Operatorzy (Canal+, Polsat Box Go) mają podobne rzeczy, ale z własnych, czystych danych.
- **Najsłabsza strona: struktura i jakość danych.**
  - Wszystko jest na jednym ekranie startowym.
  - Czarne ekrany trwają do 35 s bez słowa.
  - Przewodnik ma dziury i niezgodne godziny.
  - Język bywa techniczny.
  - W tym interfejsie nie ma profili, PIN-u, dodawania źródeł, nagrywania ani powiadomień systemowych.
- **Strata po przejściu z forka.** Przy przenosinach z zakładki IPTV forka Nuvio do osobnej aplikacji zgubiło się ok. 20 funkcji (pkt 7), m.in.:
  - pasek z nazwą kanału przy przełączaniu,
  - ukrywanie grup kanałów dostawcy,
  - usuwanie pozycji z historii,
  - sterowanie głosem,
  - logo kanałów z epg.ovh,
  - automatyczny dodatkowy przewodnik.

  Kilka obecnych zachowań łamie też zapisane decyzje właściciela (pkt 7.3).

---

## 1. Warunki brzegowe (dla projektanta)

| Co | Stan |
| --- | --- |
| Widz | Pani Ewa, 50+, Warszawa, nietechniczna. Wieczorem ogląda wiadomości i seriale, czasem mecz. Nie zna słów EPG, catch-up, VOD, M3U. |
| Sprzęt | Projektor JMGO: Android 11, 32 bit, 3,7 GB RAM, obraz 1920×1080, oglądany z ok. 3 m. Docelowo także boksy z 2 GB RAM (Xiaomi TV Box S 3. gen., Onn 4K Pro). Najsłabsze urządzenie wyznacza limity. |
| Pilot | Strzałki, OK (krótkie i przytrzymane), Wstecz, Home. Na części pilotów także CH±, cyfry, INFO, GUIDE, MENU, 4 kolorowe, „ostatni kanał” i przyciski multimedialne. Brak myszki i dotyku. |
| Dane | Kilka list naraz (u właściciela 5 dostawców, ok. 99% wspólnych kanałów). W bazie do ok. 190 tys. kanałów, a w bibliotece VOD dostawcy ok. 160 tys. pozycji. Kilka przewodników XMLTV (od dostawców i epg.ovh). |
| Jakość danych | Przewodnik ma dziury: w audycie w kategorii „Informacje” program miał 1 kanał z 12. Archiwum bywa niestabilne (dawny pomiar: 4 z 14 prób). Adresy strumieni wygasają po 8–12 h. Część kont pozwala na 1 połączenie naraz. |
| Wygląd | Tylko komponenty Niunia DS 2.6.0 (organizmy, zagnieżdżone `x-import`) i kaskada tokenów ref → sys → comp. Luki DS trzeba zaznaczać, a najlepiej poprawiać sam DS. Opis: `NIUNIA-DS.md`. |
| Standardy ze zlecenia | Obraz < 2 s od OK. Reakcja fokusu < 100 ms. Zimny start < 4 s. Najwyżej 3 naciśnięcia do oglądania. Menu 4–5 pozycji z podpisami. „Oglądaj dalej” jako pierwszy rząd. Archiwum oznaczone razem z oknem dostępności. Skok „Teraz” w przewodniku. Wyszukiwanie odporne na literówki. WCAG 2.2 AA. Błędy prostym językiem i z akcją. Szkielety zamiast pustki. Mini-przewodnik bez zatrzymania obrazu. „Na żywo” jako powrót. „Od początku”. |

---

## 2. Obecna struktura — mapa ekranów

```
START (domyślnie) = PRZEWODNIK        [ustawienie: albo „Ostatnie” = Odkrywaj w trybie historii]
│ górny pasek: Szukaj · Dziś▾ · Odkrywaj · Ustawienia · zegar
│ pasmo górne: rząd kafelków  ⟷  (gdy fokus w siatce) opis programu + podgląd na żywo
│ chipy: Ostatnie · Ulubione · Wszystkie | do 11 kategorii | Kraj
│ siatka: kanały × godziny
│
├─ OK na kanale / trwającym programie ──► ODTWARZACZ (na żywo)
├─ OK na minionym programie z archiwum ─► ODTWARZACZ (archiwum)
├─ OK na przyszłym programie ───────────► STRONA PROGRAMU
├─ przytrzymane OK na kanale ───────────► panel „Opcje: <kanał>”
├─ Dziś▾ ───────────────────────────────► rząd wyboru dnia (od głębokości archiwum do kilku dni naprzód)
├─ chip Kraj ───────────────────────────► panel „Kraj i język kanałów”
└─ Wstecz ──────────────────────────────► okno „Wyjść z aplikacji?”
SZUKAJ ──── OK na kanale ► odtwarzacz · OK na programie ► archiwum albo strona programu
ODKRYWAJ ── biblioteka programów albo historia „Obejrzane” ── OK ► strona programu / odtwarzacz
STRONA PROGRAMU ── Oglądaj ► odtwarzacz · Wstecz ► ekran, z którego przyszło
ODTWARZACZ ── Wstecz ► ekran, z którego przyszło (fokus wraca na to samo miejsce)
USTAWIENIA ── w tym 3 wyjścia do klasycznej części OwnTV (poza zakresem)
Okna globalne: „Zaczyna się Twój program”, przypomnienie „Za chwilę: …”, okno wyjścia
```

Wstecz z Szukaj, Odkrywaj i Ustawień zawsze wraca do przewodnika. Z odtwarzacza i ze strony programu wraca tam, skąd program włączono, z fokusem na tym samym elemencie. Z przewodnika otwiera okno wyjścia. Home i powrót do aplikacji zachowują stan, a odtwarzanie samo wznawia się po ok. 0,65 s.

### 2.1 Przewodnik (ekran startowy)

**Górny pasek** ma 4 pigułki i zegar. Pigułki mają tylko tekst, bez ikon:
- **Szukaj**.
- **Dziś▾**: podpis to wybrany dzień (Dziś / Wczoraj / Jutro / data). Otwiera rząd chipów dni, od tylu dni wstecz, ile naprawdę ma archiwum, do kilku dni naprzód. „Wczoraj” i inne dni ustawiają przewodnik na 19:00.
- **Odkrywaj**.
- **Ustawienia**.

**Pasmo górne** (stała wysokość) pokazuje jedną z dwóch rzeczy.

Gdy fokus jest na kafelkach albo chipach, pokazuje rząd kafelków zależny od wybranego chipa:
- *Ostatnie*: karty „Wznów” (archiwum z zapamiętanym miejscem, ostatnie kanały). Pierwszy jest program oglądany zwykle o tej porze. Na końcu jest karta „Pełna historia – Wszystkie obejrzane”, która prowadzi do Odkrywaj w trybie historii.
- *Ulubione*: „Ulubione · Nowe i na żywo”, czyli odcinki obserwowanych programów na żywo i z archiwum.
- *Wszystkie* i kategorie: programy, które teraz lecą na kanałach z tej grupy.
- Puste stany mają teksty: „Historia oglądanych programów pojawi się tutaj”, „Dodaj programy do Ulubionych…”, „Te kanały nie mają jeszcze programu EPG”.

Gdy fokus jest w siatce, pokazuje:
- opis programu pod fokusem: znacznik (Na żywo / Archiwum / numer odcinka), kanał, godziny, tytuł i 3 linie opisu,
- po prawej podgląd kanału na żywo (520×288 dp, jeden dekoder). Podgląd startuje po 0,4 s postoju fokusu, a przy pełnym ekranie przechodzi w odtwarzacz bez przeładowania.

**Kafelek** (karta 16:9) ma:
- okładkę programu (TMDB / TVDB / Fanart / epg.ovh, a w ostateczności planszę z logo),
- kropkę statusu (czerwona = leci, zielona = w archiwum),
- znacznik jednym słowem: Nowy, Nowy odcinek, Nowe wydanie, Wznów, Wkrótce, Obserwowany,
- pasek postępu i opis „Wznów · mm:ss” albo „Znika za N h” (koniec okna archiwum).

**Chipy** (jeden rząd, przewijany):
- Ostatnie · Ulubione · Wszystkie,
- po separatorze do 11 kategorii z przewodnika: Informacje, Filmy, Seriale, Sport, Dokument i nauka, Rozrywka, Dla dzieci, Muzyka, Styl życia, Edukacja, Regionalne,
- na końcu chip „Kraj: Polska”, który otwiera panel kraju.

Kategorie bierze się z opisu programów w przewodniku, nie z grup na liście dostawcy. Sam fokus na chipie od razu filtruje rząd kafelków i siatkę, bez OK. Na JMGO ostatni chip był ucięty przy krawędzi ekranu.

**Siatka przewodnika:**
- Wiersz to kanał: logo, czysta nazwa, a przez 24 h po nieudanym starcie czerwone „Niedostępny”.
- Komórki to programy na osi czasu (okno ok. 2 h, krok pół godziny) z czerwoną linią „teraz”.
- Brak danych to jeden szary blok „Brak programu TV” na całą szerokość.
- ◄► przechodzi po programach, ▲▼ po kanałach.
- Nie ma skoku „Teraz”: powrót z wieczoru do teraz to ok. 6 × ◄.
- Nie ma skoku do litery ani do numeru kanału.

**Akcje:**
- OK uruchamia kanał na żywo, program z archiwum albo, dla programu w przyszłości, otwiera stronę programu.
- Przytrzymane OK na kanale otwiera panel opcji kanału.
- Przytrzymane OK na kafelku otwiera stronę programu albo menu kafelka (Odtwórz · Informacje · Obserwuj · Zamknij).
- MENU nic nie robi.

**Stany:**
- przy starcie szkielet przewodnika,
- przy braku kanałów: „Brak kanałów. Dodaj listę M3U lub konto Xtream w źródłach.” i przycisk „Dodaj źródło”, który prowadzi do klasycznej części,
- przy wczytywaniu: „Wczytuję program…”.

### 2.2 Szukaj

- **Po lewej:**
  - pole „Wpisz tytuł programu lub nazwę kanału”,
  - klawiatura ekranowa w kolejności alfabetycznej (6 × 5) z przyciskami Spacja, ⌫, 123/ABC i Wyczyść,
  - „Ostatnio szukane” (zostaje po restarcie, nie da się usuwać pozycji),
  - „Kategorie programów”: Film, Serial, Sport, Dokument, Fakty, Dla dzieci, Ulubione.
- **Po prawej** wyniki pojawiają się w trakcie pisania, w siatce 2 kolumn:
  - „Kanały (n)”,
  - „Programy EPG (n)” ze znacznikami Na żywo / Archiwum / Wkrótce.
- **Jak szuka.** Szuka w nazwach kanałów i w tytułach z przewodnika (baza tekstowa, dopasowanie od początku słów). Nie poprawia literówek, nie przeszukuje biblioteki VOD i nie ma wyszukiwania głosem.
- **OK:** na kanale włącza kanał. Na programie włącza archiwum albo, dla programu w przyszłości, otwiera stronę programu.
- **Koszt:** wpisanie „fakty” pilotem to 27 naciśnięć.

### 2.3 Odkrywaj (2 tryby)

- **Biblioteka programów.** Siatka dużych kart programów: na żywo, z archiwum i wkrótce.
  - Nagłówek: „Wybrane dla Ciebie na podstawie historii oglądania”.
  - Filtry: Typ (Wszystkie / Film / Serial / Program), Kategoria, Kraj, Rok, Ocena, Dostępność.
  - Znaczniki: Na żywo / Archiwum / Nowy / Wkrótce / Obejrzane.
  - Pusty wynik: „Brak pasujących programów w tej sekcji”.
- **Historia.** Otwierają ją karta „Pełna historia” albo ustawienie startu „Ostatnie”. To ta sama siatka, zawężona do obejrzanych („Obejrzane”). Osobne rzędy „Ostatnio oglądane kanały”, „Niedokończone z archiwum” i „Moja Lista programów” mają teksty w zasobach, ale ekran ich nie używa.
- **Akcje.** OK otwiera stronę programu albo odtwarzacz. Przytrzymane OK otwiera menu kafelka (Odtwórz · Informacje · Obserwuj · Zamknij).
- **Martwe ustawienie.** W Ustawieniach jest przełącznik „Widoczność półek w Odkrywaj” (7 półek), ale obecny ekran Odkrywaj go nie czyta.

### 2.4 Strona programu

- **Góra:**
  - przycisk „‹ Przewodnik” (wstecz),
  - tło lub plakat (z API okładek; po wejściu z odtwarzacza rozmyta ostatnia klatka),
  - typ i rok (Serial / Film / Program), tytuł,
  - kanał, data i godziny, kategoria, ocena ★, czas trwania, ograniczenie wiekowe, znaczniki S / AD / SL (napisy, audiodeskrypcja, język migowy),
  - opis.
- **Przyciski:**
  - „Oglądaj na żywo” albo „Oglądaj z archiwum”,
  - „Dodaj do ulubionych / W ulubionych” (obserwowanie programu),
  - „Przypomnij mi / Przypomnienie ✓”,
  - „Oznacz obejrzane / nieobejrzane”.
- **Rzędy:**
  - „Odcinki (Na żywo i Archiwum)” z chipami sezonów (Wszystkie / Sezon n) i ✓ przy obejrzanych,
  - „Najbliższe emisje”,
  - „Obsada i twórcy” (same nazwiska, bez zdjęć),
  - „Informacje”: Kanał, Kategoria, Kraj produkcji, Ograniczenie wiekowe, Czas trwania, Emisja, Archiwum N dni, Źródło metadanych.
- **Bogate dane** (TVDB / TMDB: oceny, obsada, opisy odcinków) dociągają się tylko dla otwartej strony.
- **Uwagi z audytu:**
  - fokus startuje na „Przewodnik” (wstecz), a nie na głównym działaniu,
  - przy programie w przyszłości jest „Oglądaj z archiwum”,
  - opis bywa od innego programu.

### 2.5 Odtwarzacz

**Tryby:**

| Tryb | Kiedy | Co widać |
| --- | --- | --- |
| Na żywo | po włączeniu kanału | czerwone „Na żywo”, kanał i godziny programu, pasek programu |
| Opóźnienie | po pauzie lub cofnięciu kanału na żywo | żółte „Opóźnienie −mm:ss”, przycisk „Na żywo” |
| Archiwum | program z przeszłości | „Archiwum”, „Emisja programu dostępna do: … (zostało …)”, „Reklamy: n” i żółte znaczniki reklam na pasku |
| Widok kinowy | z panelu „Opcje” | minimum elementów |

**Nakładka ma 3 poziomy:**
- **0** — sam obraz.
- **1** — pasek:
  - okienko logo ze strzałkami ▲▼,
  - status i tytuł,
  - rząd okrągłych ikon bez podpisów: pigułka „Poprz: <kanał>”, Od początku, Pauza/Odtwórz, Na żywo (przy opóźnieniu), Ulubione, Audio, Napisy, Informacje, Więcej,
  - pasek postępu.
- **2** — szczegóły z rzędami:
  - „Poprzednie odcinki”,
  - „Z archiwum · <kategoria>”,
  - „Ta sama kategoria · na innych kanałach”,
  - „Następny program”,
  - „Następny odcinek”.

**Pilot w odtwarzaczu:**

| Przycisk | Działanie |
| --- | --- |
| OK (obraz bez paska) | pokazuje pasek; drugie OK trafia w domyślny fokus na Pauzie, więc zatrzymuje kanał na żywo (audyt S02) |
| ◄ / ► (pasek ukryty) | przewijanie z przyspieszaniem 10 s → 15 → 30 → 60 → 120 → 300 → 600 s, podpowiedź „OK: skocz · Wstecz: anuluj” |
| przytrzymane ◄ / ► / ▲ / ▼ | legenda: „◄ Od początku · ► Następny · ▲ Lista · ▼ Szczegóły”; w kodzie ► to „Na żywo” (w archiwum pokazuje pasek) |
| ▲ / ▼ (pasek ukryty) | zmiana kanału; w archiwum tylko z przełącznikiem w Ustawieniach. Na JMGO (S04) ▲ pokazało suwak głośności — do sprawdzenia |
| CH+ / CH− | zmiana kanału; sam przycisk nie pokazuje paska. Nazwa kanału (bez numeru) jest widoczna tylko, gdy pasek był już na ekranie, np. przez 5 s po wejściu do odtwarzacza (S21). Dźwięk po 1,1–3,3 s (S04, S21), do tego czasu czarny obraz albo jeszcze stary kadr |
| ostatni kanał | poprzedni kanał |
| cyfry | skok „Kanał 12” |
| INFO / GUIDE | poziom 2; przytrzymane INFO otwiera legendę „Skróty pilota (Live TV)” |
| czerwony / zielony / żółty / niebieski | Napisy / Audio / Opcje / pasek (w legendzie „Odcinki”) |
| Wstecz | zamyka po kolei: przewijanie, wpisane cyfry, okna i panele, poziom 2 → 1 → pasek; gdy nic nie jest otwarte — wychodzi z odtwarzacza. Pasek widać przez 5 s po wejściu i po każdym naciśnięciu, więc często trzeba nacisnąć Wstecz dwa razy (S21) |

**Panele w odtwarzaczu:**
- „Audio i napisy”, z kartami Audio · Napisy · Opcje. Opcje to: Informacje o kanale, Informacje o programie, Widok kinowy, Szybka lista kanałów, Skróty pilota.
- „Szybka lista kanałów”, czyli mini-przewodnik. Jest schowany w Opcjach albo pod przytrzymanym ▲.
- „Opcje: <kanał>”, ten sam panel co w przewodniku.
- Panel „Informacje o programie”. Na JMGO nie znikał sam.

**Stany i karty:**
- **Ładowanie.** W DS jest nakładka ładowania, ale w audycie obraz był czarny przez 3,7 s (na żywo) i do 35 s (archiwum).
- **Błąd:**
  - tytuł „<kanał> nie odpowiada”,
  - przyczyna, jedna z 8: „Kanał chwilowo niedostępny”, „Utracono połączenie…”, „Nieprawidłowy lub wygasły link…”, „Kanał nie nadaje…”, „Tylko dźwięk…”, „Uszkodzony strumień lub nieobsługiwany kodek”, „Dekoder zajęty”, „Błąd sieci lub odtwarzacza”,
  - uwaga „Ten kanał zostanie pominięty przy przełączaniu przez 24 godziny”,
  - przyciski: Następny kanał (fokus) · Ponów · Lista kanałów.
- **Koniec programu z archiwum:** karta „Następny odcinek za N s” albo „Dalej na <kanał> za N s” i przycisk Odtwórz.
- **Pomijanie reklam w archiwum:** „Pomiń reklamy →”, „Od początku programu ←”, „Pominięto reklamy · Cofnij”, „Start programu za N s”. Za pierwszym razem pojawia się karta „Pomijaj reklamy – Archiwum z …”.
- **Oferta archiwum.** Po 15 s oglądania na żywo aplikacja szuka w tle wcześniejszej emisji tego samego odcinka. Gdy ją znajdzie, w prawym górnym rogu na 15 s pojawia się karta bez fokusu: można przejść do archiwum i przewinąć reklamy.

### 2.6 Okna i panele (pełna lista)

- „Wyjść z aplikacji?” (Wyjdź / Zostań, domyślnie Zostań).
- „Zaczyna się Twój program” (Przełącz teraz / Zamknij). Pojawia się, gdy w ostatnich 10 min zaczął się nowy odcinek programu obserwowanego albo oglądanego zwykle o tej porze i widz go nie ogląda.
- Przypomnienie „Za chwilę: <tytuł> · <kanał> · <godzina>” na 10 s, w prawym górnym rogu, bez przycisku; pojawia się od 3 min przed startem do 1 min po starcie, a po wyświetleniu aplikacja kasuje przypomnienie. Aplikacja sprawdza przypomnienia co 30 s i tylko wtedy, gdy jest otwarta, bez powiadomień systemowych. „Przypomnij mi” jest tylko na stronie programu (w menu kanału go nie ma), listy przypomnień nie ma. W teście S24 tester nie zauważył przypomnienia o programie 17:10 (patrzył co 12–20 s); nagranie w S24b potwierdziło okno 18:27:00–18:27:10 (3 min przed programem 18:30), potem znika. Pętla nie sprawdza, czy aplikacja jest na ekranie — przypomnienie wypadające, gdy na projektorze jest inne źródło, zostaje skasowane bez pokazania (z kodu). Zachowanie nad odtwarzaczem nierozstrzygnięte (S24c przerwane przełączeniem projektora na HDMI 1).
- „Opcje: <kanał>”:
  - znaczniki „Archiwum N dni” i grupa dostawcy,
  - przełącznik „Dodaj / Usuń kanał z ulubionych”,
  - „Pełna ramówka i archiwum” („Oglądaj minione audycje z catch-up”),
  - „Dopasuj przewodnik EPG” (Automatyczny / Bez przewodnika / lista przewodników z „Teraz: …”),
  - „Ukryj ten kanał”, „Pokaż wszystkie ukryte kanały (n)”.
- „Kraj i język kanałów”:
  - Wszystkie kraje, Ostatnio wybrane, lista z liczbą kanałów,
  - „Pokaż wszystkie kraje świata (n)”,
  - przełącznik „Tylko wybrany kraj”.

  Mimo tytułu nie da się wybrać języka.
- Panel programu: „Dostępne emisje (Live i Archiwum)”, „Obserwuj”, „Obejrzyj teraz w VOD” (gdy dostawca ma ten tytuł w bibliotece), znaczniki S / AD / SL. **Panel istnieje w kodzie, ale nic go nie otwiera.**
- Menu kafelka: Odtwórz · Informacje · Obserwuj · Zamknij.
- „Filtry grup playlisty” („Wyłączone grupy nie obciążają list ani wyszukiwarki”, „Pokaż wszystkie grupy”). **Panel istnieje w kodzie, ale nic go nie otwiera.**
- W odtwarzaczu: Audio i napisy, Szybka lista kanałów, Informacje o programie, Skróty pilota, błąd, karta końca, karty reklam, oferta archiwum.

### 2.7 Ustawienia (część Niunia)

Tytuł ekranu to „Ustawienia Live TV i :ext”. Na górze są wiersze techniczne:
- „Metadane: TVDB (…) · TMDB (…)”,
- „RAM: … · … / … MB wolne · PSI: …”,
- „Baza: … MB (WAL …) · FTS4 EPG: … wierszy”,
- „Grupy Tidy View: … kanałów · … VOD”.

Potem sekcje:
1. **Interfejs i dostępność:**
   - Podgląd wideo w przewodniku (640×360) — „Jeden dekoder — zwalniany przed pełnym ekranem”,
   - Ogranicz ruch,
   - Wysoki kontrast 7:1 (żółty fokus),
   - Ukryj wyniki sportowe (tryb anty-spoilerowy),
   - Tryb gościa (pauza historii oglądania),
   - Czyste nazwy kanałów (bez HD / VIP),
   - Kraj i język przewodnika,
   - Automatycznie obserwuj seriale po 2 odcinkach,
   - Przypomnienia o nadchodzących emisjach,
   - Przełączaj kanały CH± także w trybie archiwum.
2. **Pomijanie reklam:**
   - włącz (AdSkip v2.1),
   - przewijaj automatycznie, gdy wynik pewny (HIGH),
   - analiza czarnych klatek na granicy,
   - równoległe pobieranie (liczba).
3. **Widoczność półek w Odkrywaj:** 7 przełączników (Wznów oglądanie, Nowe i przegapione odcinki, Teraz na żywo, Dziś wieczorem 20:00–23:00, Dostępne w archiwum, Ulubione programy, Ulubione). Obecnie bez skutku (pkt 2.3).
4. **Uruchamiaj aplikację na:** Przewodnik albo Ostatnie.
5. **Silnik :ext i pamięć:** Tidy View (łączenie duplikatów kanałów), Przebuduj grupy Tidy View.
6. **Darmowe kanały (iptv-org / KE) i EPG.OVH:**
   - dodaj darmowe polskie kanały (iptv-org PL), kanały ze świata albo publiczne kanały startowe (KE Broadcasters),
   - dodaj lub odśwież przewodnik EPG.OVH: „Archiwum + Obsada” i „Oceny i Kategorie” (3. przewodnik, „Polska”, jest w kodzie, ale ekran pokazuje tylko 2).
7. **Narzędzia i źródła** — wyjścia do klasycznej części (poza zakresem):
   - Zarządzaj źródłami M3U / Xtream / QR,
   - Pełne ustawienia systemowe OwnTV,
   - Przełącz na klasyczny interfejs OwnTV.

   Tylko tędy można dodać listę kanałów.

---

## 3. Funkcje — pełna lista (tylko interfejs Niunia i silnik, z którego korzysta)

**Oglądanie na żywo**
- Start kanału jednym OK z siatki, kafelka albo wyników wyszukiwania.
- Podgląd przy fokusie przechodzi w pełny ekran bez przeładowania.
- Przełączanie kanałów: CH±, ▲▼, cyfry, „ostatni kanał”, pigułka poprzedniego kanału.
- Lista kanałów w odtwarzaczu (Szybka lista).
- Wyścig źródeł: ten sam kanał od kilku dostawców jest sprawdzany równolegle i startuje najszybsza kopia, z preferencją 4K > FHD > HD.
- Przy błędzie: 1 automatyczne ponowienie po 0,7 s (HTTP 502) albo przejście na inną kopię (404 / 403 / 410).
- Kanał, który nie ruszył, dostaje „Niedostępny” na 24 h i jest pomijany przy przełączaniu.
- Start kanałów bez klatek IDR (szybszy obraz na słabych strumieniach).

**Archiwum i cofanie**
- Pauza i cofanie na żywo (tryb Opóźnienie), „Od początku”, „Na żywo”.
- Przewijanie z przyspieszaniem.
- Programy z archiwum: z przewodnika wstecz, z kafelków, z Szukaj, ze strony programu, z rzędów w odtwarzaczu.
- Wznawianie archiwum z zapamiętanego miejsca.
- Okno dostępności: „dostępna do … (zostało …)”, „Znika za N h”.
- **Prawdziwa głębokość archiwum** (1–21 dni), sprawdzana raz na dobę dla każdego dostawcy; od niej zależą wybór dnia i opisy.
- **Wyścig emisji:** ten sam odcinek bywa w archiwum kilku kanałów; aplikacja pyta równolegle do 6 kopii i włącza pierwszą, która naprawdę odpowiada.
- Wszystkie formaty adresów archiwum: Xtream HLS / TS, Shift, Flussonic, Append, Default; najpierw serwer `hls.gd`.
- Karta końca: następny odcinek albo następny program za 10 s.

**Reklamy**
- **AdSkip v2.1 w archiwum.** Analizuje segmenty strumienia (klatki kluczowe, czarne klatki, „przerywniki”) i wykrywa koniec bloku reklam na początku programu.
- Znaczniki przerw reklamowych na pasku i licznik „Reklamy: n”.
- Przycisk „Pomiń reklamy” z „Cofnij”; tryb automatyczny tylko przy wysokiej pewności.
- Pamięć wyników dla kanału.
- **Oferta archiwum na żywo**, czyli przejście do wcześniejszej emisji, żeby przewinąć reklamy.

**Przewodnik i dane programów**
- Wiele przewodników XMLTV naraz, dopasowanie do kanałów; ręczny wybór przewodnika dla kanału albo „bez przewodnika”.
- Polskie kategorie z opisu programów (11).
- Dodatkowe dane z EPG.OVH: kadry, oceny, kraj, obsada, podtytuły.
- Okładki z kaskady: AIOMetadata → TMDB (pl → en) → Fanart → TVDB → kadr z przewodnika → plansza z logo; cel to ok. 80% kart z okładką.
- Strona programu z danymi TVDB / TMDB.
- **Tożsamość programu**: ten sam serial niezależnie od dopisków „(196)”, „S01E02”, „(powt.)”.
- Odcinki zebrane z anteny i archiwum, z sezonami.
- Znaczniki S / AD / SL wyciągane z opisów.
- Czyszczenie HTML i encji w tytułach.
- Pożyczanie programu „+1 / +2” dla kanałów przesuniętych w czasie bez własnego przewodnika.

**Odkrywanie i personalizacja**
- „Oglądaj dalej” / „Wznów” jako rząd.
- „Ulubione · Nowe i na żywo”.
- Biblioteka programów z 6 filtrami.
- Polecenia na podstawie historii.
- **Silnik nawyków**: zapamiętuje dzień tygodnia i porę oglądanych programów, wybija na pierwsze miejsce program oglądany zwykle o tej porze, a gdy taki program właśnie się zaczął, otwiera okno „Zaczyna się Twój program”.
- Automatyczne obserwowanie seriali po 2 odcinkach.
- Znaczniki „Nowy odcinek / Nowe wydanie”.
- W kodzie, ale bez wejścia w interfejsie: Moja Lista (programy z anteny) oraz „Obejrzyj teraz w VOD”, gdy dostawca ma ten tytuł w bibliotece.

**Wyszukiwanie**
- Kanały i programy z przewodnika w trakcie pisania (baza tekstowa FTS4).
- Ostatnio szukane, skróty kategorii.

**Kanały: porządek i źródła**
- Wiele list naraz (M3U, Xtream; Stalker w silniku).
- Łączenie duplikatów od różnych dostawców (Tidy View).
- Czyste nazwy kanałów: bez „PL:”, „Strong8K”, „HD”; jakość tylko do wyboru kopii.
- Preferowany kraj na górze list, opcja „tylko ten kraj”.
- Ukrywanie kanałów.
- Darmowe kanały iptv-org i KE; gotowe przewodniki EPG.OVH.

**Dostępność i komfort**
- Wysoki kontrast 7:1, ograniczenie ruchu, tryb anty-spoilerowy (ukrywa wyniki meczów w opisach).
- Tryb gościa (nie zapisuje historii).
- Okno wyjścia z bezpieczną odpowiedzią.
- Wznowienie po powrocie z Home.
- Legenda skrótów pilota.

**Pamięć i szybkość (silnik, niewidoczne dla widza)**
- Stronicowanie list w SQL, bez trzymania 190 tys. kanałów w RAM.
- Pamięć przewodnika do 8 MB.
- Zwalnianie RAM 45 s po wyjściu z telewizji.
- Regulator pamięci według fizycznego RAM i ciśnienia pamięci (PSI).
- Import list po kolei, najpierw kanały na żywo, z pominięciem niezmienionych plików (ETag / 304).
- Przyrostowy indeks wyszukiwania.
- Rozmycie tła liczone raz, statycznie (działa na Androidzie 11).

**Prywatność i diagnostyka**
- Hasła i tokeny dostawców zaszyfrowane w Android Keystore.
- Adresy i hasła wycinane z logów.
- Sterowanie przez ADB do testów (`UI_GOTO`, pomiary).
- W kodzie jest adapter kopii na Dysk Google, ale bez wejścia w interfejsie.

---

## 4. Co aplikacja zapamiętuje o widzu

- Ulubione kanały.
- Obserwowane programy (ręcznie i automatycznie).
- Moja Lista (dane są, wejścia w interfejsie brak).
- Historia: kanały, programy na żywo i z archiwum z miejscem zatrzymania.
- Stan obejrzenia odcinków (nieobejrzany / w trakcie / obejrzany; „zaczęty” to ≥ 30 s i < 90%).
- Nawyki (dzień tygodnia i minuta dnia).
- Przypomnienia.
- Ukryte kanały.
- Ręczne przypisania przewodnika.
- Preferowany kraj.
- Ostatnio szukane.
- Pamięć rzędów (żeby rysowały się od razu).
- Pamięć pomijania reklam.
- Miejsce powrotu fokusu.
- Ustawienia.

W tym interfejsie nie ma wyboru profilu:
- ulubione kanały należą do profilu ustawionego w części klasycznej,
- reszta (historia, obserwowane, nawyki, przypomnienia) jest wspólna dla urządzenia.

---

## 5. Pomiary i audyt (stan 07.12, szczegóły w `WYNIKI.md`)

| Miara | Wynik |
| --- | --- |
| Zimny start | pierwsza klatka (szkielet) po 1,0 s, treść po 3,6–5,1 s; ciepły start 0,22 s |
| Obraz po OK | na żywo pełny ekran 1,9 s, obraz ok. 4 s; archiwum 4,6–5,0 s; część archiwum nie rusza wcale, błąd po 20–25 s (czarny ekran do 35 s). Z listy „Wszystkie” dźwięk po 1,1–1,2 s na 3 z 4 kanałów, raz 3,7 s bez wskaźnika ładowania (S21) |
| Zmiana kanału CH± | dźwięk po 1,4–3,3 s (S04) i 1,1–1,7 s (S21); sam CH± nie pokazuje nazwy kanału |
| Płynność przewijania | siatka programu: 1,6% zgubionych klatek, płynnie; lista „Wszystkie”: 30% zgubionych klatek, 90. percentyl 28 ms — odczuwalne szarpanie (S21) |
| Przypomnienie | 10 s małego okienka w prawym górnym rogu, 3 min przed startem, bez przycisku, potem kasowane — potwierdzone nagraniem (S24b); nad odtwarzaczem nierozstrzygnięte (S24c) |
| Fokus | natychmiast |
| Naciśnięcia do celu | wznowienie: 1; kanał po nazwie: ok. 15; „co o 20:00”: 13–15; „wczorajsze Fakty”: 12–60; szukanie „fakty”: 27 + 6 |

**4 główne problemy z audytu:**
1. Czarne ekrany bez słowa.
2. Niespójne dane:
   - godziny programu niezgodne z zegarem,
   - „Wznów 362:00” dla kanału na żywo,
   - podgląd innego programu niż ten pod fokusem,
   - zdublowane karty.
3. Brak hierarchii na ekranie startowym: 4 pigułki, rząd kart, 14 chipów i siatka.
4. Język techniczny: RAM, FTS4, Tidy View, AdSkip HIGH/LOW, EPG ch854, catch-up, M3U, Xtream, kodek.

---

## 6. Na tle typowych aplikacji komercyjnych

Dla porównania są dwie grupy:
- **(A) komercyjne odtwarzacze IPTV na własne listy**: TiviMate, IPTV Smarters Pro, OTT Navigator, Televizo, Sparkle TV,
- **(B) aplikacje operatorów i serwisów z telewizją**: Canal+ online, Polsat Box Go, Player.pl, TVP VOD / TVP Stream, WP Pilot, Orange TV Go; za granicą YouTube TV, Apple TV, zakładka „Na żywo” w Google TV, Pluto TV.

Opis grup to wzorce typowe dla rynku, nie pomiar każdej aplikacji.

### 6.1 Zestawienie

| Cecha | Ta aplikacja (Niunia) | (A) odtwarzacze IPTV | (B) operatorzy |
| --- | --- | --- | --- |
| Punkt wyjścia | program (serial, odcinek, emisje) | kanał i grupa z listy | program i katalog operatora |
| Ekran startowy | przewodnik z rzędem kafelków i filtrami w jednym | lista grup albo siatka przewodnika; często kafle „TV / Filmy / Seriale” | „Główna” z rzędami (Oglądaj dalej, Na żywo, Polecane); przewodnik osobno |
| Nawigacja | 4 pigułki u góry bez ikon; „Dziś” to wybór dnia | menu boczne albo kafle | menu boczne lub górne, 4–6 pozycji z ikonami |
| Źródła | wiele list naraz, duplikaty łączone, wyścig najszybszej kopii | wiele list, bez łączenia duplikatów | jedno źródło operatora, czyste dane |
| Przewodnik | wiele XMLTV, kategorie z opisu, dziury widoczne jako „Brak programu TV” | XMLTV, ręczne przypisania; dziury podobne | pełny i spójny |
| Archiwum | do 21 dni wg sondy; wyścig emisji; „Od początku” | catch-up wg listy, zwykle bez szukania kopii | „Od początku”, „Przegapione” (zwykle 7 dni), często tylko na wybranych kanałach |
| Reklamy w archiwum | wykrywane i pomijane (AdSkip) | brak | brak (zwykle przewijanie zablokowane) |
| Personalizacja | nawyki, automatyczne obserwowanie, alert „zaczyna się”, polecenia z historii | ulubione, ostatnie kanały | profile, polecenia, „Moja lista” |
| Profile, PIN, dzieci | brak w tym interfejsie | PIN na grupy, czasem profile | standard |
| Nagrywanie | brak w tym interfejsie | często (bywa płatne) | nagrywarka w chmurze u części |
| Przypomnienia | w aplikacji, tylko gdy otwarta | zwykle systemowe | systemowe lub push |
| Pierwsze uruchomienie | brak w tym interfejsie (źródła tylko w klasycznej części) | kreator: dodaj listę lub login | logowanie na konto |
| Wyszukiwanie | kanały i programy, bez literówek, bez głosu | kanały, często głos systemowy | katalog, głos, literówki |
| Pasek przy zmianie kanału | brak | standard: numer, nazwa, teraz / następnie | standard |
| Słabe urządzenia (2 GB) | projektowana pod nie | różnie | zwykle tak |

### 6.2 Co wyróżnia tę aplikację (rzadkie albo niespotykane na rynku)

1. **Pomijanie reklam w archiwum** (wykrywanie końca bloku reklam, znaczniki przerw) i **oferta przejścia z anteny do wcześniejszej emisji**, żeby ominąć reklamy.
2. **Wyścig emisji i wyścig źródeł.** Aplikacja sama znajduje działającą kopię programu (do 6 kanałów) i najszybszą kopię kanału u kilku dostawców. W odtwarzaczach IPTV widz robi to ręcznie.
3. **Łączenie kanałów od wielu dostawców** w jeden (Tidy View) z wyborem jakości.
4. **Prawdziwa głębokość archiwum** mierzona na żywo, zamiast deklarowanych 7 dni.
5. **Doświadczenie programowe z surowych danych IPTV:**
   - tożsamość serialu na wielu kanałach,
   - odcinki z anteny i archiwum,
   - okładki i obsada z TMDB / TVDB / Fanart,
   - polskie kategorie.

   Operatorzy mają to z własnej bazy, a odtwarzacze IPTV tego nie robią.
6. **Silnik nawyków** (program o zwykłej porze na początku, alert „Zaczyna się Twój program”) i **automatyczne obserwowanie seriali**.
7. **Tryb anty-spoilerowy**, **znaczniki S / AD / SL** z opisów, **tryb gościa**, **wysoki kontrast 7:1**.
8. **Darmowe kanały** (iptv-org, nadawcy publiczni) i gotowe polskie przewodniki EPG.OVH jednym przyciskiem.
9. Praca na boksach 2 GB przy ok. 190 tys. kanałów (silnik bazodanowy, limity pamięci).

### 6.3 Czego brakuje względem rynku (w tym interfejsie)

- Profile, PIN i tryb dla dzieci. Chip „Dla dzieci” to tylko kategoria, bez blokady.
- Dodawanie i zmiana źródeł, pierwsze uruchomienie, konfiguracja z telefonu (QR). Dziś to wszystko jest tylko w klasycznej części.
- Pasek z numerem i nazwą kanału oraz „teraz / następnie” przy zmianie kanału.
- Skok „Teraz” w przewodniku.
- Wpisywanie numeru kanału w przewodniku.
- Skok do litery na długiej liście.
- Powiadomienia systemowe przypomnień.
- Nagrywanie, multiview.
- Wyszukiwanie głosem i odporne na literówki.
- Rząd „Oglądaj dalej” na ekranie głównym Android TV (Watch Next).
- Jasne komunikaty ładowania i błędów.
- Jedno, spójne źródło prawdy o programie (dziś siatka, nakładka i podgląd potrafią mówić co innego).

### 6.4 Różnice w samej strukturze (nie oceny)

- Przewodnik jest jednocześnie ekranem głównym. Rynek zwykle rozdziela „Główną” (rzędy) i „Przewodnik” (siatka).
- Filtr (chip) zmienia znaczenie rzędu kafelków nad siatką, a rząd nie ma tytułu.
- „Dziś” jest w menu głównym, choć to tylko wybór dnia przewodnika.
- „Odkrywaj” to biblioteka programów z anteny i archiwum. Rynek ma w tym miejscu katalog VOD.
- „Ulubione” znaczy dwie rzeczy: kanały (gwiazdka / „+”) i obserwowane programy. Ikony są niespójne: „+”, ✓, serce.
- Ustawienia mieszają opcje dla widza z diagnostyką silnika.

---

## 7. Co zgubiło się przy przejściu z forka Nuvio do osobnej aplikacji

**Kontekst.** Do 05.12 telewizja była zakładką „Live TV” w forku Nuvio (`NuvioFork`). Składała się z:
- silnika Live TV z forka Reshaped (`reshaped/livetv`, UI w `ui/reshaped/livetv`),
- modułów forka (`fork/tv/*`, `fork/discover`, `fork/tvdb`),
- skórki Niunia (`skin/niunia/livetv`, `skin/niunia/live`; część kodu z wcześniejszej skórki Kicia, `skin/kicia/livetv`),
- katalogu darmowych kanałów KE (`livetv/*`).

Od 06.12 jest osobna aplikacja `pl.iptv.owntv`: silnik OwnTV, moduł `ext` i nowy interfejs `ui-nuvio`, który przeniósł część funkcji (porównanie kodu z gałęzią `aktualizacja-1205`).

### 7.1 Zgubione całkowicie (w nowej aplikacji brak odpowiednika)

| # | Funkcja w forku | Moduł w forku | Skutek dziś |
| --- | --- | --- | --- |
| 1 | Pasek przy zmianie kanału: nazwa i numer, program teraz / następnie, parametry obrazu i dźwięku („1080p · 50 fps · H.264 · AAC Stereo”) | `ui/reshaped/livetv/LiveTvPlayerOverlay`, `LiveTvStreamDetails` | CH± przełącza bez żadnej informacji (audyt S04); nazwa bez numeru widać tylko, gdy pasek był już na ekranie (S21). Tekst `nuvio_player_stream_info` jest w zasobach, ale nieużywany. |
| 2 | Lista kanałów w odtwarzaczu z kategoriami i ramówką kanału. W silniku Reshaped: ◄ lista, drugie ◄ kategorie, ► ramówka kanału (OK = oglądaj lub powtórka). W skórce Niunia klawisze przejęła nakładka Niuni z mini-przewodnikiem pod ▲. | `LiveTvPlayerOverlay`, `LiveTvChannelProgrammes`, `skin/niunia/live/NiuniaLivePlayer` | „Szybka lista kanałów” pokazuje tylko nazwę i kategorię kanału, bez programu. Jest schowana (przytrzymane ▲, Opcje albo okno błędu). Brak wyboru kategorii i ramówki kanału w odtwarzaczu. |
| 3 | Ukrywanie i kolejność grup z listy dostawcy („ukryj wszystkie, włącz kilka”); ukryte znikają z listy, szukania i przełączania, ulubione zostają | `ui/reshaped/livetv/LiveTvCategoryDialog` | Panel „Filtry grup playlisty” jest w kodzie, ale nic go nie otwiera. Chipy pokazują gatunki, nie grupy. |
| 4 | Własne listy kanałów (nazwij listę, dodaj kanał) | `ui/reshaped/livetv/LiveTvPlaylistsDialog` | brak |
| 5 | Filtr „Twoje kanały”, czyli kanały oglądane ≥ 3 razy w 14 dni (to są „automatyczne ulubione kanały” z decyzji właściciela), obok Ulubione / Ostatnie / Wszystkie i grupy od największej | `fork/tv/Following`, `fork/tv/ekrany/ChannelFilter` | Brak. Zostało tylko automatyczne obserwowanie seriali po 2 odcinkach. |
| 6 | Kanały bez programu na końcu grupy | `fork/tv/guide/Coverage` | Siatka pełna „Brak programu TV” na górze (audyt S01, S05). |
| 7 | Automatyczny przewodnik uzupełniający dobrany do kraju listy (epg.ovh dla polskich kanałów), ranking przewodników (epg.ovh wygrywa dla swoich kanałów) i uzupełnianie brakujących obrazków, odcinków i opisów z przewodników, które przegrały | `fork/tv/guide/EpgSources`, `ExtraGuides`, `GuidePriority`, `fork/tv/most/EnrichProgrammes` | Są tylko ręczne przyciski EPG.OVH w Ustawieniach i preferencja „.pl” przy dopasowaniu. Może to tłumaczyć część dziur w przewodniku (do sprawdzenia). |
| 8 | Paczka logo epg.ovh (500+ czystych PNG) i logo czarno-białe bez tła | `fork/tv/logo/ForgeLogoPack`, `ForgeChannelLogo`, `ForgeChannelLogoUrl` | Logo pochodzi z listy dostawcy; epg.ovh tylko na planszach zastępczych okładek. |
| 9 | Słownik przedrostków list (AR = kanały arabskie, LATAM, EXYU…) i filtr języka kanału („Kraj / Język” jako osobne wybory) | `fork/tv/country/IptvPrefixes`, `TvCountry`, `skin/niunia/livetv/NiuniaLiveRegion` | Jest tylko kraj (preferowany albo „tylko ten”). Języka nie da się wybrać, choć panel ma go w tytule. |
| 10 | Usuwanie z historii: ostatnio oglądane programy można było usuwać, a przytrzymane OK w „Ostatnio szukane” dawało „Usuń z historii” (decyzja 27.11) | `fork/tv/RecentlyViewed`, `skin/niunia/livetv/NiuniaLiveRecent` | Menu kafelka nie ma „Usuń”. Zdublowane i zepsute karty „Wznów” zostają (audyt S03). |
| 11 | Archiwum grało dalej, gdy program przeciągnął się poza godzinę z przewodnika | `ui/reshaped/livetv/LiveTvReplayFollow` | Brak odpowiednika. Karta końca liczy od godziny z przewodnika, więc końcówki mogą być ucinane (do sprawdzenia). |
| 12 | Zdjęcia osób w obsadzie (albo inicjały) | `fork/tv/TvTmdb` | Same nazwiska. |
| 13 | Konfiguracja źródeł w samej telewizji: okno źródeł z kodem QR dla telefonu; decyzja: „Live TV bez listy kanałów → okno źródeł” | `reshaped/livetv/LiveTvSetupServer`, `ui/reshaped/livetv/LiveTvSourceDialog` | W Niuni jest tylko wyjście do klasycznej części. |
| 14 | Synchronizacja konfiguracji telewizji (źródła, listy, ulubione) przez Dysk Google | Reshaped `LiveTvSyncData` + synchronizacja Google | Adapter `DriveSyncAdapter` jest w `ext`, ale bez wejścia w interfejsie. |
| 15 | Darmowe kanały KE z testem strumieni z tego TV (na liście tylko działające), wybór kraju, kategorii i języka, uzupełnianie danych z iptv-org | `livetv/source/PackScanner`, `PackProbe`, `livetv/bridge/KeCatalogViewModel`, `livetv/data/ChannelEnricher` | `KeFreeChannels` dodaje surowe listy iptv-org i nadawców bez testu, więc martwe kanały trafiają na listę. |
| 16 | Sterowanie głosem: „włącz TVN24”, wyszukiwanie mową, Whisper offline lub rozpoznawanie systemowe, Gemini dla swobodnych poleceń | `fork/voice` | brak (w DS nie ma też ikony mikrofonu) |
| 17 | Przypisywanie przycisków pilota (kolorowe, cyfry, CH±, skróty), także w Live TV | `fork/arc` | Na stałe: kolorowe = Napisy / Audio / Opcje / pasek. |
| 18 | Tryb nocny: według harmonogramu bursztynowy filtr, przyciemnienie, ciszej i mniejsza dynamika | `fork/night` | brak |
| 19 | Start z telewizorem i blokada przypadkowego wyjścia (5 × Wstecz → menu z PIN) | `fork/launcher` | Tylko okno „Wyjść z aplikacji?”. |
| 20 | Profile Niuni z PIN-em; dane telewizji osobno dla każdego profilu | profile Nuvio + `fork/tv/TvData` | W tym interfejsie brak profili (jeden zestaw danych). |
| 21 | Wspólne ustawienia dla rodziny (kod 6 cyfr) i pełny log wszystkich modułów | `fork/family` | brak |
| 22 | Wyszukiwarka telewizji w globalnym Szukaj (półka „Telewizja” pod filmami, YouTube) | `fork/discover/SearchExtras` | Nie dotyczy (brak katalogu filmów w tym interfejsie); odnotowane dla pełności. |

### 7.2 Przeniesione częściowo albo zmienione

| Funkcja w forku | Moduł w forku | Teraz |
| --- | --- | --- |
| Jeden mieszany rząd „Dla Ciebie” nad przewodnikiem (decyzja), odświeżany co minutę | `fork/tv/ekrany/ForYouRow`, `ForYouQueue` | Rząd zależy od chipa (Ostatnie / Ulubione / kategoria). „Dla Ciebie” jest tylko w Odkrywaj. |
| Półki Odkrywaj z przełącznikami widoczności (Wznów, Nowe odcinki, 8 gatunków…) | `fork/discover`, `NiuniaLiveDiscover`, `NiuniaDiscoverDisk` | Biblioteka z filtrami; przełączniki półek w Ustawieniach zostały, ale nie działają. |
| Szukaj: drzewo kategorii, pole „Kanał, numer lub program”, limity 30 kanałów / 50 tytułów, klawiatura a–z z zamianą ą → a, ł → l | `NiuniaLiveSearch`, `skin/kicia/livetv/ForgeTvSearch` | 7 skrótów kategorii; szukania po numerze kanału nie znaleziono w kodzie. |
| Typ programu: serial / film / pasmo / jednorazowy; pasmo (np. wiadomości) bez licznika nieobejrzanych | `fork/tv/ProgramType` | Serial / Film / Program + znacznik „Nowe wydanie”; pojęcia „pasmo” brak. |
| Pamięć, która kopia kanału ruszyła, jak szybko i która zawiodła (4 h) | `fork/tv/dupes/DupeMemory` | Wyścig źródeł przy każdym starcie i unieważnianie po błędzie; trwałej pamięci kopii nie znaleziono. |
| Powtarzanie startu przy chwilowej odmowie serwera (konta z 1 połączeniem) | `reshaped/livetv/LiveTvLoadErrors` | Reguła 502 → 1 ponowienie, 404 / 403 / 410 → inna kopia. 403 bywa chwilowe, a dziś oznacza od razu zmianę. |
| Podgląd: start po 1,2 s postoju fokusu, 640×360 (decyzje 27.11) | `NiuniaLivePreview` | Start po 0,4 s, pole 520×288 dp (opis w Ustawieniach nadal mówi 640×360). |
| Kadry z kanałów na kartach (aplikacja sama robiła zrzuty programów) | `skin/kicia/livetv/ForgeChannelSnapshots` (Kicia) | Zastąpione okładkami z API — świadomie, w Niuni w forku też już okładki. |

### 7.3 Obecne zachowania sprzeczne z zapisanymi decyzjami właściciela

Wg `NuvioFork/plan/DECYZJE.md`:

1. **Filtry siatki.** Decyzja: „grupy kanałów filtrują siatkę, gatunki tylko w Odkrywaj i Szukaj”. Teraz siatkę filtrują gatunki, a grupy są nieosiągalne.
2. **Program w przyszłości.** Decyzja: „OK na przyszłym programie = komunikat z godziną”. Teraz otwiera stronę programu z przyciskiem „Oglądaj z archiwum” (audyt S05).
3. **Rząd w odtwarzaczu.** Decyzja: „rząd pod odtwarzaczem = tylko archiwum, bez przyszłych emisji”. Teraz jest też „Następny program”.
4. **Ikony.** Decyzja: „gwiazdka = ulubiony kanał, dzwonek = obserwowany program”. Teraz są „+”, ✓ i serce w różnych miejscach (audyt S23).
5. **Karty programów.** Decyzja: „karty programów wszędzie z okładką programu; tytuł bez ucinania (do 2 linii), potem czysta nazwa kanału”. Teraz w siatce tytuły są ucięte („Krop…”, „24 go…”), a karty bez okładki pokazują planszę z logo.
6. **Historia szukania.** Decyzja: „historia szukania: przytrzymane OK = Usuń z historii”. Teraz brak (pkt 7.1 nr 10).
7. **Brak kanałów.** Decyzja: „Live TV bez listy kanałów → okno źródeł”. Teraz komunikat z żargonem i wyjście do klasycznej części.
8. **Podgląd.** Decyzja: „podgląd: start po 1,2 s”. Teraz 0,4 s.

### 7.4 Przeniesione dobrze (dla pewności, że nie trzeba ich szukać)

- Prawdziwa głębokość archiwum.
- Wyścig emisji, oferta archiwum, karta końca.
- Okno „<kanał> nie odpowiada” z „Następny kanał” i „Niedostępny” na 24 h.
- Ręczny wybór przewodnika i ukrywanie kanału (opcje kanału).
- Powrót fokusu po Wstecz.
- Czyste nazwy kanałów.
- Okładki (rozszerzone o Fanart i TVDB), dane TVDB.
- Tożsamość serialu.
- Obserwowanie i automatyczne obserwowanie seriali.
- Przypomnienia (tylko w aplikacji).
- Znaczniki nowych odcinków.
- „Wstecz i zmiana kanału w archiwum bez pytania” jako przełącznik.
- Łączenie duplikatów i wybór jakości (Tidy View + wyścig źródeł, w forku `ChannelDupes` nie był nawet wpięty).
- Zwalnianie RAM po 45 s.
- Przewodnik w bazie zamiast w RAM.
- Indeks wyszukiwania.
- Start bez klatek IDR.
- Dopasowanie odświeżania ekranu w pełnym ekranie (w podglądzie wyłączone).
- Encje HTML w tytułach.
- Mini-przewodnik.
- Kolorowe przyciski i cyfry.
- Rozmycie tła liczone raz.

### 7.5 Nowe w osobnej aplikacji (nie było w forku)

- Wykrywanie i pomijanie reklam w archiwum (AdSkip v2.1) ze znacznikami przerw.
- Silnik nawyków z oknem „Zaczyna się Twój program”.
- Tryb anty-spoilerowy, znaczniki S / AD / SL, tryb gościa, wysoki kontrast.
- Wyścig źródeł na żywo między dostawcami.
- 4 tryby odtwarzacza z widokiem kinowym i 3 poziomami nakładki.
- Przewijanie z przyspieszaniem.
- Biblioteka Odkrywaj z 6 filtrami.
- „Obejrzyj teraz w VOD” (w kodzie; panel nieosiągalny, pkt 2.6).
- Darmowe kanały iptv-org / KE i przewodniki EPG.OVH jednym przyciskiem.
- Pożyczanie programu „+1 / +2”.
- Szyfrowanie danych logowania.

---

## 8. Pytania, które nowa struktura musi rozstrzygnąć

1. Czy ekran startowy to rzędy („Oglądaj dalej”, „Teraz na żywo”, „Ulubione”), a przewodnik jest osobną pozycją menu, czy jedno z drugim, tak jak dziś?
2. Jakie 4–5 pozycji menu z podpisami? Gdzie jest wybór dnia (dziś pozycja menu „Dziś”) i gdzie „Odkrywaj”?
3. Jak pogodzić myślenie programami (seriale, odcinki, archiwum) z myśleniem kanałami (zapping, numery)? Jak rozdzielić „ulubiony kanał” i „obserwowany program”?
4. Co filtruje przewodnik: grupy dostawcy (decyzja właściciela), gatunki czy kraj? Gdzie się je ukrywa i ustawia ich kolejność?
5. Jak pokazać brak danych w przewodniku, żeby nie wyglądał na awarię? Gdzie dać kanały bez programu?
6. Gdzie w Niuni dodaje się i zmienia źródła (pierwsze uruchomienie, telefon / QR, puste stany)? Dziś tylko w klasycznej części.
7. Jak wygląda odtwarzacz dla Pani Ewy?
   - co robi OK,
   - co pokazuje się przy zmianie kanału,
   - jak dojść do listy kanałów bez zatrzymania obrazu,
   - jak przewijać archiwum,
   - gdzie są dźwięk i napisy.
8. Które funkcje z pkt 7.1 wracają (pasek kanału, grupy, usuwanie z historii, głos, profile / PIN, logo epg.ovh, automatyczny przewodnik uzupełniający), a które świadomie odpadają?
9. Które ustawienia są dla widza, a które idą do „Dla zaawansowanych” lub diagnostyki?
10. Jak przypomnienia i alert „zaczyna się” mają działać, gdy aplikacja jest zamknięta?

---

## 9. Materiały

- **Audyt:** `WYNIKI.md` (19 rekomendacji, tabela „co już jest w kodzie”, słownik „jedna nazwa”, tabela przycisków pilota, luki DS), `PARTIA1A.md`, `PARTIA1B.md`, `PARTIA2.md`, `PARTIA3-spojnosc.md`, `PARTIA3-urzadzenie.md` (wydajność S21, przypomnienia S24), `PARTIA4.md` (przypomnienia nagrane, koniec archiwum, program bez archiwum, rozjechana siatka), zrzuty 960 px w `shots/`.
- **Design system:** `NIUNIA-DS.md`; źródło DS w `nuvio-tv-interface` (gałąź `interface-rebuild`).
- **Makiety** (canvas): https://claude.ai/artifact/7jmauaCFuQ5yLMHoCqK8cE.
  - Strona „Stara makieta IPTV (kopia)”: 17 ekranów z czasów forka, np. LiveTV, LiveTVRow, LiveTVFav, LiveTVDiscover, LiveTVOptions, PlayerLiveGroup, LiveTVGuide, LiveTVRegion, LiveTVSearch, PlayerLive, PlayerLiveDelay, PlayerLiveArchive, PlayerLiveError.
  - Strona „Nowa makieta IPTV”: 31 ekranów N01–N25, jedna z możliwych propozycji, niewiążąca.
  - Źródła: `nuvio-tv-interface/rebuild-iptv/nowa.py`.
- **Kod obecnej aplikacji:** `iptv-owntv/ui-nuvio/src/main/java/pl/iptv/owntv/uinuvio/`.
  - Ekrany: `screens/` — `NuvioIptvHost` (nawigacja), `NuvioLiveTvScreen` (przewodnik), `NuvioLivePlayerOverlay` (odtwarzacz), `NuvioPanels`, `NuvioSearchScreen`, `NuvioDiscoverScreen`, `NuvioProgrammeDetailScreen`, `NuvioSettingsScreen`.
  - Logika: `engine/`, `catchup/`, `adskip/`.
  - Teksty: `res/values/strings_nuvio.xml`.
  - Silnik: `iptv-owntv/ext/`.
- **Kod forka (dla pkt 7):** `NuvioFork/app/src/main/java/com/nuvio/tv/` — `fork/tv/`, `skin/niunia/livetv/`, `skin/niunia/live/`, `skin/kicia/livetv/`, `ui/reshaped/livetv/`, `reshaped/livetv/`, `livetv/`, `fork/discover/`, `fork/voice/`, `fork/arc/`. Opis funkcji forka: `Nuvio 3/FUNKCJONALNOSCI_FORKA.md`.
- **Decyzje właściciela:** `NuvioFork/plan/DECYZJE.md`, sekcje „IPTV / Live TV” i „Niunia (skórka) i UX” oraz wpisy z 27.11 („przegląd ekranów”).
