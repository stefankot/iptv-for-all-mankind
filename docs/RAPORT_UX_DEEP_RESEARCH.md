# Raport wdrożenia optymalizacji Deep Research — ujęcie UX

**Aplikacja:** `pl.iptv.owntv` (samodzielna aplikacja IPTV na bazie OwnTV v5.2.3+ i modułu `:ext`)  
**Środowisko testowe:** fizyczny projektor JMGO H931 (Android 11, ARMv7, 3,69 GB RAM) z pełną bazą **6 połączonych list** (ok. **3,86 miliona** rekordów: 191,9 tys. kanałów, 794,8 tys. filmów, 195,1 tys. seriali, 2,68 mln pozycji programu TV; baza ok. 2,25 GB)  
**Kompilacja końcowa:** `iptv-owntv-app-standard-release.apk` (`36,12 MB`, `MD5: ed3db0aaacd1b284d1dbe126cbd93e82`)

---

## 1. Podsumowanie jednym rzutem oka

Zdecydowana większość rekomendacji z raportu Deep Research została **realnie wdrożona i działa pod maską aplikacji**, co na fizycznym sprzęcie przełożyło się na błyskawiczne otwieranie list (`7–13 ms` zamiast ponad 2 sekund), błyskawiczne wyszukiwanie (`119 ms` zamiast ponad 2 sekund) i bardzo niskie zużycie pamięci operacyjnej (`~63 MB` w spoczynku, `~350 MB` w szczycie ciężkiego przetwarzania — bez zamykania aplikacji przez system).

Jednocześnie część funkcji — głównie elementy interfejsu użytkownika (ekran wyboru kategorii przed pobraniem, logowanie do Google Drive, ręczne rozłączanie duplikatu czy okno PIN dla treści 18+) oraz zaawansowane nagrywanie (DVR / wielokrotne ponawianie przy limicie połączeń) — została celowo **odłożona na kolejny etap** albo przygotowana na razie tylko w logice wewnętrznej.

---

## 2. Co zostało wdrożone i realnie działa dla widza

