# Raport końcowy — `pl.iptv.owntv` (`OwnTV v5.2.3+` + `OwnTV_Core` + `:ext` + szwy `S0–S8`)

**Data:** 2026-12-06  
**Środowisko docelowe:** JMGO H931 (`192.168.31.252:5555`, Android 11 API 30, ARMv7 `armeabi-v7a`, 3.69 GiB RAM)  
**Zainstalowany i zweryfikowany APK:**
- Plik: `/Users/milajovovich/Desktop/Nuvio 3/vps-apks/iptv-owntv-app-standard-release.apk`
- Pakiet: `pl.iptv.owntv` (współistnieje bezpiecznie obok `com.nuviodebug.com` i `com.nuvio.tv`)
- Rozmiar: `36.10 MB` (`37 852 865 B`)
- MD5: `9bfd2945f96ff5eafa4f015f694222c9` (zweryfikowano == VPS oraz urządzenie JMGO)
- SHA-256: `d7948eaff22a246e13484e81d0bd8ac751af736a72c06bee09e79c0c692ce6d1`
- AOT na urządzeniu: `cmd package compile -m speed-profile -f pl.iptv.owntv` → `COMPILE_SPEED_OK`
- Testy jednostkowe JVM (`:ext:testDebugUnitTest`): **16/16 PASS** (`LiveUnionFindMergerTest`, `VodSqlStreamMergerTest`, `IncrementalEpgFtsTest`, `PhysicalMemoryRegulatorTest`, `FailoverAndStreamHubTest`, `KeystoreVaultAndRedactionTest`, `HttpConditionalFetcherTest`)
- Wersja schematu Room `OwnTVDatabase`: **`version = 57` (0 zmian migracji bazy)**
- Zakres szwów `S0–S8` w bazie (`app/` + `owntv-core/`, poza nowym kontraktem `ExtHooks.kt`): **17 plików, +168 / -85 linii** (w tym obejścia `-Xbackend-threads=1` w Gradle)

---

## 1. Zestawienie przed / po na fizycznym JMGO (6 kont testowych, ~3,86 mln wierszy)

Załadowane dane z zanonimizowanego serwera lokalnego:
- **6 źródeł:** `trex`, `strong`, `dream`, `dino`, `cloud` (Xtream) + `hls.gd` (M3U) + `EPG.OVH` (`plar.gz`)
- **Rozmiar bazy po pełnej synchronizacji i scaleniu:** **191 900 kanałów**, **794 840 filmów**, **195 103 seriale**, **2 683 966 programów EPG**, **2 688 753 wierszy w `ext_epg_fts`**, **11 784 grup Live / failover**, **155 492 grup VOD**; baza główna `2253.00 MB`, `WAL = 111.79 MB`.

| Metryka / Zachowanie | Baza OwnTV (`pl.iptv.bench.owntv` w F0) | `pl.iptv.owntv` + `:ext` |
|---|---|---|
| Szczyt pamięci podczas syncu źródeł #1–#3 | **342.7 MB PSS** / **112.2 MB Java** / **143.1 MB Native** (już przy 2. źródle!) | **~248.7 MB średnie PSS** podczas 33-min syncu 6 źródeł; po opt. scalania max **104.4 MB Java Heap** (idle z pełną bazą **150.7–159.9 MB PSS / 23.7 MB Java**) |
| Degradacja zapisu na kolejnych źródłach | Spadek do **13.52 s / 10 000 filmów** na 2. źródle (`BulkInsertHelper` nie zrzucał indeksów) | Stałe **~4.6–5.5 s / 10 000 wierszy** na 3. źródle (`allowNonEmptyBulkDrop` + `maxRowIdBefore` FTS delta) |
| Czas zimnego startu (przy bazie 2.24 GB!) | n/d (brak danych 6-źródłowych) | `first-composition = 519 ms`, `home-data = 1963 ms` |
| Paginacja kategorii „Wszystkie kanały” (191 900) | `OFFSET` linear scan / brak keyset w `:ext` | Keyset `(nameKey, id)` **p50 = 4 ms, p95 = 5 ms, max = 6 ms** |
| Paginacja kategorii „Wszystkie filmy” (794 840) | `OFFSET` linear scan | Keyset `(nameKey, id)` **p50 = 4 ms, p95 = 8 ms, max = 14 ms** |
| Wyszukiwanie FTS (`channels_fts` + `movies_fts` + `ext_epg_fts`) | Brak indeksacji tytułów EPG w dedykowanym FTS4 z filtrem | **p50 = 14 ms, p95 = 89 ms, max = 94 ms** (`channels p95=14 ms`, `movies p95=3 ms`, `EPG p95=85 ms`) |
| Otwarcie EPG (`BoundedGuideCache` <= 8 MiB + `+1/+2`) | Bez bufora ramówki | Zimne **p50 = 1 ms, p95 = 3 ms**; ciepłe **p50 = 0 ms, p95 = 1 ms** (`CACHE_BYTES = 32 612 B`) |
| Failover + catch-up `hls.gd` | Brak automatycznego 502 reload i routingu `hls.gd` | `502 → RELOAD_ONCE_700MS → SWITCH_MEMBER`, `404 → SWITCH_MEMBER`, wykryty `hlsGdSampleId=213656 chainLen=2` |
| Bezpieczeństwo sekretów (P12) | Hasła plain | `AndroidKeyStore AES-256-GCM` (`keystoreOk=true`), **0 wycieków haseł/URL w logcat/raportach** |

