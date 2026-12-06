# Raport F0 — Pomiar bazowy OwnTV i kalibracja eMMC JMGO

## 1. Wyniki listy kontrolnej F0
1. **Przegląd `NuvioFork/plan/iptv/`:** potwierdzono profil docelowy JMGO (`192.168.31.252:5555`, Android 11 API 30, `armeabi-v7a`, ARMv7, 3.69 GiB RAM) oraz wnioski z aktualizacji 1205.
2. **Przegląd `OwnTV_Core` (`3edf94b`):**
   - `XtreamSyncer.kt`: `PHASE_CONCURRENCY = 3` (jednoczesny sync Live/Movies/Series), duże mapy ID (`remoteIds = HashSet<String>`), stałe rozmiary partii (`5_000` / `10_000`).
   - `BulkInsertHelper.kt`: zrzuca indeksy/trigger `AFTER_INSERT` FTS wyłącznie gdy tabela docelowa jest pusta (`eligible = freshSource && tableIsEmpty`); od 2. źródła wzwyż każdy batch aktualizuje wszystkie indeksy i FTS na bieżąco, a przy pierwszym źródle wykonuje pełny FTS `rebuild`.
   - `EpgRepository.kt`: brak nagłówków warunkowych `ETag`/`If-None-Match` (`304 Not Modified`), `TeeInputStream` zapisuje na eMMC rozkompresowany strumień XML (dla badanych list nawet ~155 MB I/O), brak dedykowanej tabeli FTS4 z filtrem placeholderów.
   - `PlayerBudget.kt`: próg `totalGb < 3.0` klasyfikuje JMGO (3.69 GiB) do koszyka `< 6.0` (128 MiB demuxer) zamiast profilu oszczędnego.
3. **Weryfikacja licencji:** `strix` (`Apache-2.0`), `plasma` (`GPL-3.0-or-later`), `fijerena` (`GPL-3.0-or-later`), `ReSeq` (`GPL-3.0`), `NuvioTV-Lite` (`GPL-3.0`), `NuvioPlusIPTV` (`GPL-3.0`), `ultra-tv` / `ottplay-android` / `XtreamlyTV` (`MIT`), `clubTivi` (`Apache-2.0`). Zakaz kopiowania kodu z `Lumora`, `StreamVault-IPTV`, `crispy-tivi`, `ChuchPlayer`.
4. **Gotowy APK bazowy:** pobrano `OwnTV-v5.2.2.apk` (MD5 `ec20b8a657c9810b55d7d5556ccd1e21`, `tv.own.owntv`).

## 2. Pomiar bazowy na fizycznym JMGO (`pl.iptv.bench.owntv`, `/tmp/iptv_f0_replay`)
- Źródło #1 (`Trex`): pełny sync LIVE (`55 617`), SERIES (`47 025`), MOVIES (`201 808`) = **164.2 s**; szczyt w trakcie #1: **293.2 MB PSS**, **112.2 MB Java Heap**, **114.3 MB Native Heap**.
- Po starcie 2. źródła (`Strong`, 155 próbek `memsample.sh`, t = 1..905 s):
  - **Szczyt PSS:** `342 739 KB` (**334.7 MiB / 342.7 MB**)
  - **Szczyt RSS:** `462 412 KB` (**462.4 MB**)
  - **Szczyt Java Heap:** `112 152 KB` (**112.2 MB**)
  - **Szczyt Native Heap:** `143 100 KB` (**143.1 MB**)
  - **Szczyt Graphics:** `42 076 KB` (**42.1 MB**)
  - Zapis filmów `MOVIES` zwolnił do **13.52 s / 10 000 wierszy** (logcat: `chunk=8 raw=10000 applyMs=13521`), ponieważ od 2. źródła `BulkInsertHelper` nie zrzuca indeksów/triggerów na niepustej tabeli.

## 3. Mikro-benchmark `/system/bin/sqlite3` na eMMC JMGO (`WAL + synchronous=NORMAL`)
- **Rozmiar partii zapisu (20 000 wierszy + indeks):**
  - `128` wierszy/tx: **1091 ms**
  - `256` wierszy/tx: **804 ms**
  - `500` wierszy/tx: **674 ms**
  - `1000` wierszy/tx: **572 ms** (**1.91× szybciej** niż 128 — kalibrujemy `EXT_BATCH_SIZE = 1000`)
- **Paginacja `vod` (200 000 wierszy, 10× zapytań po 50 wierszy przy pozycji 150 000):**
  - `OFFSET 150000`: **582 ms** (`SCAN TABLE vod USING INDEX idx_vod_sort`)
  - Keyset `(sort_key > ? OR (sort_key = ? AND id > ?))`: **209 ms** (**2.78× szybciej**, `SEARCH TABLE vod USING INDEX idx_vod_sort (sort_key>?)`)
- **FTS4 EPG (100 001 wierszy):**
  - Pełny `INSERT INTO fts(fts) VALUES('rebuild')`: **1384 ms**
  - Delta 5% (5 000 wierszy `DELETE` + `INSERT`): **402 ms** (**3.44× szybciej**)

## 4. Wnioski wdrożeniowe do `:ext` i szwów `S0–S8`
1. **Optymalizacja dodatkowa #1 (z F0):** rozszerzyć `BulkInsertHelper` przez szew `ExtHooks.sync.allowNonEmptyBulkDrop()` tak, by także dla 2..N źródła zrzucać indeksy i trigger `AFTER_INSERT` FTS, a po zakończeniu dopisać do FTS **wyłącznie przyrost (`WHERE rowid > maxRowIdBefore`)** zamiast pełnego `rebuild`.
2. **Optymalizacja dodatkowa #2 (z F0):** skalibrować rozmiar partii zapisu na eMMC JMGO (`1000` zamiast małych 128/256, oraz przy sekwencyjnym syncu 1000 dla kolejnych źródeł / 2500–5000 dla pustych, zamiast skoków 10 000 obciążających Java Heap).
3. **Optymalizacja dodatkowa #3:** dla zewnętrznych feedów XMLTV z obsługą `ETag/304` pominąć bezużyteczny zapis ~155 MB rozkompresowanego `TeeInputStream` na eMMC JMGO.
