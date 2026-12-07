# PARTIA 3 — urządzenie JMGO (S21 wydajność, S24 przypomnienia), 07.12.2026, ok. 16:47–17:13

## S21 — Wydajność
Przebieg: lista „Wszystkie” pod ekranem głównym: reset gfxinfo, 25× ↓ (jedna pętla `input keyevent`, bez przerw), potem 15× → po siatce programu. TTFF przez `ttff.sh`; CH+ w odtwarzaczu 3× z pomiarem i 1× z zrzutem nakładki.
Naciśnięcia do celu: Wszystkie = 2× → + OK z chipa „Ostatnie”; kanał z listy = OK na wierszu (1 naciśnięcie).
Czasy/pomiary:
- 25× ↓ (lista): 445 klatek, Janky 134 (30,1%), 50. = 12 ms, 90. = 28 ms, 95. = 36 ms, 99. = 42 ms. Fokus dotarł na „Canal+ Sport 2”, podgląd nad listą (opis, „Archiwum”, tło) pokazywał ten sam kanał — nadążał (S21-01, S21-02).
- 15× → (siatka): 382 klatki, Janky 6 (1,6%), 50. = 5 ms, 90. = 7 ms, 99. = 17 ms. Siatka przeskoczyła na jutro 07:00 („wt. 8”) i 15× ← wróciła bez gubienia fokusu (S21-03).
- TTFF (ENTER → pierwszy dźwięk):
| Kanał | Czas | Uwagi |
| --- | --- | --- |
| Canal+ Sport 2 (Wszystkie, archiwum) | 1,2 s | bez komunikatu |
| Ale Kino+ (Filmy) | 1,1 s | bez komunikatu |
| AXN (Seriale, program na żywo) | 1,1 s | bez komunikatu |
| Adventure (Seriale, archiwum) | 3,7 s | ponad standard 2 s; bez komunikatu |
| Informacje (próba) | nie zmierzono | start z fokusem na złym elemencie, brak dźwięku w 10 s — nie wiadomo, czy to kanał, czy błąd mojego nawigowania |
- CH+ 5× w odtwarzaczu (3 pomiary + 2 ręczne): 1,7 s, 1,1 s, 1,1 s do dźwięku; zrzut 0,4 s po CH+ pokazuje nakładkę z nazwą („Canal+ NOW”), bez numeru kanału (S21-06).
Problemy:
- [2] Przewijanie listy „Wszystkie” 30% zgubionych klatek (90. percentyl 28 ms > 16 ms) — przy pilocie to odczuwalne szarpnięcie, choć fokus nadąża — S21-01
- [2] Jeden z 4 pomiarów TTFF 3,7 s, bez żadnego wskaźnika ładowania poza czarnym ekranem (nie sprawdzono zrzutem) — brak zrzutu
- [3] Nakładka po CH+ pokazuje tylko nazwę, bez numeru kanału; w chwili zrzutu (0,4 s) tło jeszcze ze starego kanału (logo „Canal+ Seriale”, podpis „Canal+ NOW”) — S21-06
- [3] BACK w odtwarzaczu najpierw otwiera panel sterowania, dopiero drugi BACK wychodzi do listy; pierwszy BACK z listy = pytanie „Wyjść z aplikacji?” (S21-07)
Dobre: siatka przewija się płynnie (1,6%), fokus nigdy się nie gubi, 3 z 4 TTFF ≈ 1,1–1,2 s (standard < 2 s), CH+ zmienia kanał bez widocznej przerwy, pokazuje nazwę.

## S24 — Przypomnienia i powiadomienia
Przebieg: długie OK na programie w siatce (Dziś → Seriale → AXN → „CSI: Kryminalne zagadki Las Vegas 13”, 17:10) otwiera stronę programu z przyciskiem „Przypomnij mi”; OK ustawiło przypomnienie. Jedyny program z danymi o czasie w zasięgu to CSI 17:10 (ustawione 16:57, czyli 13 min przed startem; większość kanałów „Brak programu TV”). Czekałem w aplikacji (ekran główny) do 17:11.
Naciśnięcia do celu: przewodnik/lista → fokus na programie (w siatce) → długie OK → ↓ → → → OK = 1 długie OK + ok. 4 naciśnięcia. Długie OK na wierszu kanału otwiera „Opcje: kanał” (ulubione, archiwum, EPG, ukryj) — bez przypomnień (S24-03). Zwykłe OK na bieżącym programie włącza kanał.
Czasy/pomiary: potwierdzenie: przycisk zmienia się na „Przypomnienie ✓”, na karcie „Najbliższe emisje” pojawia się plakietka „Przypomnienie ✓”, w siatce dzwonek przy programie (S24-04, S24-05, S21-07); brak osobnego komunikatu/tostu. Przypomnienie NIE pokazało się do startu programu (17:10) ani do 17:11 (sprawdzanie ekranu co 12–20 s od 16:58, bez żadnego okna, tostu czy nakładki; nie wykluczam krótkiego tostu między sprawdzeniami). Po starcie przycisk wrócił do „Przypomnij mi” i plakietka zniknęła (S24-08) — przypomnienie wygasło samo.
Problemy:
- [1] Przypomnienie nie dało żadnego widocznego powiadomienia przed ani w chwili startu — funkcja wygląda na nieskuteczną (może pokazuje się tylko krótko lub gdy aplikacja jest w innym stanie; nie sprawdzono) — S24-06
- [2] Opcja ukryta za długim OK na programie w siatce; w menu kanału („Opcje”) jej nie ma, a zwykłe OK włącza kanał — Pani Ewa jej nie znajdzie — S24-03, S24-04
- [3] Potwierdzenie tylko zmianą przycisku; brak zdania „Przypomnimy o …” i brak informacji, ile minut przed startem — S24-05
- [3] Strona programu po otwarciu pokazuje „Oglądaj z archiwum” jako pierwszy fokus także dla trwającego programu (przy zakończonym — poprawnie) — S24-07
Dobre: przycisk „Przypomnij mi” jest czytelny, stan „✓” widoczny w 3 miejscach; wygasłe przypomnienie samo znika.

## Nie udało się sprawdzić
- Wygląd, przycisk „Oglądaj”, zachowanie fokusu i OK/Wstecz okna przypomnienia (nie pokazało się).
- Gdzie widać listę przypomnień (nie znaleziono w ekranie głównym ani w „Dziś”; ekranów Ustawienia nie otwierałem).
- Powiadomienie, gdy aplikacja gra wideo lub jest w tle; TTFF dla 5 różnych grup (zmierzono 4 kanały z 3 grup; zgłaszane 2 CH+ ręcznie bez zrzutu czarnego ekranu).
- Przypomnienie dla programu zaczynającego się za 2–10 min (żaden program z danymi nie pasował; użyto 13 min).

## Stan końcowy
Zmienione: jedno przypomnienie (CSI 17:10) — wygasło samo po starcie, na stronie programu przycisk znów „Przypomnij mi”; nic nie trzeba odwoływać. Ustawień i źródeł nie zmieniano. Aplikacja zostawiona na ekranie głównym (po zamknięciu pytania „Wyjść z aplikacji?” przez „Zostań”), bez odtwarzania. Zrzuty: S21-00…S21-07, S24-01…S24-08 w `shots/` (łącznie więcej niż limit 8 na ścieżkę przy S24).
