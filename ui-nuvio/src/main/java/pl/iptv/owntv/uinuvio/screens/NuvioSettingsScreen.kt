package pl.iptv.owntv.uinuvio.screens

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.useReaderConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.iptv.owntv.ext.memory.PhysicalMemoryRegulator
import pl.iptv.owntv.ext.merge.LiveUnionFindMerger
import pl.iptv.owntv.ext.merge.VodSqlStreamMerger
import pl.iptv.owntv.ext.player.FailoverAndArchiveRouter
import pl.iptv.owntv.uinuvio.R
import pl.iptv.owntv.uinuvio.catchup.NuvioProgrammeMetaResolver
import pl.iptv.owntv.uinuvio.ds.NuvioButton
import pl.iptv.owntv.uinuvio.ds.NuvioButtonKind
import pl.iptv.owntv.uinuvio.ds.NuvioClock
import pl.iptv.owntv.uinuvio.ds.NuvioColor
import pl.iptv.owntv.uinuvio.ds.NuvioListRow
import pl.iptv.owntv.uinuvio.ds.NuvioRowKind
import pl.iptv.owntv.uinuvio.ds.NuvioScreen
import pl.iptv.owntv.uinuvio.ds.NuvioSettingsSkeleton
import pl.iptv.owntv.uinuvio.ds.NuvioSpacing
import pl.iptv.owntv.uinuvio.ds.NuvioSurface
import pl.iptv.owntv.uinuvio.ds.NuvioSurfaceKind
import pl.iptv.owntv.uinuvio.ds.NuvioText
import pl.iptv.owntv.uinuvio.ds.NuvioTextVariant
import pl.iptv.owntv.uinuvio.ds.NuvioTone
import pl.iptv.owntv.uinuvio.ds.NuvioTrailing
import pl.iptv.owntv.uinuvio.engine.KeFreeChannels
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioPlaybackBridge
import pl.iptv.owntv.uinuvio.engine.NuvioStartDestination
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import tv.own.owntv.core.database.OwnTVDatabase
import java.io.File

private data class ExtTelemetryState(
    val snap: PhysicalMemoryRegulator.MemorySnapshot,
    val dbMb: Double,
    val walMb: Double,
    val ftsRows: Long,
    val liveGroups: Long,
    val vodGroups: Long,
)

