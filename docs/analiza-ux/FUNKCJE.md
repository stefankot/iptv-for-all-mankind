# Aplikacja IPTV `pl.iptv.owntv` — co wiemy przed testami (07.12)

Źródło: dokumenty .md (bez kodu), streszczenie agenta (haiku). Szczegóły: `iptv-owntv/extras/OwnTV_Master_Product_Brief.md`, `iptv-owntv/USER_GUIDE.md`, `iptv-handoff/`.

- Baza: OwnTV (Kotlin + Compose for TV, GPLv3; w dokumentach applicationId `tv.own.owntv`, na JMGO działa jako `pl.iptv.owntv`, aktywność `tv.own.owntv.MainActivity`, wersja 99.99.99, wgrana 07.12 22:00 CST).
- Oryginał OwnTV ma boczne menu (Szukaj, Główna, Live TV, Sport, Przewodnik, Filmy, Seriale, Pobrane, Więcej). Wersja na JMGO ma INNY, własny układ (skórka w stylu Niunia): górne pigułki Szukaj · Dziś · Odkrywaj · Ustawienia + zegar, rząd „Wznów”, chipy kategorii, siatka przewodnika na Głównej.
- Funkcje bazy (mogą być ukryte w tej wersji): zapping CH+/CH−, lista kanałów w odtwarzaczu, ostatnie kanały, wpisanie numeru; przewodnik XMLTV z przypomnieniami; catch-up do 7 dni, cofanie na żywo, „od początku”; nagrywanie; multiview; VOD filmy/seriale z wznawianiem; wyszukiwanie live/programy/filmy/seriale; ulubione, historia; profile z PIN, tryb dla dzieci; odtwarzacz: ścieżki dźwięku/napisów, proporcje, informacje o strumieniu; ustawienia (12 grup, wygląd, rozmiar czcionki); dodawanie playlisty (QR z telefonu, wpisanie, import).
- Źródło treści: polski dostawca Xtream (dane dostępowe już wpisane — NIE ruszać). Brak trybu demo.
- Znane ograniczenia z dokumentów: catch-up u dostawcy działa niestabilnie (4/14 prób), adresy strumieni wygasają po 8–12 h, wydajność na słabym sprzęcie nie była mierzona.
- Wcześniejszy audyt (`plan/ux/iptv/WYNIKI.md`, 26.11) dotyczył zakładki IPTV w forku Nuvio: pusta lista krajów, szukanie prowadziło do nieemitowanych programów, Wstecz z wyników wracało do przewodnika, „Odkrywaj” ładowało się 6,8 s, ulubione gubiły kanały usunięte przez dostawcę, start ekranu ~100 s.
