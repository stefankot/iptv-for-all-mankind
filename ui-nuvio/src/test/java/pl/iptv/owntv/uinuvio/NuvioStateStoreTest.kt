package pl.iptv.owntv.uinuvio

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.iptv.owntv.ext.memory.PhysicalMemoryRegulator
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioMyListEntry
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioRecentEntry
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import pl.iptv.owntv.uinuvio.engine.NuvioWatchStatus
import java.io.File

class NuvioStateStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun testContext(): Context {
        val root = tempFolder.root
        val spMap = HashMap<String, Any?>()
        val sp = object : SharedPreferences {
            override fun getAll(): MutableMap<String, *> = spMap.toMutableMap()
            override fun getString(key: String?, defValue: String?): String? = spMap[key] as? String ?: defValue
            @Suppress("UNCHECKED_CAST")
            override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
                (spMap[key] as? Set<String>)?.toMutableSet() ?: defValues
            override fun getInt(key: String?, defValue: Int): Int = (spMap[key] as? Int) ?: defValue
            override fun getLong(key: String?, defValue: Long): Long = (spMap[key] as? Long) ?: defValue
            override fun getFloat(k: String?, defValue: Float): Float = (spMap[k] as? Float) ?: defValue
            override fun getBoolean(key: String?, defValue: Boolean): Boolean = (spMap[key] as? Boolean) ?: defValue
            override fun contains(key: String?): Boolean = spMap.containsKey(key)
            override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
                override fun putString(k: String?, v: String?) = apply { if (k != null) spMap[k] = v }
                override fun putStringSet(k: String?, v: MutableSet<String>?) = apply { if (k != null) spMap[k] = v?.toSet() }
                override fun putInt(k: String?, v: Int) = apply { if (k != null) spMap[k] = v }
                override fun putLong(k: String?, v: Long) = apply { if (k != null) spMap[k] = v }
                override fun putFloat(k: String?, v: Float) = apply { if (k != null) spMap[k] = v }
                override fun putBoolean(k: String?, v: Boolean) = apply { if (k != null) spMap[k] = v }
                override fun remove(k: String?) = apply { spMap.remove(k) }
                override fun clear() = apply { spMap.clear() }
                override fun commit(): Boolean = true
                override fun apply() {}
            }
            override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
            override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        }
        return object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = root
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = sp
            override fun getSystemService(name: String): Any? = null
        }
    }

    @Test
    fun handlesTruncatedJsonWithoutCrashAndRejectsEmptyRailCache() {
        val ctx = testContext()
        val nuvioDir = File(ctx.filesDir, "nuvio_ui").apply { mkdirs() }
        File(nuvioDir, "resumes.json").writeText("[{\"cid\": 1, \"title\": ") // urwany EOF JSON
        File(nuvioDir, "niunia_rail_0_all.json").writeText("") // pusty plik

        val store = NuvioStateStore(ctx, PhysicalMemoryRegulator(ctx))
        store.ensureLoaded()
        assertTrue(store.resumes.value.isEmpty())
        assertTrue(store.loadRailCache(0L, "all", System.currentTimeMillis()).isEmpty())

        // Twardy zakaz zapisu pustego paska kafelkow
        store.saveRailCache(0L, "all", emptyList())
        assertFalse(File(nuvioDir, "niunia_rail_0_all.json").readText().startsWith("["))
    }

    @Test
    fun guestModeBlocksHistoryAndMyListAndUnavailableExpiresAfter24h() {
        val ctx = testContext()
        val store = NuvioStateStore(ctx, PhysicalMemoryRegulator(ctx))
        store.ensureLoaded()

        store.updatePrefs { it.copy(guestMode = true) }
        store.recordRecent(NuvioRecentEntry(10L, "Wiadomości", 100L, 200L, 150L, isArchive = false))
        assertTrue(store.recents.value.isEmpty())

        store.updatePrefs { it.copy(guestMode = false) }
        store.recordRecent(NuvioRecentEntry(10L, "Wiadomości", 100L, 200L, 150L, isArchive = false))
        assertEquals(1, store.recents.value.size)

        val item = NuvioMyListEntry("k1", "Film", 10L, "TVP", "tvp1", 1000L, 2000L, 1500L)
        assertTrue(store.toggleMyList(item))
        assertTrue(store.isInMyList("k1"))
        assertFalse(store.toggleMyList(item))
        assertFalse(store.isInMyList("k1"))

        val t0 = 1_700_000_000_000L
        store.markChannelUnavailable(77L, nowMs = t0)
        assertTrue(store.isUnavailable(77L, nowMs = t0 + 1_000L))
        assertFalse(store.isUnavailable(77L, nowMs = t0 + 25L * 3_600_000L))

        val ch = NuvioChannel(10L, 1L, null, "TVP 1", "TVP 1", null, "http://x", "orig.epg", 1, true, 7, null, null)
        assertEquals("orig.epg", store.effectiveEpgId(ch))
        store.setManualEpg(10L, "custom.epg")
        assertEquals("custom.epg", store.effectiveEpgId(ch))
        store.setManualEpg(10L, "")
        assertNull(store.effectiveEpgId(ch))
        store.setManualEpg(10L, NuvioStateStore.MANUAL_EPG_NONE)
        assertTrue(store.isGuideDisabled(10L))
        assertNull(store.effectiveEpgId(ch))
    }

    @Test
    fun followWatchLogAutoFollowAndRemindersWork() {
        val ctx = testContext()
        val store = NuvioStateStore(ctx, PhysicalMemoryRegulator(ctx))
        store.ensureLoaded()

        // 2 obejrzane odcinki -> auto-obserwacja serialu
        store.recordWatchProgress("Ranczo (101)", "e101", 2_500_000L, 2_700_000L)
        assertEquals(NuvioWatchStatus.WATCHED, store.watchStatusFor("Ranczo (102)", "e101"))
        assertFalse(store.isFollowingShow("Ranczo"))

        store.recordWatchProgress("Ranczo (102)", "e102", 2_600_000L, 2_700_000L)
        assertTrue(store.isFollowingShow("Ranczo"))

        // Reczne odznaczenie i ponowne wlaczenie obserwacji
        assertFalse(store.toggleFollowShow("Ranczo"))
        assertFalse(store.isFollowingShow("Ranczo"))

        // Przypomnienia
        val ch = NuvioChannel(22L, 1L, null, "TVP 2", "TVP 2", null, "http://x", "tvp2.pl", 2, true, 7, null, null)
        val t0 = 1_800_000_000_000L
        val upcoming = NuvioProgramme(1L, 1L, "tvp2.pl", t0 + 120_000L, t0 + 3_720_000L, "Film wieczorny")
        assertTrue(store.toggleReminder(ch, upcoming))
        assertTrue(store.isReminded(ch.id, upcoming.startMs))
        val due = store.dueReminder(nowMs = t0)
        assertEquals("Film wieczorny", due?.title)
        store.dismissReminder(due!!.key)
        assertFalse(store.isReminded(ch.id, upcoming.startMs))

        // Preferencje kraju, czystych nazw i ukrytych polek
        store.updatePrefs {
            it.copy(
                preferredCountry = "PL",
                onlyPreferredCountry = true,
                cleanChannelNames = false,
                hiddenDiscoverRows = setOf("evening"),
            )
        }
        assertEquals("PL", store.prefs.value.preferredCountry)
        assertTrue(store.prefs.value.onlyPreferredCountry)
        assertFalse(store.prefs.value.cleanChannelNames)
        assertTrue("evening" in store.prefs.value.hiddenDiscoverRows)
    }

    @Test
    fun migratesLegacyMyListIntoFollowedShowsOnLoad() {
        val ctx = testContext()
        val nuvioDir = File(ctx.filesDir, "nuvio_ui").apply { mkdirs() }
        File(nuvioDir, "my_list.json").writeText(
            """[{"key":"1|1000|Morderstwo w Limoges (odc. 3)","title":"Morderstwo w Limoges (odc. 3)","cid":1,"cname":"13 Ulica","epg":"13ulica.pl","start":1000,"stop":5000,"at":1700000000000}]""",
        )

        val store = NuvioStateStore(ctx, PhysicalMemoryRegulator(ctx))
        store.ensureLoaded()
        assertTrue(store.isFollowingShow("Morderstwo w Limoges"))
        assertTrue(store.followedShows.value.any { it.title == "Morderstwo w Limoges" })
    }
}
