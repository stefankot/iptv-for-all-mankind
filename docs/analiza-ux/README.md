# Analiza UX i struktury aplikacji IPTV (07.12.2026)

Zacznij od `STRUKTURA-APLIKACJI.md`. Jest tam:
- struktura i funkcje interfejsu Niunia,
- porównanie z aplikacjami komercyjnymi,
- funkcje zgubione przy przejściu z forka Nuvio,
- pytania do nowej struktury.

Pozostałe pliki:

| Plik | Co zawiera |
| --- | --- |
| `WYNIKI.md` | audyt UX na projektorze JMGO: pomiary, 19 rekomendacji, co już jest w kodzie (do podłączenia), słownik „jedna nazwa”, przyciski pilota, zmiany i luki design systemu |
| `PARTIA1A.md`, `PARTIA1B.md`, `PARTIA2.md` | notatki z 20 ścieżek użytkownika (S01–S20) |
| `PARTIA3-spojnosc.md` | spójność słów i czytelność ze zrzutów (S22–S23) |
| `PARTIA3-urzadzenie.md` | wydajność (S21) i przypomnienia (S24) — pomiary na projektorze |
| `PARTIA4.md` | partia 4 na projektorze: przypomnienia nagrane (S24b, S24c), czas do dźwięku w 5 grupach (S21b), koniec archiwum (S18b), granica archiwum (S06b), program bez archiwum i rozjechana siatka (S13b) |
| `SCIEZKI.md` | lista ścieżek i persona |
| `FUNKCJE.md` | co wiedziano przed testami |
| `NIUNIA-DS.md` | skrót design systemu Niunia |
| `shots/` | zrzuty ekranu 960 px; nazwy jak w notatkach, np. `S01-01` |

Kod opisanego interfejsu jest w `ui-nuvio/` w tym repo.

Ścieżki `NuvioFork/…` i `nuvio-tv-interface/…` w plikach wskazują na lokalny folder właściciela. Fork Nuvio jest w prywatnym repo `stefankot/nuvio-tv-fork`.
