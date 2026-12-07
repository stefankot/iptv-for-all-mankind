package pl.iptv.owntv.ext.db

import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import pl.iptv.owntv.ext.memory.PhysicalMemoryRegulator

/**
 * Installs isolated `ext_*` tables and FTS4 external guide index without touching OwnTV_Core's
 * Room schema version (`version = 57`), and tunes SQLite page cache according to physical RAM.
 */
class ExtSchemaCallback(
    private val memoryRegulator: PhysicalMemoryRegulator,
) : RoomDatabase.Callback() {

    override fun onOpen(connection: SQLiteConnection) {
        val cacheKb = memoryRegulator.sqliteCacheKb()
        runCatching {
            connection.execSQL("PRAGMA synchronous=NORMAL")
            connection.execSQL("PRAGMA cache_size=-$cacheKb")
            connection.execSQL("PRAGMA temp_store=MEMORY")
            connection.execSQL("PRAGMA wal_autocheckpoint=1000")
        }

        DDL_STATEMENTS.forEach { sql ->
            connection.execSQL(sql)
        }
        runCatching {
            connection.execSQL("CREATE INDEX IF NOT EXISTS idx_ext_channels_namekey_id ON channels(nameKey, id)")
        }
        seedDefaultAliases(connection)
    }

    private fun seedDefaultAliases(connection: SQLiteConnection) {
        val count = connection.prepare("SELECT COUNT(*) FROM ext_alias").use { stmt ->
            if (stmt.step()) stmt.getLong(0) else 0L
        }
        if (count > 0L) return

        val defaults = listOf(
            Triple("tvp1", "tvp1", "TVP1.pl"),
            Triple("tvp 1", "tvp1", "TVP1.pl"),
            Triple("tvp2", "tvp2", "TVP2.pl"),
            Triple("tvp 2", "tvp2", "TVP2.pl"),
            Triple("tvpinfo", "tvpinfo", "TVPInfo.pl"),
            Triple("tvp info", "tvpinfo", "TVPInfo.pl"),
            Triple("tvp sport", "tvpsport", "TVPSport.pl"),
            Triple("polsat", "polsat", "Polsat.pl"),
            Triple("polsat sport", "polsatsport", "PolsatSport1.pl"),
            Triple("polsat sport 1", "polsatsport", "PolsatSport1.pl"),
            Triple("tvn", "tvn", "TVN.pl"),
            Triple("tvn24", "tvn24", "TVN24.pl"),
            Triple("tvn 24", "tvn24", "TVN24.pl"),
            Triple("tvn7", "tvn7", "TVN7.pl"),
            Triple("canal plus sport", "canalplussport", "CanalPlusSport.pl"),
            Triple("canal+ sport", "canalplussport", "CanalPlusSport.pl"),
            Triple("eleven sports 1", "elevensports1", "ElevenSports1.pl"),
            Triple("eleven 1", "elevensports1", "ElevenSports1.pl"),
            Triple("eurosport 1", "eurosport1", "Eurosport1.pl"),
            Triple("eurosport 2", "eurosport2", "Eurosport2.pl"),
            Triple("hbo", "hbo", "HBO.pl"),
            Triple("pulstv", "tvpuls", "TVPuls.pl"),
            Triple("tv puls", "tvpuls", "TVPuls.pl"),
        )
        connection.execSQL("BEGIN")
        try {
            connection.prepare(
                "INSERT OR IGNORE INTO ext_alias(alias_key, target_key, epg_id, source_hint) VALUES (?, ?, ?, 'epg.ovh')",
            ).use { stmt ->
                defaults.forEach { (alias, target, epgId) ->
                    stmt.bindText(1, alias)
                    stmt.bindText(2, target)
                    stmt.bindText(3, epgId)
                    stmt.step()
                    stmt.reset()
                }
            }
            connection.execSQL("COMMIT")
        } catch (t: Throwable) {
            runCatching { connection.execSQL("ROLLBACK") }
            throw t
        }
    }

    companion object {
        val DDL_STATEMENTS = listOf(
            """
            CREATE TABLE IF NOT EXISTS ext_group (
                group_id INTEGER PRIMARY KEY AUTOINCREMENT,
                media_type TEXT NOT NULL,
                norm_key TEXT NOT NULL,
                display_title TEXT NOT NULL,
                primary_item_id INTEGER NOT NULL,
                member_count INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                UNIQUE(media_type, norm_key)
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS idx_ext_group_type ON ext_group(media_type, primary_item_id)",
            """
            CREATE TABLE IF NOT EXISTS ext_member (
                media_type TEXT NOT NULL,
                item_id INTEGER NOT NULL,
                group_id INTEGER NOT NULL,
                source_id INTEGER NOT NULL,
                quality_score INTEGER NOT NULL DEFAULT 0,
                has_catchup INTEGER NOT NULL DEFAULT 0,
                is_hlsgd INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(media_type, item_id)
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS idx_ext_member_group ON ext_member(group_id, quality_score DESC)",
            """
            CREATE TABLE IF NOT EXISTS ext_failover_groups (
                group_id INTEGER PRIMARY KEY,
                group_name TEXT NOT NULL,
                primary_channel_id INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS ext_failover_group_channels (
                group_id INTEGER NOT NULL,
                channel_id INTEGER NOT NULL,
                source_id INTEGER NOT NULL,
                priority INTEGER NOT NULL,
                is_hlsgd INTEGER NOT NULL DEFAULT 0,
                has_catchup INTEGER NOT NULL DEFAULT 0,
                catchup_days INTEGER NOT NULL DEFAULT 0,
                stream_url TEXT NOT NULL,
                PRIMARY KEY(group_id, channel_id)
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS idx_ext_fo_ch ON ext_failover_group_channels(channel_id)",
            """
            CREATE TABLE IF NOT EXISTS ext_alias (
                alias_key TEXT PRIMARY KEY,
                target_key TEXT NOT NULL,
                epg_id TEXT,
                source_hint TEXT
            )
            """.trimIndent(),
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS ext_epg_fts USING FTS4(
                programme_id INTEGER,
                source_id INTEGER,
                epg_channel_id TEXT,
                start_ms INTEGER,
                stop_ms INTEGER,
                title TEXT,
                tokenize=unicode61
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS ext_epg_fts_state (
                source_id INTEGER PRIMARY KEY,
                last_synced_ms INTEGER NOT NULL,
                max_programme_id INTEGER NOT NULL,
                indexed_rows INTEGER NOT NULL,
                filtered_placeholders INTEGER NOT NULL
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS ext_stage_channels (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                source_id INTEGER NOT NULL,
                remote_id TEXT NOT NULL,
                content_hash INTEGER NOT NULL,
                norm_key TEXT NOT NULL
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS idx_ext_stage_ch_src ON ext_stage_channels(source_id, remote_id)",
            """
            CREATE TABLE IF NOT EXISTS ext_stage_movies (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                source_id INTEGER NOT NULL,
                remote_id TEXT NOT NULL,
                title_sig TEXT NOT NULL,
                parsed_year INTEGER,
                content_hash INTEGER NOT NULL
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS idx_ext_stage_mov_src ON ext_stage_movies(source_id, remote_id)",
            """
            CREATE TABLE IF NOT EXISTS ext_stage_series (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                source_id INTEGER NOT NULL,
                remote_id TEXT NOT NULL,
                title_sig TEXT NOT NULL,
                parsed_year INTEGER,
                content_hash INTEGER NOT NULL
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS idx_ext_stage_ser_src ON ext_stage_series(source_id, remote_id)",
            """
            CREATE TABLE IF NOT EXISTS ext_etag_cache (
                url TEXT PRIMARY KEY,
                etag TEXT,
                last_modified TEXT,
                last_status INTEGER NOT NULL,
                last_checked_ms INTEGER NOT NULL
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS ext_sync_state (
                state_key TEXT PRIMARY KEY,
                state_value TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS ext_epg_extra (
                source_id INTEGER NOT NULL,
                epg_channel_id TEXT NOT NULL,
                start_ms INTEGER NOT NULL,
                icon_url TEXT,
                star_rating TEXT,
                country TEXT,
                directors TEXT,
                actors TEXT,
                sub_title TEXT,
                PRIMARY KEY (source_id, epg_channel_id, start_ms)
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS idx_ext_epg_extra_lookup ON ext_epg_extra(epg_channel_id, start_ms)",
        )
    }
}
