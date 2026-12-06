# Dokumentacja szwów S0–S8 (`iptv-owntv`)

Wszystkie rozszerzenia znajdują się w izolowanym module Gradle `:ext`. W bazie `OwnTV` i `OwnTV_Core` pozostawiono **wersję bazy Room = 57** oraz minimalne szwy SPI przez nowy plik kontraktowy `owntv-core/core/src/main/java/tv/own/owntv/core/ext/ExtHooks.kt`.

## Szwy S0–S8 w kodzie bazowym
- **S0 (DI + Baza `ext_*` bez migracji Room):**
  - `app/src/main/java/tv/own/owntv/OwnTVApp.kt`: rejestracja `extModule` w Koin, wywołanie `ExtBootstrap.install(...)`, delegacja limitu Coil MemoryCache do `ExtHooks.memory.imageCacheBytes(...)`.
  - `owntv-core/core/src/main/java/tv/own/owntv/core/di/DatabaseModule.kt`: rejestracja wszystkich `RoomDatabase.Callback` z Koin (`ExtSchemaCallback.onOpen(SQLiteConnection)` tworzy tabele `ext_*`, `ext_epg_fts` oraz ustawia PRAGMA RAM).
- **S1 (Regulator RAM + PSI):**
  - `owntv-core/core/src/main/java/tv/own/owntv/core/player/PlayerBudget.kt`: delegacja do `ExtHooks.memory.computePlayerBudget(context)` (klasyfikacja po fizycznym RAM z ignorowaniem `largeHeap` + `/proc/pressure/memory`).
- **S2 (Sekwencyjny sync, staging SQLite, ETag/304, `#EXTGRP`, optymalizacja F0 non-empty bulk + incremental FTS):**
  - `owntv-core/core/src/main/java/tv/own/owntv/core/sync/SyncManager.kt`: serializacja źródeł przez `ExtHooks.sync.withSerializedSync(...)` + wywołanie `onSourceSynced`.
  - `owntv-core/core/src/main/java/tv/own/owntv/core/sync/XtreamSyncer.kt`: `phaseConcurrency` (1 zamiast 3), kolejność Live-first (LIVE -> SERIES -> MOVIES), kalibrowany w F0 rozmiar partii (`batchSize`).
  - `owntv-core/core/src/main/java/tv/own/owntv/core/database/BulkInsertHelper.kt`: zrzucanie indeksów i triggera `AFTER_INSERT` FTS również dla niepustych tabel (`allowNonEmptyBulkDrop`) + przyrostowe dopisywanie FTS (`WHERE rowid > maxRowIdBefore`) zamiast pełnego `rebuild`.
  - `owntv-core/core/src/main/java/tv/own/owntv/core/parser/M3uParser.kt`: obsługa dyrektywy `#EXTGRP:` gdy brak `group-title`.
  - `owntv-core/core/src/main/java/tv/own/owntv/core/network/HttpClient.kt` + `EpgRepository.kt`: obsługa nagłówków `If-None-Match` / `If-Modified-Since` oraz odpowiedzi `304 Not Modified`, pominięcie zapisu 155 MB nieskompresowanego `TeeInputStream` na eMMC przy ograniczonej pamięci oraz powiadomienie `ExtHooks.epg.onEpgSynced`.
- **S5 (Playback guard, failover 502/404, priorytet catch-up `hls.gd`):**
  - `owntv-core/core/src/main/java/tv/own/owntv/core/live/LiveArchiveUrls.kt`: przekierowanie `forProgramme()` przez `ExtHooks.archiveFailover.resolvePreferredArchiveUrl(...)`.
  - `owntv-core/player-core/src/main/java/tv/own/owntv/player/LiveTuneController.kt`: ustawianie `setPlaybackActive(true/false)` oraz reakcja na HTTP 502 (`1×` auto-reload 700 ms) i 404 (switch) przez `ExtHooks.archiveFailover.onStreamError(...)`.
- **S6 (Przyrostowe FTS4 EPG + BoundedGuideCache <= 8 MB + pożyczanie `+1/+2`):**
  - `owntv-core/core/src/main/java/tv/own/owntv/core/content/SearchReader.kt`: odczyt `ExtHooks.epg.searchEpgFts(...)` przed fallbackiem Room `epgDao.searchTitles`.
  - `owntv-core/core/src/main/java/tv/own/owntv/core/live/GuideReader.kt`: owijka `ExtHooks.epg.cachedGuideRow(...)` obsługująca bufor LRU do 8 MiB oraz pożyczanie ramówki `+1`/`+2`.