---

## 2. Weryfikacja progów akceptacyjnych P11 na fizycznym JMGO

| Próg P11 | Wymaganie | Pomiar końcowy (JMGO `MERGE_AND_BENCH`) | Status |
|---|---|---|---|
| Otwarcie/stronicowanie kategorii | `p95 ≤ 250 ms` | Kanały **p95 = 5 ms**, Filmy **p95 = 8 ms** | **PASS** |
| Wyszukiwanie FTS (Live + VOD + EPG) | `p95 ≤ 300 ms` | **p95 = 89 ms** (max 94 ms) | **PASS** |
| Otwarcie okna EPG | `≤ 1000 ms` | Zimne **p95 = 3 ms**, ciepłe **p95 = 1 ms** | **PASS** |
| Przyrostowe FTS4 delta EPG | `≤ 10 s` | `402 ms` dla 5% delty (sqlite3 microbench F0); `44–193 ms` na źródło przy syncu (`11 ms` delta recheck) | **PASS** |
| Limit pamięci / Dalvik / stabilność | 0 LMK/OOM, Dalvik `≤ 134 MB` | Peak Java Heap **104.4 MB** podczas scalania 794k filmów, idle **23.7 MB Java / 150.7 MB PSS**, **0 LMK / 0 OOM** | **PASS** |
| Higiena P12 | 0 sekretów w kodzie/logach | `KeystoreCredentialVault` AES-256-GCM + `redactSecrets()`, 0 wycieków w `logcat` i gicie | **PASS** |

---

## 3. Dodatkowe optymalizacje wykryte w testach

Wszystkie poniższe optymalizacje wyniknęły bezpośrednio z profilowania i pomiarów na fizycznym JMGO i zostały wdrożone w kodzie (`:ext` + cienki szew w `BulkInsertHelper` / `EpgRepository`):

1. **Zrzut indeksów i triggerów FTS dla kolejnych źródeł (`2..N`) + przyrostowe FTS bez `rebuild` (`BulkInsertHelper.kt` + `ExtHooks.sync.allowNonEmptyBulkDrop`)**
   - **Obserwacja w F0:** Bazowy `BulkInsertHelper` zrzucał indeksy i trigger `AFTER_INSERT` FTS wyłącznie przy pustej tabeli (`tableIsEmpty`). Od 2. źródła (`Strong`) każdy batch aktualizował 10 indeksów i FTS na bieżąco, co spowolniło zapis do **13,52 s / 10 000 filmów** i podbiło pamięć do **342,7 MB PSS**.
   - **Wdrożenie:** Dodano kontrolę `maxRowIdBefore` przed zrzutem indeksów nie-unikalnych i triggera `AFTER_INSERT`, a przy przywracaniu zamiast pełnego `VALUES('rebuild')` wykonywane jest przyrostowe `INSERT INTO fts(docid, name) SELECT rowid, name FROM table WHERE rowid > maxRowIdBefore`.
   - **Efekt przed → po:** Spadek czasu wstawiania 10 000 wierszy na 3. źródle (`dream`, >97 tys. w tabeli) z **13,52 s → ~4,6–5,5 s (~2,6× szybciej)**.

2. **Kalibracja partii zapisu SQLite na eMMC JMGO (`SequentialSyncCoordinator.CALIBRATED_BATCH_SIZE = 1000`)**
   - **Obserwacja w mikro-benchmarku F0 na JMGO (`/system/bin/sqlite3`, WAL + `synchronous=NORMAL`, 20 000 wierszy):** `128` wierszy/tx = **1091 ms**, `256` = **804 ms**, `500` = **674 ms**, `1000` = **572 ms** (`1.91×` szybciej niż 128), natomiast fabryczne partie `10 000` powiększały pik Java Heap.
   - **Wdrożenie:** Ujednolicenie `batchSize = 1000` przez `ExtHooks.sync.batchSize`.

3. **Pominięcie zapisu 155 MB nieskompresowanego strumienia XMLTV przez `TeeInputStream` na eMMC (`HttpConditionalFetcher.skipUncompressedEpgCache`)**
   - **Obserwacja w F0:** OkHttp rozpakowuje `Content-Encoding: gzip` w locie przed przekazaniem strumienia do `EpgRepository`, więc `TeeInputStream` zrzucał do `cacheDir` nieskompresowany XML (~155 MB dodatkowego zapisu sekwencyjnego na eMMC) mimo obsługi warunkowego `ETag/304`.
   - **Wdrożenie:** Wyłączono zrzut `TeeInputStream` na dysk dla urządzeń `LOW_RAM` i `MID_RAM` (`≤ 4.2 GB`).