| Obszar doświadczenia użytkownika | Co zmieniono w zachowaniu aplikacji | Zmierzone odczucie i wynik na JMGO |
| :--- | :--- | :--- |
| **Przewijanie ogromnych list kanałów i filmów (P1)** | Aplikacja nie przelicza już setek tysięcy pozycji od początku przy każdym ruchu pilota — pobiera wyłącznie najbliższe „okno” wokół zaznaczonego kafelka. Dodano też reguły stabilności ekranu i optymalizację startową ART (`speed-profile`). | Otwarcie listy kanałów trwa **7 ms** (wcześniej `2118 ms`), listy filmów **13 ms**. Próg płynności (`≤ 250 ms`) spełniony z ponad 18-krotnym zapasem. |
| **Brak ścinania ekranu podczas aktualizacji list (P2, P3, P10)** | Zamiast pobierać 6 wielkich list naraz (co dławiło słabsze urządzenia), listy aktualizują się spokojnie po jednej, w partiach dopasowanych do pamięci urządzenia. Niezmienione listy są pomijane (`ETag/304`), obsłużono typowe błędy serwerów i grupy `#EXTGRP:`. Na słabszych urządzeniach nie powstaje wielki plik tymczasowy EPG na dysku (~155 MB mniej zapisu). | Koniec z zadyszką dysku przy kolejnych listach (czas zapisu paczki spadł z `13,5 s` do `~4,6–5,5 s`). |
| **Błyskawiczny Program TV i szukanie po tytułach (P4, P7)** | Wyszukiwarka nie przebudowuje całej swojej bazy od zera po każdej aktualizacji — dopisuje tylko nowości. Przewodnik EPG trzyma w szybkiej pamięci tylko aktualnie przeglądany wycinek czasu (z bezpiecznikiem maks. 8 MB) i odfiltrowuje puste zaślepki („Brak informacji”) oraz zbędne opisy na dalszych kanałach. | Otwarcie programu TV: **5 ms** na zimno, **2 ms** na ciepło. Przeszukanie wszystkich kanałów, filmów i 2,68 mln pozycji programu TV: **119 ms** (wcześniej do `2236 ms`). Dopisanie zmian do wyszukiwarki: **16 ms**. |
| **Porządek na liście — łączenie duplikatów „Tidy View” (P5)** | Zamiast oglądać ten sam kanał po 5–6 razy z różnych list, widoczny jest jeden czytelny wpis, a pozostałe stają się jego cichą kopią zapasową. Podobnie scalono identyczne filmy, chroniąc krótkie tytuły (< 4 znaki) i warianty serialowe przed błędnym sklejeniem. Tryb **Tidy View** jest włączony domyślnie i ukrywa także foldery 18+. | 191,9 tys. kanałów połączono w **11 784** spójne grupy zapasowe; 794,8 tys. filmów w **155 492** grup. Zużycie pamięci podczas scalania filmów spadło o **40%**. |
| **Szybkie przełączanie i ratowanie zerwanej transmisji (S5, P9)** | Przy szybkim skakaniu po kanałach („zapping”) aplikacja natychmiast przerywa ładowanie poprzedniego kanału. Przed uruchomieniem wideo na słabszych boxach czyści pamięć po okładkach, aby odtwarzacz miał zapas RAM. Gdy transmisja padnie (błąd 502), odświeża ją **raz po 0,7 s**, a przy twardym błędzie (404 / druga awaria) automatycznie przełącza na zapasowe źródło z innej listy. Archiwum programów (catch-up) preferuje działające w Polsce ścieżki `hls.gd` i `epg.ovh`. | Potwierdzona na urządzeniu sekwencja naprawcza (`502 -> 1× przeładowanie po 0,7 s -> przełączenie kanału`, `404 -> natychmiastowa zmiana źródła`) oraz dopasowanie listy `hls.gd`. |
| **Ochrona przed wyrzucaniem aplikacji z pamięci (P6)** | Aplikacja rozpoznaje rzeczywistą ilość RAM urządzenia, obserwuje sygnały zmęczenia pamięci w systemie (PSI), automatycznie zatrzymuje aktualizacje w tle podczas oglądania wideo i regularnie porządkuje plik roboczy bazy na postoju. | Plik roboczy bazy (WAL) skurczył się po porządkowaniu ze **111,8 MB do 0 MB**. W spoczynku aplikacja zajmuje tylko **~63 MB** RAM (`0` wyrzuceń przez system, `0` błędów braku pamięci). |
| **Prywatność i ochrona haseł (P12)** | Dane wrażliwe chronione są sprzętowym sejfem Androida (Keystore), systemowa nieszyfrowana kopia zapasowa jest wyłączona, a wszystkie logi i raporty automatycznie ukrywają adresy serwerów, loginy, hasła i klucze strumieni pod gwiazdkami `***`. | Automatyczna weryfikacja logów po pełnym teście na urządzeniu: **0 wycieków** haseł i prywatnych adresów. |
| **Nowa zakładka w Ustawieniach** | W menu *Ustawienia* dodano czytelny ekran **Optymalizacja :ext i Tidy View**, gdzie można sprawdzić aktualny stan pamięci urządzenia, rozmiar bufora przewodnika oraz włączyć/wyłączyć scalanie dubletów. | Ekran wpięty w menu ustawień zgodnie z konwencją interfejsu i wielojęzyczności aplikacji. |

---

## 3. Co zostało wdrożone częściowo lub czeka na dokończenie w UI / kolejnym etapie

Poniższe mechanizmy **działają już w warstwie wewnętrznej lub tylko w głównych widokach**, ale z perspektywy użytkownika brakuje im jeszcze części ekranów lub pełnego pokrycia wszystkich zakładek:

1. **Paginacja „okno po oknie” (P1) poza głównymi listami alfabetycznymi:**  
   Błyskawiczne przewijanie działa dla list alfabetycznych „Wszystkie” oraz folderów w sekcjach **Live** i **Filmy**. Sekcja **Seriale** oraz nietypowe sortowania (np. ręczna kolejność użytkownika, po ocenie lub dacie dodania) nadal korzystają ze standardowego mechanizmu bazowego OwnTV.
2. **Wybór kategorii przed pobieraniem i lekki zapis pojedynczej fazy importu (P2/P3):**  
   Zapamiętywanie wybranych kategorii jest gotowe w silniku `:ext`, ale **nie dodano jeszcze ekranu z listą wyboru kategorii** w oknie zarządzania źródłami. Podobnie podczas pobierania jednej długiej sekcji wewnętrzny importer nadal używa częściowo standardowych struktur bazowych, aby nie wprowadzać głębokich i ryzykownych zmian w kodzie oryginału.
3. **Pełna kontrola nad „Tidy View” (P5):**  
   Sam przełącznik scalania działa, ale **brakuje jeszcze okna z kodem PIN** przy odkrywaniu treści dla dorosłych oraz **przycisku ręcznego rozłączenia kanału** w oknie szczegółów pojedynczej pozycji.
4. **Kopia zapasowa na Dysku Google (S6 / backup):**  
   Powstał gotowy, szyfrowany silnik pakowania ustawień i bezpieczny format pliku pomocniczego, ale **brakuje jeszcze okna logowania do konta Google** oraz przycisku w Ustawieniach do ręcznego wysłania/przywrócenia kopii.