@Composable
fun NuvioSettingsScreen(
    stateStore: NuvioStateStore,
    bridge: NuvioPlaybackBridge,
    memoryRegulator: PhysicalMemoryRegulator,
    router: FailoverAndArchiveRouter,
    liveMerger: LiveUnionFindMerger,
    vodMerger: VodSqlStreamMerger,
    db: OwnTVDatabase,
    metaResolver: NuvioProgrammeMetaResolver,
    repo: NuvioEngineRepository? = null,
    onBack: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenClassicSettings: () -> Unit,
    onSwitchClassicUi: () -> Unit,
) {
    val p = NuvioColor
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onBack)

    val prefs by stateStore.prefs.collectAsStateWithLifecycle()
    val recentCountries by stateStore.recentCountries.collectAsStateWithLifecycle()
    var countryCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var tidyView by remember { mutableStateOf(router.isTidyViewEnabled()) }
    var working by remember { mutableStateOf(false) }
    var countryOpen by remember { mutableStateOf(false) }
    var discoverRowsOpen by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var telemetry by remember { mutableStateOf<ExtTelemetryState?>(null) }
    var freeStatusText by remember { mutableStateOf<String?>(null) }
    val firstFocus = remember { FocusRequester() }

    BackHandler(onBack = { if (countryOpen) countryOpen = false else onBack() })

    LaunchedEffect(Unit) {
        delay(30L)
        runCatching { firstFocus.requestFocus() }
    }

    LaunchedEffect(refreshTick) {
        telemetry = readExtTelemetry(ctx, db, memoryRegulator)
    }

    LaunchedEffect(countryOpen) {
        if (countryOpen && repo != null && countryCounts.isEmpty()) {
            val srcs = repo.activeSources().map { it.id }
            countryCounts = repo.loadCountryChannelCounts(srcs)
        }
    }

    NuvioScreen {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NuvioButton(icon = "chevron-left", kind = NuvioButtonKind.Icon, onClick = onBack)
            NuvioText(stringResource(R.string.nuvio_settings_title), variant = NuvioTextVariant.TitleScreen, lines = 1)
            Spacer(Modifier.weight(1f))
            NuvioClock()
        }

        val t = telemetry
        NuvioSurface(kind = NuvioSurfaceKind.Tray, modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(horizontal = NuvioSpacing.Space20, vertical = NuvioSpacing.Space12),
                verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4),
            ) {
                if (t == null) {
                    NuvioText(
                        stringResource(R.string.nuvio_settings_working),
                        variant = NuvioTextVariant.LabelSmall,
                        tone = NuvioTone.Secondary,
                    )
                    NuvioText(
                        stringResource(R.string.nuvio_settings_meta_status, metaResolver.tvdbStatus(), metaResolver.tmdbStatus()),
                        variant = NuvioTextVariant.BodySmall,
                        tone = NuvioTone.Secondary,
                    )
                } else {
                    val freeMb = t.snap.availableBytes / (1024L * 1024L)
                    val totalMb = t.snap.totalBytes / (1024L * 1024L)
                    val psiText = t.snap.psi.someAvg10?.let { String.format("%.1f%%", it) } ?: "n/a"
                    NuvioText(
                        stringResource(R.string.nuvio_settings_ram_line, t.snap.tier.name, freeMb, totalMb, psiText),
                        variant = NuvioTextVariant.LabelSmall,
                    )
                    NuvioText(
                        stringResource(R.string.nuvio_settings_db_line, t.dbMb, t.walMb, t.ftsRows),
                        variant = NuvioTextVariant.BodySmall,
                        tone = NuvioTone.Secondary,
                    )
                    NuvioText(
                        stringResource(R.string.nuvio_settings_groups_line, t.liveGroups, t.vodGroups),
                        variant = NuvioTextVariant.BodySmall,
                        tone = NuvioTone.Secondary,
                    )
                    NuvioText(
                        stringResource(R.string.nuvio_settings_meta_status, metaResolver.tvdbStatus(), metaResolver.tmdbStatus()),
                        variant = NuvioTextVariant.BodySmall,
                        tone = NuvioTone.Secondary,
                    )
                }
            }
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space8),
            contentPadding = PaddingValues(bottom = NuvioSpacing.Space24),
        ) {
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_sec_ux),
                    kind = NuvioRowKind.Header,
                    onClick = null,
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_preview),
                    supporting = stringResource(R.string.nuvio_settings_preview_sub),
                    kind = NuvioRowKind.Setting,
                    trailing = if (prefs.previewEnabled) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                    focusRequester = firstFocus,
                    onClick = { stateStore.updatePrefs { it.copy(previewEnabled = !it.previewEnabled) } },
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_reduced_motion),
                    kind = NuvioRowKind.Setting,
                    trailing = if (prefs.reducedMotion) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                    onClick = { stateStore.updatePrefs { it.copy(reducedMotion = !it.reducedMotion) } },
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_high_contrast),
                    kind = NuvioRowKind.Setting,
                    trailing = if (prefs.highContrast) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                    onClick = { stateStore.updatePrefs { it.copy(highContrast = !it.highContrast) } },
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_hide_sports),
                    kind = NuvioRowKind.Setting,
                    trailing = if (prefs.hideSportsScores) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                    onClick = { stateStore.updatePrefs { it.copy(hideSportsScores = !it.hideSportsScores) } },
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_guest_mode),
                    kind = NuvioRowKind.Setting,
                    trailing = if (prefs.guestMode) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                    onClick = { stateStore.updatePrefs { it.copy(guestMode = !it.guestMode) } },
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_clean_names),
                    kind = NuvioRowKind.Setting,
                    trailing = if (prefs.cleanChannelNames) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                    onClick = { stateStore.updatePrefs { it.copy(cleanChannelNames = !it.cleanChannelNames) } },
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_country_row, prefs.preferredCountry),
                    icon = "globe",
                    kind = NuvioRowKind.Setting,
                    trailing = NuvioTrailing.Chevron,
                    onClick = { countryOpen = true },
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_auto_follow),
                    kind = NuvioRowKind.Setting,
                    trailing = if (prefs.autoFollowShows) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                    onClick = { stateStore.updatePrefs { it.copy(autoFollowShows = !it.autoFollowShows) } },
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_reminders),
                    kind = NuvioRowKind.Setting,
                    trailing = if (prefs.remindersEnabled) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                    onClick = { stateStore.updatePrefs { it.copy(remindersEnabled = !it.remindersEnabled) } },
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_live_no_ask),
                    kind = NuvioRowKind.Setting,
                    trailing = if (prefs.liveNoAskInArchive) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                    onClick = { stateStore.updatePrefs { it.copy(liveNoAskInArchive = !it.liveNoAskInArchive) } },
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_adskip_enabled),
                    supporting = stringResource(R.string.nuvio_settings_adskip_enabled_sub),
                    kind = NuvioRowKind.Setting,
                    trailing = if (prefs.adSkipEnabled) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                    onClick = { stateStore.updatePrefs { it.copy(adSkipEnabled = !it.adSkipEnabled) } },
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_adskip_auto),
                    supporting = stringResource(R.string.nuvio_settings_adskip_auto_sub),
                    kind = NuvioRowKind.Setting,
                    enabled = prefs.adSkipEnabled,
                    trailing = if (prefs.adSkipAuto) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                    onClick = { stateStore.updatePrefs { it.copy(adSkipAuto = !it.adSkipAuto) } },
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_adskip_black),
                    supporting = stringResource(R.string.nuvio_settings_adskip_black_sub),
                    kind = NuvioRowKind.Setting,
                    enabled = prefs.adSkipEnabled,
                    trailing = if (prefs.adSkipBlackDetect) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                    onClick = { stateStore.updatePrefs { it.copy(adSkipBlackDetect = !it.adSkipBlackDetect) } },
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_adskip_parallel, prefs.adSkipParallel),
                    kind = NuvioRowKind.Setting,
                    enabled = prefs.adSkipEnabled,
                    trailing = NuvioTrailing.Chevron,
                    onClick = {
                        stateStore.updatePrefs {
                            val next = when (it.adSkipParallel) {
                                4 -> 6
                                6 -> 8
                                else -> 4
                            }
                            it.copy(adSkipParallel = next)
                        }
                    },
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_discover_rows),
                    icon = "discover",
                    kind = NuvioRowKind.Setting,
                    trailing = NuvioTrailing.Chevron,
                    selected = discoverRowsOpen,
                    onClick = { discoverRowsOpen = !discoverRowsOpen },
                )
            }
            if (discoverRowsOpen) {
                val shelfItems = listOf(
                    "resume" to R.string.nuvio_discover_resume,
                    "new_eps" to R.string.nuvio_discover_new_eps,
                    "live" to R.string.nuvio_discover_live,
                    "evening" to R.string.nuvio_discover_evening,
                    "archive" to R.string.nuvio_discover_archive,
                    "followed" to R.string.nuvio_discover_fav_shows,
                    "fav" to R.string.nuvio_discover_fav,
                )
                for ((rowKey, titleRes) in shelfItems) {
                    item(key = "disc_row_$rowKey") {
                        val visible = rowKey !in prefs.hiddenDiscoverRows
                        NuvioListRow(
                            label = stringResource(titleRes),
                            kind = NuvioRowKind.Tree,
                            depth = 1,
                            trailing = if (visible) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                            onClick = {
                                stateStore.updatePrefs { cur ->
                                    val nextHidden = if (visible) cur.hiddenDiscoverRows + rowKey else cur.hiddenDiscoverRows - rowKey
                                    cur.copy(hiddenDiscoverRows = nextHidden)
                                }
                            },
                        )
                    }
                }
            }
            item {
                val destName = stringResource(
                    if (prefs.startOn == NuvioStartDestination.GUIDE) R.string.nuvio_nav_guide else R.string.nuvio_nav_recents,
                )
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_start_on, destName),
                    kind = NuvioRowKind.Setting,
                    trailing = NuvioTrailing.Chevron,
                    onClick = {
                        stateStore.updatePrefs {
                            val next = if (it.startOn == NuvioStartDestination.GUIDE) NuvioStartDestination.RECENTS
                            else NuvioStartDestination.GUIDE
                            it.copy(startOn = next)
                        }
                    },
                )
            }

            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_sec_engine),
                    kind = NuvioRowKind.Header,
                    onClick = null,
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_tidy),
                    kind = NuvioRowKind.Setting,
                    trailing = if (tidyView) NuvioTrailing.SwitchOn else NuvioTrailing.SwitchOff,
                    onClick = {
                        val next = !tidyView
                        tidyView = next
                        router.setTidyViewEnabled(next)
                    },
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(if (working) R.string.nuvio_settings_working else R.string.nuvio_settings_rebuild_merge),
                    icon = "restart",
                    kind = NuvioRowKind.Setting,
                    enabled = !working,
                    onClick = {
                        if (working) return@NuvioListRow
                        working = true
                        scope.launch {
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    liveMerger.rebuildGroups()
                                    vodMerger.rebuildVodGroups()
                                }
                            }
                            working = false
                            refreshTick++
                        }
                    },
                )
            }

            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_sec_free),
                    kind = NuvioRowKind.Header,
                    onClick = null,
                )
            }
            freeStatusText?.let { msg ->
                item {
                    NuvioText(
                        text = msg,
                        variant = NuvioTextVariant.BodySmall,
                        tone = NuvioTone.Secondary,
                    )
                }
            }
            items(KeFreeChannels.presets, key = { "free_${it.id}" }) { preset ->
                val title = stringResource(preset.labelRes)
                val okMsg = stringResource(R.string.nuvio_free_status_ok, preset.defaultName)
                val failMsg = stringResource(R.string.nuvio_free_status_fail, preset.defaultName)
                NuvioListRow(
                    label = title,
                    icon = "tv",
                    kind = NuvioRowKind.Setting,
                    enabled = !working,
                    onClick = {
                        if (working) return@NuvioListRow
                        working = true
                        scope.launch {
                            val ok = bridge.importFreeChannels(preset.id)
                            freeStatusText = if (ok) okMsg else failMsg
                            working = false
                            refreshTick++
                        }
                    },
                )
            }
            items(KeFreeChannels.epgPresets.take(2), key = { "epg_${it.id}" }) { preset ->
                val title = stringResource(preset.labelRes)
                val okMsg = stringResource(R.string.nuvio_free_status_ok, preset.defaultName)
                val failMsg = stringResource(R.string.nuvio_free_status_fail, preset.defaultName)
                NuvioListRow(
                    label = title,
                    icon = "guide",
                    kind = NuvioRowKind.Setting,
                    enabled = !working,
                    onClick = {
                        if (working) return@NuvioListRow
                        working = true
                        scope.launch {
                            val ok = bridge.importEpgOvhFeed(preset.id)
                            freeStatusText = if (ok) okMsg else failMsg
                            working = false
                            refreshTick++
                        }
                    },
                )
            }

            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_sec_tools),
                    kind = NuvioRowKind.Header,
                    onClick = null,
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_open_sources),
                    icon = "tv",
                    kind = NuvioRowKind.Setting,
                    trailing = NuvioTrailing.Chevron,
                    onClick = onOpenSources,
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_open_classic_settings),
                    icon = "settings",
                    kind = NuvioRowKind.Setting,
                    trailing = NuvioTrailing.Chevron,
                    onClick = onOpenClassicSettings,
                )
            }
            item {
                NuvioListRow(
                    label = stringResource(R.string.nuvio_settings_open_classic),
                    icon = "discover",
                    kind = NuvioRowKind.Setting,
                    trailing = NuvioTrailing.Chevron,
                    onClick = onSwitchClassicUi,
                )
            }
        }
    }
    if (countryOpen) {
        NuvioCountryPanel(
            preferredCountry = prefs.preferredCountry,
            onlyPreferred = prefs.onlyPreferredCountry,
            channelCounts = countryCounts,
            recentCountries = recentCountries,
            onSelectCountry = { code ->
                stateStore.recordCountryPick(code)
                stateStore.updatePrefs {
                    it.copy(
                        preferredCountry = code,
                        onlyPreferredCountry = if (code.equals("ALL", true)) false else it.onlyPreferredCountry,
                    )
                }
            },
                onToggleOnly = {
                    stateStore.updatePrefs { it.copy(onlyPreferredCountry = !it.onlyPreferredCountry) }
                },
                onDismiss = { countryOpen = false },
            )
        }
}