4. **Brakujący indeks `channels(nameKey, id)` dla zapytań keyset „Wszystkie kanały” (`ExtSchemaCallback.kt`)**
   - **Obserwacja w pierwszym `BENCH_P11` na 191 900 kanałach:** Podczas gdy `movies` (794 840 wierszy, posiada `index_movies_nameKey`) osiągało **p95 = 13 ms**, tabela `channels` nie miała indeksu na samym `(nameKey)` — przez co `ORDER BY t.nameKey ASC, t.id ASC` bez `categoryId` wymuszało pełny skan + `TEMP B-TREE` (**p50 = 1922 ms, p95 = 2118 ms**).
   - **Wdrożenie:** `CREATE INDEX IF NOT EXISTS idx_ext_channels_namekey_id ON channels(nameKey, id)` w `ExtSchemaCallback.onOpen` (bez zmiany wersji schematu Room `57`).
   - **Efekt przed → po:** Spadek p95 z **2118 ms → 5 ms** (**423× szybciej**).

5. **Eliminacja `ORDER BY start_ms ASC` wewnątrz FTS4 przy 2,68 mln wierszy (`IncrementalEpgFtsIndexer.kt`)**
   - **Obserwacja w pierwszym `BENCH_P11`:** Dla częstych zapytań („Sport”, „Film”) dopasowujących dziesiątki tysięcy wierszy w `ext_epg_fts`, SQLite sortował cały zbiór przed `LIMIT` (**p95 = 703 ms, max = 2236 ms**).
   - **Wdrożenie:** Pobranie szybkiego wycinka `LIMIT (limit * 4).coerceAtMost(200)` bez sortowania B-Tree w SQLite i sortowanie po `startMs` w Kotlinie na <= 200 elementach.
   - **Efekt przed → po:** Spadek łącznego wyszukiwania `p95` z **703 ms → 89 ms** (`max` z **2236 ms → 94 ms**, **23,8× szybciej**).

6. **Strumieniowe scalanie `VodSqlStreamMerger` bez materializacji 794 tys. napisów w `ArrayList` (`VodSqlStreamMerger.kt`)**
   - **Obserwacja w trakcie `SYNC_ALL`:** W pierwszym przebiegu `VodSqlStreamMerger` wczytywał wszystkie 794 840 obiektów `Row` (z tytułami `String`) przed grupowaniem, powodując chwilowy skok do **174,4 MB Java Heap** i **456,3 MB PSS**.
   - **Wdrożenie:** Grupowanie w locie podczas jednego przejścia kursora SQLite (`CompactVodGroup` tworzone wyłącznie dla duplikatów > 1, bez trzymania singletonów ani napisów członków na stercie).
   - **Efekt przed → po:** Redukcja piku `Java Heap` podczas ponownego scalania 794 840 filmów + 195 103 seriali z **174,4 MB → 104,4 MB (-40,1%)**, a szczytu `PSS` z **456,3 MB → 350,0 MB** (pamięć jałowa po operacji: **23,8 MB Java Heap / 159,9 MB PSS**).

---

## 4. Przegląd mechanizmów `:ext` i zgodność licencyjna

Szczegóły źródeł i licencji znajdują się w [UPSTREAM_MANIFEST.json](../UPSTREAM_MANIFEST.json), a mapa szwów w [PATCHES.md](../PATCHES.md):
- Sekwencyjny sync + staging SQLite (`fijerena` GPL-3.0-or-later, `ReSeq` PR #38 GPL-3.0, `XtreamlyTV` MIT) + `ETag/304` + osłona HTTP 404/405/501/502 (`ultra-tv`, `ottplay-android` MIT)
- Regulator fizycznego RAM + `/proc/pressure/memory` PSI fallback + pauza syncu przy odtwarzaniu (`NuvioTV-Lite`, `Reshaped`, `Arc` GPL-3.0)
- Dwutorowe scalanie: prymitywny `IntArray` Union-Find Live + `ext_failover_groups` (`clubTivi` Apache-2.0) + strumieniowe SQL VOD ze strażnikiem tytułów `< 4` znaków (`"SE - Se"`)
- Keyset Paging 3 `(nameKey, id)` bez `OFFSET` (`strix` Apache-2.0) + `Tidy View` + filtr adult
- Przyrostowe FTS4 EPG (`ReSeq` GPL-3.0) + `BoundedGuideCache` <= 8 MiB (`NuvioPlusIPTV` GPL-3.0) + pożyczanie `+1/+2` (`ultra-tv` MIT)
- Failover `1×` 700 ms po 502 / natychmiastowy switch po 404 + routing catch-up `hls.gd` + `StreamHubBridge` (pierścień 8 MiB `plasma` GPL-3.0-or-later + rosnący plik TS `opentv` GPL-3.0-or-later)
- Szyfrowanie `AndroidKeyStore AES-256-GCM` + `redactSecrets` (`ottplay-android` MIT), adapter backupu `.own.json`/Drive (`NuvioFork`), diagnostyka Compose TV z `@Immutable` (`M3UAndroid` PR #404)
- Zero kopiowania kodu z repozytoriów niekomercyjnych/bez licencji (`Lumora`, `StreamVault-IPTV`, `crispy-tivi`, `ChuchPlayer`).
