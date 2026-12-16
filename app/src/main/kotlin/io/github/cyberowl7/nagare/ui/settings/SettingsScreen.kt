package io.github.cyberowl7.nagare.ui.settings

import io.github.cyberowl7.nagare.update.UpdateCheck
import io.github.cyberowl7.nagare.update.openRelease
import io.github.cyberowl7.nagare.ui.components.HintIconButton
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.saveable.rememberSaveable
import io.github.cyberowl7.nagare.core.data.AppFont
import io.github.cyberowl7.nagare.core.data.ColourTheme
import io.github.cyberowl7.nagare.core.data.Hemisphere
import io.github.cyberowl7.nagare.core.data.TEXT_SCALE_PRESETS
import io.github.cyberowl7.nagare.ui.theme.isAppInDarkTheme
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.automirrored.filled.List
import io.github.cyberowl7.nagare.ui.components.MenuSheet
import io.github.cyberowl7.nagare.ui.components.MenuItem
import io.github.cyberowl7.nagare.core.data.BackgroundPlay
import io.github.cyberowl7.nagare.core.data.PlayerGestures
import io.github.cyberowl7.nagare.player.GestureChoice
import io.github.cyberowl7.nagare.player.GestureLabels
import io.github.cyberowl7.nagare.core.data.ANILIST_PER_MINUTE_PRESETS
import io.github.cyberowl7.nagare.core.data.ARTWORK_PARALLEL_PRESETS
import io.github.cyberowl7.nagare.core.data.CONTINUE_LIMIT_PRESETS
import io.github.cyberowl7.nagare.core.data.OTHER_PER_SECOND_PRESETS
import io.github.cyberowl7.nagare.core.data.SCHEDULE_PAST_DAYS_PRESETS
import io.github.cyberowl7.nagare.core.data.SEEK_STEP_PRESETS_S
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import io.github.cyberowl7.nagare.ui.components.SlideAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cyberowl7.nagare.debug.shareDebugFile
import io.github.cyberowl7.nagare.BuildConfig
import io.github.cyberowl7.nagare.core.data.ClockFormat
import io.github.cyberowl7.nagare.core.data.DateStyle
import io.github.cyberowl7.nagare.core.data.IMAGE_CACHE_PRESETS_MB
import io.github.cyberowl7.nagare.core.data.SubtitleRenderMode
import io.github.cyberowl7.nagare.core.data.TORRENT_CACHE_PRESETS_MB
import io.github.cyberowl7.nagare.core.data.UiSize
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.ui.components.AppFormats
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.ui.text.input.KeyboardType
import io.github.cyberowl7.nagare.core.data.TabBarPosition
import io.github.cyberowl7.nagare.core.data.HomeTab
import io.github.cyberowl7.nagare.ui.components.LocalFormats
import io.github.cyberowl7.nagare.core.data.ThemeMode
import io.github.cyberowl7.nagare.core.model.Quality
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.ui.components.formatBytes
import io.github.cyberowl7.nagare.ui.components.label
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenAddons: () -> Unit,
    /** The app's already loaded settings, shown until the screen's own arrive. */
    initial: io.github.cyberowl7.nagare.core.data.AppSettings? = null,
    onOpenSchedule: () -> Unit = {},
    onOpenAniList: () -> Unit = {},
    onOpenNetworks: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    vm: SettingsViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val disk by vm.diskUsage.collectAsStateWithLifecycle()
    val message by vm.messages.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Until the screen's own values arrive (a few frames in, mid-slide), the app's copy: no flip of every row.
    val s = if (state.loaded || initial == null) state.settings else initial
    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            vm.consumeMessage()
        }
    }

    val list = rememberLazyListState()
    val jumpScope = rememberCoroutineScope()
    var jumpOpen by remember { mutableStateOf(false) }
    // The search: null while closed; open, it replaces the page with what matches.
    var search by rememberSaveable { mutableStateOf<String?>(null) }
    fun goTo(key: String) {
        val i = SETTINGS_ITEM_KEYS.indexOf(key).coerceAtLeast(0)
        jumpScope.launch { list.animateScrollToItem(i) }
    }
    BackHandler(enabled = search != null) { search = null }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Settings") },
            navigationIcon = { HintIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack) },
            actions = {
                if (search == null) {
                    HintIconButton(Icons.Filled.Search, "Search settings", { search = "" })
                } else {
                    HintIconButton(Icons.Filled.Close, "Close search", { search = null })
                }
                // A long page: jump straight to a section.
                Box {
                    HintIconButton(Icons.AutoMirrored.Filled.List, "Go to section", { jumpOpen = true })
                    MenuSheet(expanded = jumpOpen, onDismissRequest = { jumpOpen = false }) {
                        SETTINGS_LAYOUT.forEach { group ->
                            Text(
                                group.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                            )
                            group.sections.forEach { section ->
                                MenuItem(text = { Text(section.title) }, onClick = {
                                    jumpOpen = false
                                    search = null
                                    goTo(section.key)
                                })
                            }
                        }
                    }
                }
            },
        )
        search?.let { query ->
            SettingsSearchResults(query, onQuery = { search = it }) { section ->
                search = null
                goTo(section.key)
            }
            return@Column
        }
        // Lazy: only the sections on screen are built, so the page slides in without a first-frame stall.
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            // In the order of SETTINGS_LAYOUT (SettingsSearch.kt), which the search and "Go to section" follow.
            item(key = "group-Look & feel") { GroupHeading("Look & feel") }
            item(key = "Theme") { Column {
                Section("Theme")
                ChoiceRow("Light or dark", ThemeMode.entries, s.themeMode, ::themeLabel) { m -> vm.update { setThemeMode(m) } }
                ColourPicker(s.colourTheme, s.hemisphere, dark = isAppInDarkTheme(s.themeMode)) { c -> vm.update { setColourTheme(c) } }
                if (s.colourTheme == ColourTheme.SEASONAL) {
                    ChoiceRow("Hemisphere", Hemisphere.entries, s.hemisphere, ::hemisphereLabel) { h -> vm.update { setHemisphere(h) } }
                }
                SwitchRow(
                    "Black background",
                    s.blackDark,
                    hint = "Dark mode on near-black surfaces tinted with the colour; best on AMOLED screens",
                ) { v -> vm.update { setBlackDark(v) } }
                ChoiceRow("Font", AppFont.entries, s.font, ::fontLabel) { f -> vm.update { setFont(f) } }
                ChoiceRow("Text size", TEXT_SCALE_PRESETS, s.textScale, { "$it%" }) { v -> vm.update { setTextScale(v) } }
                ChoiceRow("Size", UiSize.entries, s.uiSize, ::sizeLabel) { v -> vm.update { setUiSize(v) } }
                ChoiceRow("Titles", TitleLanguage.entries, s.titleLanguage, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { l ->
                    vm.update { setTitleLanguage(l) }
                }
                SwitchRow(
                    "Blur unwatched episodes",
                    s.spoilerBlur,
                    hint = "Thumbnails and descriptions of episodes you haven't watched, so they don't spoil them",
                ) { v -> vm.update { setSpoilerBlur(v) } }
            } }
            item(key = "Home") { Column {
                Section("Home screen")
                ChoiceRow("Tab bar", TabBarPosition.entries, s.tabBarPosition, ::tabBarLabel) { p ->
                    vm.update { setTabBarPosition(p) }
                }
                ChoiceRow("Open on", HomeTab.entries, s.defaultTab, ::homeTabLabel) { t -> vm.update { setDefaultTab(t) } }
                SwitchRow(
                    "Swap swipe areas",
                    s.swipeZonesInverted,
                    hint = if (s.swipeZonesInverted) "Swiping on the tab bar's half of the screen changes a tab's pages; the other half changes tabs"
                    else "Swiping on the tab bar's half of the screen changes tabs; the other half changes a tab's pages (History, library lists)",
                ) { v -> vm.update { setSwipeZonesInverted(v) } }
                SwitchRow("Floating \"Continue watching\" bar", s.floatingContinue, hint = "On Discover and Library") { v ->
                    vm.update { setFloatingContinue(v) }
                }
                PresetRow(
                    "\"Continue watching\" episodes shown",
                    CONTINUE_LIMIT_PRESETS,
                    s.continueLimit,
                    format = { if (it == 0) "All" else "$it" },
                    customUnit = "episodes",
                    toCustom = { if (it == 0) "" else it.toString() },
                    fromCustom = { it.trim().toIntOrNull()?.takeIf { n -> n > 0 } },
                    hint = "On Activity; \"Show all\" lists the rest",
                ) { v -> vm.update { setContinueLimit(v) } }
                SwitchRow("Fast-scroll bar", s.fastScrollbar, hint = "Drag the handle on Activity's right edge to jump through the list") { v ->
                    vm.update { setFastScrollbar(v) }
                }
                SwitchRow(
                    "Scroll Discover's rows sideways",
                    s.discoverRowScroll,
                    hint = if (s.discoverRowScroll) "Swipes on the tab and header bars still change tabs and pages"
                    else "Each row shows what fits; \"See all\" opens the rest, and sideways swipes always change tabs",
                ) { v -> vm.update { setDiscoverRowScroll(v) } }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Discover feed")
                        Text(
                            "Rows, order and genre rows: the tune button on Discover",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(onClick = { vm.update { resetDiscoverFeed() } }) { Text("Reset") }
                }

            } }
            item(key = "Schedule") { Column {
                Section("Schedule")
                SwitchRow(
                    "Closest airing at the bottom",
                    s.scheduleBottomUp,
                    hint = if (s.scheduleBottomUp) "Later airings above it; scroll down for past ones" else "Later airings below it; scroll up for past ones",
                ) { v -> vm.update { setScheduleBottomUp(v) } }
                SwitchRow("Show \"In 3 hours\"", s.scheduleRelative, hint = "Next to each airing's time") { v -> vm.update { setScheduleRelative(v) } }
                PresetRow(
                    "Past releases",
                    SCHEDULE_PAST_DAYS_PRESETS,
                    s.schedulePastDays,
                    format = { if (it == 0) "None" else if (it == 1) "1 day" else "$it days" },
                    customUnit = "days",
                    toCustom = { it.toString() },
                    fromCustom = { it.trim().toIntOrNull()?.takeIf { n -> n in 0..90 } },
                    hint = "How far back the schedule goes; loaded only when you scroll to them",
                ) { v -> vm.update { setSchedulePastDays(v) } }
            } }
            item(key = "Region") { Column {
                Section("Region")
                val context = LocalContext.current
                // The phone's own setting, not the one chosen here: that's what "like the phone" would give.
                val phoneFormat = remember(context) { AppFormats(use24h = android.text.format.DateFormat.is24HourFormat(context)) }
                val sample = java.time.LocalDateTime.of(2026, 11, 25, 18, 30)
                ChoiceRow("Clock", ClockFormat.entries, s.clockFormat, { c ->
                    when (c) {
                        ClockFormat.SYSTEM -> "Like the phone (now ${phoneFormat.time(sample.toLocalTime())})"
                        ClockFormat.H12 -> "12-hour (6:30 PM)"
                        ClockFormat.H24 -> "24-hour (18:30)"
                    }
                }) { v -> vm.update { setClockFormat(v) } }
                ChoiceRow("Dates", DateStyle.entries, s.dateStyle, { d ->
                    val example = AppFormats(use24h = true, dateStyle = d).date(sample.toLocalDate())
                    when (d) {
                        DateStyle.SYSTEM -> "Language default ($example)"
                        else -> example
                    }
                }) { v -> vm.update { setDateStyle(v) } }

            } }
            item(key = "group-Your list") { GroupHeading("Your list") }
            item(key = "AniList") { Column {
                Section("AniList")
                val account = state.account
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onOpenAniList).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            when {
                                account == null -> "Connect AniList"
                                account.needsReauth -> "Log in to AniList again"
                                else -> "Logged in as ${account.name}"
                            },
                        )
                        Text(
                            when {
                                account == null -> "Log in, or import a public list by user name"
                                account.needsReauth -> "AniList rejected the saved login (${state.pendingSync} changes waiting)"
                                state.pendingSync > 0 -> "${state.pendingSync} changes waiting to sync"
                                else -> "Sync, download your list, import another"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (account?.needsReauth == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                }

            } }
            item(key = "Notifications") { Column {
                Section("Notifications")
                val a = s.alerts
                Text(
                    "For airing shows in your library. Turn them off for one show with the bell on its page or in the schedule.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                SwitchRow("When an episode airs", a.onAir, hint = "From AniList's airing schedule") { v -> vm.update { setAlertOnAir(v) } }
                ChoiceRow("Remind me before it airs", listOf(0, 15, 30, 60, 180), a.remindBeforeMinutes, ::leadLabel) { v ->
                    vm.update { setAlertRemindBefore(v) }
                }
                SwitchRow("When a good stream is up", a.whenStreamable, hint = "Asks your stream sources after each new episode airs") { v ->
                    vm.update { setAlertStreamable(v) }
                }
                SwitchRow(
                    "Download new episodes in the background",
                    a.autoDownload,
                    hint = "On Wi-Fi, once a stream meets the limits below, so they play at once and offline. " +
                        "Also keeps played files; the torrent cache limit under Storage applies.",
                ) { v -> vm.setAutoDownload(v) }
                if (a.autoDownload) {
                    SwitchRow("Only while charging", a.downloadWhileChargingOnly) { v -> vm.update { setDownloadWhileChargingOnly(v) } }
                }
                if (a.checksStreams) {
                    ChoiceRow("Lowest quality", listOf(Quality.UNKNOWN, Quality.P480, Quality.P720, Quality.P1080, Quality.P2160), a.minQuality, { q ->
                        if (q == Quality.UNKNOWN) "Any" else q.label
                    }) { q -> vm.update { setAlertMinQuality(q) } }
                    PresetRow(
                        "Fewest seeders",
                        listOf(1, 5, 10, 25, 50, 100),
                        a.minSeeders,
                        format = { "$it" },
                        customUnit = "seeders",
                        toCustom = { it.toString() },
                        fromCustom = { it.trim().toIntOrNull() },
                        hint = "Cached debrid and direct links always count",
                    ) { v -> vm.update { setAlertMinSeeders(v) } }
                    SwitchRow("Only my preferred release groups", a.preferredGroupsOnly, hint = "Set under Streams") { v ->
                        vm.update { setAlertGroupsOnly(v) }
                    }
                }
                MultiChoiceRow("Shows to watch", alertStatuses, a.statuses, { it.label }) { v ->
                    vm.update { setAlertStatuses(v) }
                }
                ChoiceRow("Check every", listOf(15, 30, 60, 180, 360), a.checkIntervalMinutes, { m ->
                    if (m < 60) "$m minutes" else if (m == 60) "hour" else "${m / 60} hours"
                }) { v -> vm.update { setAlertInterval(v) } }
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = vm::checkReleasesNow, enabled = a.enabled) { Text("Check now") }
                    OutlinedButton(onClick = onOpenSchedule) { Text("Schedule") }
                }

            } }
            item(key = "group-Watching") { GroupHeading("Watching") }
            item(key = "Stream sources") { Column {
                Section("Stream sources")
                Text(
                    "${state.addonCount} addon(s) installed",
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenAddons).padding(16.dp),
                )

            } }
            item(key = "Streams") { Column {
                Section("Streams")
                ChoiceRow("Preferred maximum quality", Quality.entries.filter { it != Quality.UNKNOWN && it != Quality.P360 && it != Quality.P576 }, s.stream.maxQuality, { it.label }) { q ->
                    vm.update { setMaxQuality(q) }
                }
                SwitchRow("Prefer dual audio releases", s.stream.preferDualAudio) { v -> vm.update { setPreferDualAudio(v) } }
                SwitchRow("Avoid HEVC (for older devices)", s.stream.avoidHevc) { v -> vm.update { setAvoidHevc(v) } }
                TextSetting("Preferred release groups", s.stream.preferredGroups.joinToString(", "), hint = "Comma separated, best first") { v ->
                    vm.update { setPreferredGroups(v.split(',').map { it.trim() }.filter { it.isNotEmpty() }) }
                }

            } }
            item(key = "Playback") { Column {
                Section("Playback")
                SwitchRow(
                    "Start the best stream right away",
                    s.autoPickStream,
                    hint = "Tap an episode to play; hold it (or the sources button) to choose",
                ) { v -> vm.update { setAutoPickStream(v) } }
                SwitchRow("Suggest another source when a stream is slow", s.slowStreamPrompt) { v -> vm.update { setSlowStreamPrompt(v) } }
                SwitchRow("Play next episode automatically", s.autoPlayNext) { v -> vm.update { setAutoPlayNext(v) } }
                SwitchRow(
                    "Fill black bars",
                    s.ambientFill,
                    hint = "Shows a blurred copy of the picture where it doesn't fill the screen",
                ) { v -> vm.update { setAmbientFill(v) } }
                SliderRow(
                    "Count as watched after ${(s.completionThreshold * 100).roundToInt()}%",
                    s.completionThreshold, 0.5f..1f, steps = 9,
                ) { v -> vm.update { setCompletionThreshold(v) } }
                TextSetting("Preferred audio language", s.preferredAudioLanguage, hint = "ISO code, e.g. ja") { v -> vm.update { setPreferredAudioLanguage(v) } }
                TextSetting("Preferred subtitle language", s.preferredSubtitleLanguage, hint = "ISO code, e.g. en") { v -> vm.update { setPreferredSubtitleLanguage(v) } }
                ChoiceRow("Subtitle renderer (ASS/SSA)", SubtitleRenderMode.entries, s.subtitleRenderMode, ::renderModeLabel) { m ->
                    vm.update { setSubtitleRenderMode(m) }
                }

            } }
            item(key = "Player gestures") { Column {
                Section("Player gestures")
                val g = s.gestures
                fun set(v: PlayerGestures) = vm.update { setPlayerGestures(v) }
                SwitchRow(GestureLabels.SWIPES, g.swipes, hint = "Off: no swipe does anything (taps, hold and pinch still work)") { v ->
                    set(g.copy(swipes = v))
                }
                GestureLabels.choices(g).forEach { it.Row(g, ::set) }
                SwitchRow(GestureLabels.MIDDLE_DOUBLE_TAP, g.middleDoubleTapPlays) { v -> set(g.copy(middleDoubleTapPlays = v)) }
                SwitchRow(GestureLabels.PINCH, g.pinchZoom) { v -> set(g.copy(pinchZoom = v)) }
            } }
            item(key = "Leaving the player") { Column {
                Section("Leaving the player")
                ChoiceRow("When Nagare leaves the screen while playing", BackgroundPlay.entries, s.backgroundPlay, ::backgroundLabel) { v ->
                    vm.update { setBackgroundPlay(v) }
                }
                Text(
                    when (s.backgroundPlay) {
                        BackgroundPlay.PIP -> "Home or another app: the video goes on in a small window. Screen off: pauses."
                        BackgroundPlay.AUDIO -> "Home, another app or the screen off: the sound goes on, with controls in the notification."
                        BackgroundPlay.PAUSE -> "Pauses; the player is where you left it when you come back."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                SwitchRow("Back goes to picture-in-picture", s.pipOnBack, hint = "While playing; otherwise Back closes the player") { v ->
                    vm.update { setPipOnBack(v) }
                }
                SwitchRow("Seek buttons in picture-in-picture", s.pipSeekButtons, hint = "Otherwise only play and pause") { v ->
                    vm.update { setPipSeekButtons(v) }
                }
                ChoiceRow("Seek buttons jump", SEEK_STEP_PRESETS_S, s.seekStepSeconds, { "$it seconds" }) { v -> vm.update { setSeekStepSeconds(v) } }

            } }
            item(key = "Player notification") { Column {
                Section("Player notification")
                val n = s.notification
                SwitchRow(
                    "Media notification",
                    n.enabled,
                    hint = if (s.backgroundPlay == BackgroundPlay.AUDIO) "Shown anyway while the sound plays in the background: Android needs it"
                    else "Controls in the notification and on the lock screen while the player is open",
                ) { v -> vm.update { setPlayerNotification(n.copy(enabled = v)) } }
                SwitchRow("Seek buttons", n.seekButtons) { v -> vm.update { setPlayerNotification(n.copy(seekButtons = v)) } }
                SwitchRow("Next episode button", n.nextButton) { v -> vm.update { setPlayerNotification(n.copy(nextButton = v)) } }
                SwitchRow("Close button", n.stopButton, hint = "Closes the player") { v -> vm.update { setPlayerNotification(n.copy(stopButton = v)) } }
                SwitchRow("Show artwork", n.artwork, hint = "The show's banner, also on the lock screen") { v -> vm.update { setPlayerNotification(n.copy(artwork = v)) } }

            } }
            item(key = "group-Network & storage") { GroupHeading("Network & storage") }
            item(key = "Torrents") { Column {
                Section("Torrents")
                SwitchRow("Wi-Fi only", s.wifiOnly) { v -> vm.update { setWifiOnly(v) } }
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onOpenNetworks).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Networks & speed")
                        Text(
                            "Measured speed per network, how streams will play on it, and its own limits",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                }
                SliderRow("Max connections: ${s.torrent.maxConnections}", s.torrent.maxConnections.toFloat(), 50f..1000f, steps = 18) { v ->
                    vm.update { setMaxConnections(v.roundToInt()) }
                }
                SwitchRow(
                    "Announce to public trackers too",
                    s.torrent.publicTrackers,
                    hint = "Finds more peers in the first seconds; turn off for private-tracker setups",
                ) { v -> vm.update { setPublicTrackers(v) } }
                SwitchRow(
                    "Preload the next episode",
                    s.torrent.preload,
                    hint = "Fetches the first few MB of the episode a show page would play, and downloads the whole next " +
                        "episode from half-way through the current one, so it starts at once and plays from disk. Only on " +
                        "unmetered networks, and only with 1 GB to spare on the disk.",
                ) { v -> vm.update { setPreload(v) } }
                SwitchRow(
                    "Fast disk engine",
                    s.torrent.threadedDiskIo,
                    hint = if (s.fastDiskFallbackAt > 0) {
                        "Turned off after Nagare crashed in it (${LocalFormats.current.day(java.time.Instant.ofEpochMilli(s.fastDiskFallbackAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate())}); the plain engine is " +
                            "used instead. Turn it on to try again. Applies after restarting Nagare."
                    } else {
                        "Writes and checks downloaded pieces on their own threads, so fast swarms aren't held back. Should Nagare " +
                            "crash in it, the plain engine takes over. Applies after restarting Nagare."
                    },
                ) { v -> vm.update { setThreadedDiskIo(v) } }
                SliderRow(
                    "Upload limit: " + (if (s.torrent.uploadLimitKiBps == 0) "unlimited" else "${s.torrent.uploadLimitKiBps} KiB/s") +
                        " (a network's own limit comes first)",
                    s.torrent.uploadLimitKiBps.toFloat(), 0f..2000f, steps = 19,
                ) { v -> vm.update { setUploadLimit(v.roundToInt()) } }
                SwitchRow(
                    "Keep downloaded episodes", s.torrent.keepFiles,
                    hint = "Watched episodes stay until the cache limit is reached (background downloads stay too, within the limit)",
                ) { v ->
                    vm.update { setKeepFiles(v) }
                }

            } }
            item(key = "Requests") { Column {
                Section("Request limits")
                Text(
                    "Nagare spaces out its requests so services don't rate-limit it; after a \"too many requests\" " +
                        "answer it waits as long as the service asks. Lower these if you still hit limits.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                val limits = s.rateLimits
                PresetRow(
                    "AniList requests per minute",
                    ANILIST_PER_MINUTE_PRESETS,
                    limits.aniListPerMinute,
                    format = { if (it == 0) "Unlimited" else "$it" },
                    customUnit = "per minute",
                    toCustom = { it.toString() },
                    fromCustom = { it.trim().toIntOrNull()?.takeIf { n -> n >= 0 } },
                    hint = "AniList allows 90 (30 while it's under load)",
                ) { v -> vm.update { setRateLimits(limits.copy(aniListPerMinute = v)) } }
                PresetRow(
                    "Other requests per second, per site",
                    OTHER_PER_SECOND_PRESETS,
                    limits.otherPerSecond,
                    format = { if (it == 0) "Unlimited" else "$it" },
                    customUnit = "per second",
                    toCustom = { it.toString() },
                    fromCustom = { it.trim().toIntOrNull()?.takeIf { n -> n >= 0 } },
                    hint = "Artwork, episode details, TMDB, stream sources",
                ) { v -> vm.update { setRateLimits(limits.copy(otherPerSecond = v)) } }
                ChoiceRow("Artwork downloads at once", ARTWORK_PARALLEL_PRESETS, limits.artworkParallel, { "$it" }) { v ->
                    vm.update { setRateLimits(limits.copy(artworkParallel = v)) }
                }
                Text(
                    "Fewer at once loads a list's images in order, top first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            } }
            item(key = "Artwork") { Column {
                Section("Artwork")
                Text(
                    "Covers, banners and episode thumbnails come from AniList and ani.zip. With a free TMDB API key " +
                        "(themoviedb.org → Settings → API), show pages also get TMDB's sharper backdrops.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                TextSetting("TMDB API key or read access token", s.tmdbApiKey) { v -> vm.update { setTmdbApiKey(v) } }

            } }
            item(key = "Storage") { Column {
                Section("Storage")
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onOpenDownloads).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Downloads")
                        Text(
                            "Episodes downloading and on this device, to play or delete",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                }
                val torrentLimitMb = if (s.torrent.cacheLimitBytes == Long.MAX_VALUE) 0 else (s.torrent.cacheLimitBytes shr 20).toInt()
                PresetRow(
                    "Episode cache limit",
                    TORRENT_CACHE_PRESETS_MB,
                    torrentLimitMb,
                    format = { if (it == 0) "No limit" else formatBytes(it.toLong() shl 20) },
                    customUnit = "GB",
                    toCustom = { if (it == 0) "" else "%.1f".format(it / 1024.0) },
                    fromCustom = { text -> text.replace(',', '.').toDoubleOrNull()?.let { (it * 1024).roundToInt() } },
                    hint = if (s.torrent.keepFiles || s.alerts.autoDownload) "Oldest episodes are deleted past this"
                    else "Applies when \"Keep downloaded episodes\" or automatic downloads are on",
                ) { v -> vm.update { setCacheLimitMb(v) } }
                SizeRow("Episodes on disk", disk.episodes) { vm.clearCache() }
                PresetRow(
                    "Artwork cache limit",
                    IMAGE_CACHE_PRESETS_MB,
                    s.imageCacheMb,
                    format = { formatBytes(it.toLong() shl 20) },
                    customUnit = "MB",
                    toCustom = { it.toString() },
                    fromCustom = { it.trim().toIntOrNull() },
                    hint = "Applies after restarting the app",
                ) { v -> vm.update { setImageCacheMb(v) } }
                SizeRow("Artwork on disk", disk.images) { vm.clearImageCache() }

            } }
            item(key = "group-App") { GroupHeading("App") }
            item(key = "Data") { Column {
                Section("Data")
                BackupRows(vm)
                var confirm by remember { mutableStateOf(false) }
                TextButton(onClick = { confirm = true }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Clear watch history") }
                if (confirm) {
                    SlideAlertDialog(
                        onDismissRequest = { confirm = false },
                        title = { Text("Clear watch history?") },
                        text = { Text("Removes resume positions and watched marks on this device. Your list and AniList stay as they are.") },
                        confirmButton = { TextButton(onClick = { confirm = false; vm.clearHistory() }) { Text("Clear") } },
                        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
                    )
                }

            } }
            item(key = "Debug") { Column {
                Section("Debug")
                SwitchRow(
                    "Debug mode",
                    s.debugMode,
                    hint = "Records what the player and torrent engine do, including the names of what you play, so a problem can be " +
                        "shared and fixed. Uses more battery and storage: turn it off when done.",
                ) { v -> vm.update { setDebugMode(v) } }
                if (s.debugMode) {
                    val shareScope = rememberCoroutineScope()
                    SizeRow("Debug log", disk.debugLog) { vm.clearDebugLog() }
                    Button(
                        onClick = { shareScope.launch { shareDebugFile(context, vm.exportDebugLog()) } },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    ) { Text("Share debug log") }
                }

            } }
            item(key = "About") { Column {
                Section("About")
                Text(
                    "Nagare ${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_ID}) · GPL-3.0\n" +
                        "Nagare doesn't host or index any content. It plays streams from the sources you add; " +
                        "make sure you're allowed to access what you stream where you live.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
                UpdateRow(vm)
            } }
        }
    }
}

/** Settings → About: Check for updates, what it found, and Download when there's a newer release. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateRow(vm: SettingsViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<UpdateCheck?>(null) }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !checking, onClick = {
                checking = true
                scope.launch {
                    result = vm.checkForUpdates()
                    checking = false
                }
            }) { Text(if (checking) "Checking…" else "Check for updates") }
            (result as? UpdateCheck.Available)?.let { update ->
                Button(onClick = { openRelease(context, update) }) { Text("Download ${update.version}") }
            }
        }
        val line = when (val r = result) {
            is UpdateCheck.Available -> "Nagare ${r.version} is out."
            UpdateCheck.UpToDate -> "This is the newest version."
            is UpdateCheck.Failed -> "Couldn't check: ${r.message}"
            null -> "Nagare also looks for a new version on its own, twice a day at most."
        }
        Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Settings → Data: a full backup to a file, a restore from one, and undoing the last restore. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackupRows(vm: SettingsViewModel) {
    val context = LocalContext.current
    val busy by vm.backupBusy.collectAsStateWithLifecycle()
    val canUndo by vm.canUndoRestore.collectAsStateWithLifecycle()
    val ready by vm.restoreReady.collectAsStateWithLifecycle()
    var confirmRestore by remember { mutableStateOf<android.net.Uri?>(null) }
    var confirmUndo by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let(vm::exportBackup) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> confirmRestore = uri }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Backup")
        Text(
            "Everything Nagare keeps: library, progress, history, addons, settings, network profiles and show marks. " +
                "Not the AniList login (it stays on this phone). Any later Nagare restores it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy, onClick = { save.launch("nagare-backup-${java.time.LocalDate.now()}.zip") }) { Text("Back up") }
            OutlinedButton(enabled = !busy, onClick = { open.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text("Restore…") }
            if (canUndo) OutlinedButton(enabled = !busy, onClick = { confirmUndo = true }) { Text("Undo last restore") }
        }
    }
    confirmRestore?.let { uri ->
        SlideAlertDialog(
            onDismissRequest = { confirmRestore = null },
            title = { Text("Restore this backup?") },
            text = { Text("It replaces the library, history, addons and settings here. What's here now is kept until the next restore, so this can be undone.") },
            confirmButton = { TextButton(onClick = { confirmRestore = null; vm.restoreBackup(uri) }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { confirmRestore = null }) { Text("Cancel") } },
        )
    }
    if (confirmUndo) {
        SlideAlertDialog(
            onDismissRequest = { confirmUndo = false },
            title = { Text("Undo the last restore?") },
            text = { Text("Brings back the data from before it. What's here now is kept in its place, so this can be undone too.") },
            confirmButton = { TextButton(onClick = { confirmUndo = false; vm.undoRestore() }) { Text("Undo") } },
            dismissButton = { TextButton(onClick = { confirmUndo = false }) { Text("Cancel") } },
        )
    }
    ready?.let { text ->
        SlideAlertDialog(
            onDismissRequest = {},
            title = { Text("Ready to restore") },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { restartNagare(context) }) { Text("Restart now") } },
            dismissButton = { TextButton(onClick = vm::cancelRestore) { Text("Cancel") } },
        )
    }
}

private fun backgroundLabel(v: BackgroundPlay) = when (v) {
    BackgroundPlay.PIP -> "Picture-in-picture"
    BackgroundPlay.AUDIO -> "Keep the sound playing"
    BackgroundPlay.PAUSE -> "Pause"
}

private fun sizeLabel(v: UiSize) = when (v) {
    UiSize.COMPACT -> "Compact"
    UiSize.STANDARD -> "Standard"
    UiSize.COMFY -> "Comfy"
}

private fun tabBarLabel(p: TabBarPosition) = when (p) {
    TabBarPosition.BOTTOM -> "Bottom"
    TabBarPosition.TOP -> "Top"
}

private fun homeTabLabel(t: HomeTab) = when (t) {
    HomeTab.ACTIVITY -> "Activity"
    HomeTab.DISCOVER -> "Discover"
    HomeTab.LIBRARY -> "Library"
}

private fun leadLabel(minutes: Int) = when {
    minutes == 0 -> "Don't remind"
    minutes < 60 -> "$minutes minutes before"
    minutes == 60 -> "1 hour before"
    else -> "${minutes / 60} hours before"
}

private val alertStatuses = listOf(ListStatus.CURRENT, ListStatus.REPEATING, ListStatus.PLANNING, ListStatus.PAUSED)

private fun hemisphereLabel(h: Hemisphere) = when (h) {
    Hemisphere.AUTO -> "From time zone"
    Hemisphere.NORTH -> "North"
    Hemisphere.SOUTH -> "South"
}

private fun fontLabel(f: AppFont) = when (f) {
    AppFont.SYSTEM -> "System"
    AppFont.SANS_SERIF -> "Sans serif"
    AppFont.SERIF -> "Serif"
    AppFont.MONOSPACE -> "Monospace"
    AppFont.CURSIVE -> "Cursive"
}

private fun themeLabel(m: ThemeMode) = when (m) {
    ThemeMode.DARK -> "Dark"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.SYSTEM -> "Follow system"
}

private fun renderModeLabel(m: SubtitleRenderMode) = when (m) {
    SubtitleRenderMode.OVERLAY_OPEN_GL -> "Overlay, GPU (recommended)"
    SubtitleRenderMode.OVERLAY_CANVAS -> "Overlay, CPU"
    SubtitleRenderMode.EFFECTS_OPEN_GL -> "Video effect, GPU"
    SubtitleRenderMode.CUES -> "Static (no animations)"
}

@Composable
internal fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 8.dp))
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(16.dp))
}

@Composable
internal fun SwitchRow(label: String, checked: Boolean, hint: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label)
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Preset values as chips, plus "Custom…" for any number. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PresetRow(
    label: String,
    presets: List<Int>,
    value: Int,
    format: (Int) -> String,
    customUnit: String,
    toCustom: (Int) -> String,
    fromCustom: (String) -> Int?,
    hint: String? = null,
    onSelect: (Int) -> Unit,
) {
    var custom by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("$label: ${format(value)}")
        hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        FlowRow(
            Modifier.padding(top = 4.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        ) {
            presets.forEach { p -> FilterChip(selected = p == value, onClick = { onSelect(p) }, label = { Text(format(p)) }) }
            FilterChip(selected = value !in presets, onClick = { custom = true }, label = { Text(if (value in presets) "Custom…" else "Custom: ${format(value)}") })
        }
    }
    if (custom) {
        var text by remember { mutableStateOf(toCustom(value)) }
        val parsed = fromCustom(text)
        SlideAlertDialog(
            onDismissRequest = { custom = false },
            title = { Text(label) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    suffix = { Text(customUnit) },
                    isError = text.isNotBlank() && parsed == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            },
            confirmButton = {
                TextButton(enabled = parsed != null, onClick = { custom = false; parsed?.let(onSelect) }) { Text("Set") }
            },
            dismissButton = { TextButton(onClick = { custom = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> MultiChoiceRow(label: String, options: List<T>, selected: Set<T>, name: (T) -> String, onChange: (Set<T>) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(label)
        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            options.forEach { o ->
                FilterChip(
                    selected = o in selected,
                    onClick = { onChange(if (o in selected) selected - o else selected + o) },
                    label = { Text(name(o)) },
                )
            }
        }
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, onChange: (Float) -> Unit) {
    // Moves freely while dragged; the setting is written once, when the drag ends.
    val slider = remember(value, steps, range) { SliderState(value, steps, range) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(label)
        Slider(state = slider, onValueChange = { slider.value = it }, onValueChangeFinished = { onChange(slider.value) })
    }
}

@Composable
private fun <T> GestureChoice<T>.Row(g: PlayerGestures, onChange: (PlayerGestures) -> Unit) =
    ChoiceRow(title, options, get(g), name) { onChange(set(g, it)) }

@Composable
private fun <T> ChoiceRow(label: String, options: List<T>, selected: T, name: (T) -> String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { open = true }.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(label)
        Text(name(selected), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) {
        SlideAlertDialog(
            onDismissRequest = { open = false },
            title = { Text(label) },
            text = {
                Column {
                    options.forEach { option ->
                        Row(
                            Modifier.fillMaxWidth().clickable { open = false; onSelect(option) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = option == selected, onClick = { open = false; onSelect(option) })
                            Text(name(option))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } },
        )
    }
}

@Composable
internal fun TextSetting(label: String, value: String, hint: String? = null, onSave: (String) -> Unit) {
    // Saveable: kept while its section is scrolled out of the lazy list, so unsaved text isn't lost.
    var text by rememberSaveable(value) { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(label) },
        supportingText = hint?.let { { Text(it) } },
        singleLine = true,
        trailingIcon = {
            if (text != value) TextButton(onClick = { onSave(text) }) { Text("Save") }
        },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

/** "Label: 1.2 GB" with a Clear button. */
@Composable
private fun SizeRow(label: String, bytes: Long, onClear: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$label: ${formatBytes(bytes)}", modifier = Modifier.weight(1f))
        OutlinedButton(onClick = onClear) { Text("Clear") }
    }
}
