# Ścieżki użytkownika — audyt UX aplikacji IPTV `pl.iptv.owntv` (JMGO, 07.12)

Persona: **Pani Ewa, 50+, Warszawa, nietechniczna.** Ogląda wieczorem wiadomości i seriale, czasem mecz; nie zna słów „EPG”, „catch-up”, „VOD”. Pilot: strzałki, OK, Wstecz, Home (+ ewentualnie CH+/CH−, cyfry).
Miary na każdej ścieżce: liczba naciśnięć do celu (wzorzec: ≤ 3 do odtwarzania), czas oczekiwania (TTFF < 2 s, reakcja fokusu < 100 ms, ekran < 1 s albo szkielet), czy wiadomo, gdzie jest fokus i co zrobić dalej, czy komunikaty mówią przyczynę + co zrobić.
Narzędzia: `k.sh` (klawisze + zrzut 960 px + fokus), `ttff.sh` (czas do pierwszej klatki).

## Partia 1 (start)
| # | Ścieżka | Cel / pytanie |
| --- | --- | --- |
| S01 | Pierwsze uruchomienie i orientacja | Co widać, gdzie fokus, czy wiadomo co zrobić; czas do treści; najszybsza droga do obrazu. |
| S02 | „Chcę obejrzeć TVN24 na żywo” | Znaleźć konkretny kanał od Głównej (chip / lista / szukaj), włączyć, wyjść. Kliknięcia, TTFF, dokąd wraca Wstecz. |
| S03 | Wznów przerwany program | Karta „Wznów” → czy wznawia z miejsca, czy jest „od początku”; zmiany w rzędzie po powrocie; duplikaty kart. |
| S04 | Przełączanie kanałów w odtwarzaczu | CH+/CH−, strzałki, OK, lista kanałów, informacja o programie, czas przełączenia, powrót. |
| S05 | „Co leci dziś o 20:00?” | Przewodnik: przewinąć do wieczora, szczegóły przyszłego programu, przypomnienie, powrót do „teraz”, inny dzień. |
| S06 | Wczorajszy program (archiwum) | Np. wczorajsze „Fakty”/„Wydarzenia”: przez przewodnik wstecz, „Dziś”, „Szukaj”; oznaczenia dostępności. |
| S07 | Ulubione | Dodać kanał, znaleźć w „Ulubione”, usunąć; czy da się to odkryć bez instrukcji. |
| S08 | Wyszukiwanie | „Szukaj”: wpisać „fakty” pilotem (ile naciśnięć), literówka „wiadomosci”, „mecz”; jakie wyniki i co po OK. |
| S09 | Kategorie | Chip „Sport” → co trwa teraz; liczba i zrozumiałość chipów; „Filmy”/„Seriale” = kanały czy biblioteka? |
| S10 | „Dziś” i „Odkrywaj” | Czym są, czym różnią się od Głównej, czy prowadzą do oglądania w ≤ 3 kliknięciach, czas ładowania. |

## Partia 2
| # | Ścieżka | Cel / pytanie |
| --- | --- | --- |
| S11 | Pauza i cofanie | Pauza na żywo, przewijanie, „od początku”, powrót „na żywo”, pasek postępu. |
| S12 | Dźwięk, napisy, obraz | Zmiana ścieżki dźwięku/napisów, proporcje, informacje o programie w odtwarzaczu. |
| S13 | Kanał niedostępny / błąd | Kanał „Niedostępny” lub zepsuty strumień: komunikat, co dalej, wyjście. |
| S14 | Ustawienia (bez zmian) | Przejrzeć wszystko: język, wygląd, rozmiar tekstu, dzieci/PIN, dostawca; zrozumiałość słów. |
| S15 | Wstecz, Home, wyjście | Wstecz z każdego ekranu, wyjście z aplikacji, powrót po Home — czy pamięta stan. |
| S16 | Długie OK / menu | Co oferuje długie OK na karcie, kanale, programie; usunięcie z „Wznów”. |
| S17 | Długa lista kanałów | „Wszystkie”: przewijanie setek kanałów, orientacja, cyfry pilota, skok. |
| S18 | Filmy i seriale (biblioteka) | Jeśli są: wybór, karta szczegółów, start, wznowienie, następny odcinek. |
| S19 | Dla dzieci | Chip „Dla dzieci”, blokady, bezpieczeństwo. |
| S20 | Przyciski pilota | MENU, INFO, GUIDE, cyfry, CH+/−, długie OK — spójność w całej aplikacji. |

## Partia 3 (jeśli starczy czasu)
S21 wydajność (fokus przy szybkim przewijaniu, TTFF × 5 kanałów) · S22 czytelność z 3 m (kontrast, wielkość tekstu, każdy ekran) · S23 spójność elementów między ekranami · S24 przypomnienia i powiadomienia · S25 zachowanie po utracie sieci / wygaśnięciu strumienia.