5. **Nowoczesny bufor transmisji i nagrywania na żywo — „Stream Hub” (P8):**  
   Lekki bufor kołowy (8 MB) i obsługa odtwarzania rosnącego nagrania są gotowe i przetestowane jako niezależny moduł, ale **celowo nie zostały jeszcze podpięte pod główny ekran odtwarzacza** — obecnie wideo i Timeshift działają na sprawdzonym silniku własnym OwnTV, aby uniknąć niestabilności przed dedykowanym etapem prac nad nagrywaniem (DVR).
6. **Kopia haseł bezpośrednio w bazie źródeł (P12):**  
   Z powodu żelaznej zasady nienaruszania schematu bazy danych oryginału (zero nowych migracji), sejf szyfruje dane dodatkowe i logi, natomiast główne wpisy kont w tabeli źródeł zachowały dotychczasowy format OwnTV.

---

## 4. Co zostało świadomie pominięte (decyzje projektowe i ograniczenia licencyjne)

1. **Zero kopiowania kodu z repozytoriów o zamkniętej licencji lub bez licencji:**  
   Projekty o licencji niekomercyjnej (`Lumora`, `StreamVault-IPTV`, `crispy-tivi`) oraz bez licencji (`ChuchPlayer`) posłużyły wyłącznie jako inspiracja dla samej koncepcji działania (np. porządkowania pamięci przewodnika EPG) — **nie skopiowano z nich ani jednej linijki kodu**.
2. **Brak przebudowy 4-poziomowego dopasowywania EPG i kolejki ponawiania kolizji nagrań (`0/1/2/4s`):**  
   Pozostawiono domyślne parowanie kanałów z OwnTV (wsparte aliasami `epg.ovh`), zamiast przepisywać cały algorytm dopasowywania od zera; harmonogram wielokrotnego ponawiania nagrań odłożono razem z etapem DVR.
3. **Brak „ręcznego przeklikiwania” wszystkich ekranów i 60-minutowego testu wideo na żywo:**  
   Zgodnie z ustaleniem dotyczącym oszczędności czasu i budżetu tokenowego, pomiary szybkości, zużycia pamięci, mechanizmu ratowania strumienia oraz bezpieczeństwa logów wykonano **automatycznie na fizycznym JMGO** za pomocą wbudowanego wyzwalacza testowego na prawdziwej bazie 3,86 mln rekordów.  
   - **Co to oznacza dla UX:** liczby techniczne są w pełni prawdziwe i zmierzone na realnym urządzeniu, natomiast **warto jeszcze krótko przeklikać pilotem nowy ekran Ustawień oraz przejścia między kafelkami na żywo**, ponieważ w tym końcowym przebiegu nie wykonywano ręcznego 60-minutowego zappingu ani profilowania graficznego Perfetto.

---

## 5. Dodatkowe usprawnienia wykryte i wdrożone w trakcie testów na JMGO

Podczas pomiarów na fizycznym projektorze wyszły na jaw konkretne wąskie gardła, których nie było widać w samej analizie teoretycznej:

1. **Zwalnianie zapisu przy kolejnych listach:** w bazowym OwnTV indeksy bazy spowalniały dopisywanie drugiej i kolejnych list aż do `13,5 s` na paczkę. Odpinanie ciężkich indeksów tylko na czas masowego zapisu obniżyło ten czas do `~4,6–5,5 s`.
2. **Kalibracja paczek zapisu pod wolniejszą pamięć flash TV:** test na pamięci eMMC projektora pokazał, że partie po `1000` wierszy działają prawie **2 razy szybciej** (`572 ms`) niż domyślne małe paczki po `128` wierszy (`1091 ms`).
3. **Usunięcie zapisu surowego EPG na dysk:** na urządzeniach z mniejszą pamięcią wyłączono zapisywanie tymczasowej kopii rozpakowanego XML (~155 MB zbędnych zapisów przy każdym źródle).
4. **Dedykowany indeks pod widok „Wszystkie kanały”:** bez niego zapytanie o pierwsze okno alfabetyczne trwało ponad **2,1 s** — po dodaniu indeksu spadło do **7 ms**.
5. **Uproszczenie kolejności wyników wyszukiwarki EPG:** usunięcie ciężkiego sortowania wewnątrz 2,68 mln pozycji zbiło najdłuższe przycięcia wyszukiwarki z **2,23 s** do **119 ms**.
6. **Strumieniowe łączenie filmów bez trzymania wszystkiego w RAM:** zamiast ładować setki tysięcy filmów naraz do pamięci podczas szukania duplikatów, aplikacja czyta je po kolei jednym strumieniem — zużycie pamięci w szczycie spadło z **456 MB do 350 MB** (a samej pamięci obiektów o **40%**).