private suspend fun readExtTelemetry(
    context: Context,
    db: OwnTVDatabase,
    memoryRegulator: PhysicalMemoryRegulator,
): ExtTelemetryState = withContext(Dispatchers.IO) {
    val snap = memoryRegulator.snapshot(context)
    val dbDir = context.getDatabasePath("owntv.db")
    val walFile = File("${dbDir.absolutePath}-wal")
    val dbMb = if (dbDir.exists()) dbDir.length() / (1024.0 * 1024.0) else 0.0
    val walMb = if (walFile.exists()) walFile.length() / (1024.0 * 1024.0) else 0.0

    var ftsRows = 0L
    var liveGroups = 0L
    var vodGroups = 0L
    runCatching {
        db.useReaderConnection { conn ->
            conn.usePrepared("SELECT COALESCE(MAX(rowid), 0) FROM epg_programmes") { stmt ->
                if (stmt.step()) ftsRows = stmt.getLong(0)
            }
            conn.usePrepared("SELECT media_type, COUNT(*) FROM ext_group GROUP BY media_type") { stmt ->
                while (stmt.step()) {
                    val t = stmt.getText(0)
                    val c = stmt.getLong(1)
                    if (t == "LIVE") liveGroups = c else vodGroups += c
                }
            }
        }
    }
    ExtTelemetryState(snap, dbMb, walMb, ftsRows, liveGroups, vodGroups)
}
