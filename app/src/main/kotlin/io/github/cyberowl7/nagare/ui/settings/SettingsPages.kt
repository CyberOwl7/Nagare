package io.github.cyberowl7.nagare.ui.settings

import android.net.Uri
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cyberowl7.nagare.BuildConfig
import io.github.cyberowl7.nagare.core.data.ANILIST_PER_MINUTE_PRESETS
import io.github.cyberowl7.nagare.core.data.ARTWORK_PARALLEL_PRESETS
import io.github.cyberowl7.nagare.core.data.AppFont
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.BackgroundPlay
import io.github.cyberowl7.nagare.core.data.CONTINUE_LIMIT_PRESETS
import io.github.cyberowl7.nagare.core.data.ClockFormat
import io.github.cyberowl7.nagare.core.data.ColourTheme
import io.github.cyberowl7.nagare.core.data.DateStyle
import io.github.cyberowl7.nagare.core.data.Hemisphere
import io.github.cyberowl7.nagare.core.data.HomeTab
import io.github.cyberowl7.nagare.core.data.IMAGE_CACHE_PRESETS_MB
import io.github.cyberowl7.nagare.core.data.OTHER_PER_SECOND_PRESETS
import io.github.cyberowl7.nagare.core.data.PlayerGestures
import io.github.cyberowl7.nagare.core.data.REFRESHER_PRESETS_H
import io.github.cyberowl7.nagare.core.data.SCHEDULE_PAST_DAYS_PRESETS
import io.github.cyberowl7.nagare.core.data.SEEK_STEP_PRESETS_S
import io.github.cyberowl7.nagare.core.data.SubtitleRenderMode
import io.github.cyberowl7.nagare.core.data.TEXT_SCALE_PRESETS
import io.github.cyberowl7.nagare.core.data.TORRENT_CACHE_PRESETS_MB
import io.github.cyberowl7.nagare.core.data.TabBarPosition
import io.github.cyberowl7.nagare.core.data.ThemeMode
import io.github.cyberowl7.nagare.core.data.UiSize
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.Quality
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.debug.shareDebugFile
import io.github.cyberowl7.nagare.player.GestureChoice
import io.github.cyberowl7.nagare.player.GestureLabels
import io.github.cyberowl7.nagare.ui.components.AppFormats
import io.github.cyberowl7.nagare.ui.components.ConfirmDialog
import io.github.cyberowl7.nagare.ui.components.LocalFormats
import io.github.cyberowl7.nagare.ui.components.QuietText
import io.github.cyberowl7.nagare.ui.components.ScreenBar
import io.github.cyberowl7.nagare.ui.components.SlideAlertDialog
import io.github.cyberowl7.nagare.ui.components.formatBytes
import io.github.cyberowl7.nagare.ui.components.label
import io.github.cyberowl7.nagare.ui.home.title
import io.github.cyberowl7.nagare.ui.theme.isAppInDarkTheme
import io.github.cyberowl7.nagare.update.UpdateCheck
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * One of Settings' pages, opened at [section] (a search hit). Its sections are list items in the order of
 * [SettingsPage.sections], which is how a hit finds its place.
 */
@Composable
internal fun SettingsPageScreen(
    page: SettingsPage,
    section: String?,
    onBack: () -> Unit,
    links: SettingsLinks,
    /** The app's already loaded settings, shown until the page's own arrive. */
    initial: AppSettings,
    vm: SettingsViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val disk by vm.diskUsage.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.refreshCacheSize() }
    val message by vm.messages.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Until the page's own values arrive (a few frames in, mid-slide), the app's copy: no flip of every row.
    val s = if (state.loaded) state.settings else initial
    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            vm.consumeMessage()
        }
    }
    val list = rememberLazyListState(page.sections.indexOfFirst { it.key == section }.coerceAtLeast(0))
    Column(Modifier.fillMaxSize()) {
        ScreenBar(page.title, onBack)
        BarLine(list.canScrollBackward)
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = settingsPadding()) {
            when (page) {
                SettingsPage.APPEARANCE -> appearancePage(vm, s)
                SettingsPage.HOME -> homePage(vm, s)
                SettingsPage.NOTIFICATIONS -> notificationsPage(vm, s, links.schedule)
                SettingsPage.STREAMS -> streamsPage(vm, s, state.addonCount, links.addons)
                SettingsPage.PLAYBACK -> playbackPage(vm, s)
                SettingsPage.CONTROLS -> controlsPage(vm, s)
                SettingsPage.NETWORK -> networkPage(vm, s, links.networks)
                SettingsPage.STORAGE -> storagePage(vm, s, disk)
                SettingsPage.BACKUP -> backupPage(vm)
                SettingsPage.ABOUT -> aboutPage(vm, s, disk)
                // Screens of their own (SettingsLinks).
                SettingsPage.ANILIST, SettingsPage.DOWNLOADS -> {}
            }
        }
    }
}

/** Colours, text and how dates are written. */
private fun LazyListScope.appearancePage(vm: SettingsViewModel, s: AppSettings) {
    item(key = "Theme") {
        SectionCard("Theme") {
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
        }
    }
    item(key = "Text") {
        SectionCard("Text and size") {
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
        }
    }
    item(key = "Region") {
        SectionCard("Date and time") {
            val context = LocalContext.current
            // The phone's own setting, not the one chosen here: that's what "like the phone" would give.
            val phoneFormat = remember(context) { AppFormats(use24h = DateFormat.is24HourFormat(context)) }
            val sample = LocalDateTime.of(2026, 11, 25, 18, 30)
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
        }
    }
}

/** The three tabs and the schedule. */
private fun LazyListScope.homePage(vm: SettingsViewModel, s: AppSettings) {
    item(key = "Home") {
        SectionCard("Home screen") {
            ChoiceRow("Tab bar", TabBarPosition.entries, s.tabBarPosition, ::tabBarLabel) { p ->
                vm.update { setTabBarPosition(p) }
            }
            ChoiceRow("Open on", HomeTab.entries, s.defaultTab, { it.title }) { t -> vm.update { setDefaultTab(t) } }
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
            SettingRow("Discover feed", "Rows, order and genre rows: the tune button on Discover") {
                OutlinedButton(onClick = { vm.update { resetDiscoverFeed() } }) { Text("Reset") }
            }
        }
    }
    item(key = "Schedule") {
        SectionCard("Schedule") {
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
        }
    }
}

/** What Nagare tells you about, and what it fetches on its own. */
private fun LazyListScope.notificationsPage(vm: SettingsViewModel, s: AppSettings, onOpenSchedule: () -> Unit) {
    item(key = "Alerts") {
        SectionCard("Alerts") {
            val a = s.alerts
            CardNote("For airing shows in your library. Turn them off for one show with the bell on its page or in the schedule.")
            SwitchRow("When an episode airs", a.onAir, hint = "From AniList's airing schedule") { v -> vm.update { setAlertOnAir(v) } }
            ChoiceRow("Remind me before it airs", listOf(0, 15, 30, 60, 180), a.remindBeforeMinutes, ::leadLabel) { v ->
                vm.update { setAlertRemindBefore(v) }
            }
            SwitchRow("When a good stream is up", a.whenStreamable, hint = "Asks your stream sources after each new episode airs") { v ->
                vm.update { setAlertStreamable(v) }
            }
        }
    }
    item(key = "Background downloads") {
        SectionCard("Background downloads") {
            val a = s.alerts
            SwitchRow(
                "Download new episodes in the background",
                a.autoDownload,
                hint = "On Wi-Fi, once a stream meets the limits below, so they play at once and offline. " +
                    "Also keeps played files; the torrent cache limit under Storage applies.",
            ) { v -> vm.setAutoDownload(v) }
            if (a.autoDownload) {
                SwitchRow("Only while charging", a.downloadWhileChargingOnly) { v -> vm.update { setDownloadWhileChargingOnly(v) } }
            }
        }
    }
    item(key = "Good stream") {
        // The item stays without it, so the ones after it keep their place (a search hit goes by it).
        if (s.alerts.checksStreams) SectionCard("What counts as a good stream") {
            val a = s.alerts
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
    }
    item(key = "Checking") {
        SectionCard("Checking") {
            val a = s.alerts
            MultiChoiceRow("Shows to watch", alertStatuses, a.statuses, { it.label }) { v ->
                vm.update { setAlertStatuses(v) }
            }
            ChoiceRow("Check every", listOf(15, 30, 60, 180, 360), a.checkIntervalMinutes, { m ->
                if (m < 60) "$m minutes" else if (m == 60) "hour" else "${m / 60} hours"
            }) { v -> vm.update { setAlertInterval(v) } }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = vm::checkReleasesNow, enabled = a.enabled) { Text("Check now") }
                OutlinedButton(onClick = onOpenSchedule) { Text("Schedule") }
            }
        }
    }
}

/** Where streams come from and which are preferred. */
private fun LazyListScope.streamsPage(vm: SettingsViewModel, s: AppSettings, addonCount: Int, onOpenAddons: () -> Unit) {
    item(key = "Stream sources") {
        SectionCard("Sources") {
            LinkRow("Stremio addons", if (addonCount == 0) "None yet: add one to find streams" else "$addonCount installed", onOpenAddons)
        }
    }
    item(key = "Streams") {
        SectionCard("Which streams come first") {
            ChoiceRow("Preferred maximum quality", Quality.entries.filter { it != Quality.UNKNOWN && it != Quality.P360 && it != Quality.P576 }, s.stream.maxQuality, { it.label }) { q ->
                vm.update { setMaxQuality(q) }
            }
            SwitchRow("Prefer dual audio releases", s.stream.preferDualAudio) { v -> vm.update { setPreferDualAudio(v) } }
            SwitchRow("Avoid HEVC (for older devices)", s.stream.avoidHevc) { v -> vm.update { setAvoidHevc(v) } }
            TextSetting("Preferred release groups", s.stream.preferredGroups.joinToString(", "), hint = "Comma separated, best first", empty = "None") { v ->
                vm.update { setPreferredGroups(v.split(',').map { it.trim() }.filter { it.isNotEmpty() }) }
            }
        }
    }
}

/** How episodes play, their sound and their subtitles. */
private fun LazyListScope.playbackPage(vm: SettingsViewModel, s: AppSettings) {
    item(key = "Playback") {
        SectionCard("Episodes") {
            SwitchRow(
                "Start the best stream right away",
                s.autoPickStream,
                hint = "Tap an episode to play; hold it (or the sources button) to choose",
            ) { v -> vm.update { setAutoPickStream(v) } }
            SwitchRow("Suggest another source when a stream is slow", s.slowStreamPrompt) { v -> vm.update { setSlowStreamPrompt(v) } }
            SwitchRow("Play next episode automatically", s.autoPlayNext) { v -> vm.update { setAutoPlayNext(v) } }
            ChoiceRow("Offer a refresher of the previous episode", REFRESHER_PRESETS_H, s.refresherAfterHours, ::refresherLabel) { v ->
                vm.update { setRefresherAfterHours(v) }
            }
            CardNote("When you start an episode that long after the one before: a button plays about two minutes of scenes from it, then your episode.")
            SwitchRow(
                "Fill black bars",
                s.ambientFill,
                hint = "Shows a blurred copy of the picture where it doesn't fill the screen",
            ) { v -> vm.update { setAmbientFill(v) } }
            SliderRow(
                "Count as watched after",
                s.completionThreshold,
                0.5f..1f,
                steps = 9,
                format = { "${(it * 100).roundToInt()}%" },
                hint = "Not before the ending starts, when the episode has one that's known",
            ) { v -> vm.update { setCompletionThreshold(v) } }
        }
    }
    item(key = "Languages") {
        SectionCard("Sound and subtitles") {
            LanguageRow("Audio language", s.preferredAudioLanguage) { v -> vm.update { setPreferredAudioLanguage(v) } }
            LanguageRow("Subtitle language", s.preferredSubtitleLanguage) { v -> vm.update { setPreferredSubtitleLanguage(v) } }
            SwitchRow(
                "Prefer faithful translations",
                s.faithfulSubtitles,
                hint = "Replaces English subtitles with ones that keep closer to the Japanese, honorifics included, when they can " +
                    "be found. Looks up episodes you play on an outside subtitle service, which sees your IP address",
            ) { v -> vm.update { setFaithfulSubtitles(v) } }
            ChoiceRow("Subtitle renderer (ASS/SSA)", SubtitleRenderMode.entries, s.subtitleRenderMode, ::renderModeLabel) { m ->
                vm.update { setSubtitleRenderMode(m) }
            }
        }
    }
}

/** Touching the player, leaving it, and its notification. */
private fun LazyListScope.controlsPage(vm: SettingsViewModel, s: AppSettings) {
    item(key = "Player gestures") {
        SectionCard("Gestures") {
            val g = s.gestures
            fun set(v: PlayerGestures) = vm.update { setPlayerGestures(v) }
            SwitchRow(GestureLabels.SWIPES, g.swipes, hint = "Off: no swipe does anything (taps, hold and pinch still work)") { v ->
                set(g.copy(swipes = v))
            }
            GestureLabels.choices(g).forEach { it.Row(g, ::set) }
            SwitchRow(GestureLabels.MIDDLE_DOUBLE_TAP, g.middleDoubleTapPlays) { v -> set(g.copy(middleDoubleTapPlays = v)) }
            SwitchRow(GestureLabels.PINCH, g.pinchZoom) { v -> set(g.copy(pinchZoom = v)) }
        }
    }
    item(key = "Leaving the player") {
        SectionCard("Leaving the player") {
            ChoiceRow("When Nagare leaves the screen while playing", BackgroundPlay.entries, s.backgroundPlay, ::backgroundLabel) { v ->
                vm.update { setBackgroundPlay(v) }
            }
            CardNote(
                when (s.backgroundPlay) {
                    BackgroundPlay.PIP -> "Home or another app: the video goes on in a small window. Screen off: pauses."
                    BackgroundPlay.AUDIO -> "Home, another app or the screen off: the sound goes on, with controls in the notification."
                    BackgroundPlay.PAUSE -> "Pauses; the player is where you left it when you come back."
                },
            )
            SwitchRow("Back goes to picture-in-picture", s.pipOnBack, hint = "While playing; otherwise Back closes the player") { v ->
                vm.update { setPipOnBack(v) }
            }
            SwitchRow("Seek buttons in picture-in-picture", s.pipSeekButtons, hint = "Otherwise only play and pause") { v ->
                vm.update { setPipSeekButtons(v) }
            }
            ChoiceRow("Seek buttons jump", SEEK_STEP_PRESETS_S, s.seekStepSeconds, { "$it seconds" }) { v -> vm.update { setSeekStepSeconds(v) } }
        }
    }
    item(key = "Player notification") {
        SectionCard("Notification") {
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
        }
    }
}

/** Torrents, their limits, and how often services are asked. */
private fun LazyListScope.networkPage(vm: SettingsViewModel, s: AppSettings, onOpenNetworks: () -> Unit) {
    item(key = "Torrents") {
        SectionCard("Torrents") {
            SwitchRow("Wi-Fi only", s.wifiOnly) { v -> vm.update { setWifiOnly(v) } }
            LinkRow("Networks & speed", "Measured speed per network, how streams will play on it, and its own limits", onOpenNetworks)
            SwitchRow(
                "Preload the next episode",
                s.torrent.preload,
                hint = "Fetches the first few MB of the episode a show page would play, and downloads the whole next " +
                    "episode from half-way through the current one, so it starts at once and plays from disk (of a cached " +
                    "debrid link, the first 32 MB). Only on " +
                    "unmetered networks, and only with 1 GB to spare on the disk.",
            ) { v -> vm.update { setPreload(v) } }
            SwitchRow(
                "Keep downloaded episodes", s.torrent.keepFiles,
                hint = "Watched episodes stay until the cache limit is reached (background downloads stay too, within the limit)",
            ) { v ->
                vm.update { setKeepFiles(v) }
            }
            SliderRow(
                "Upload limit",
                s.torrent.uploadLimitKiBps.toFloat(), 0f..2000f, steps = 19,
                format = { it.roundToInt().let { kib -> if (kib == 0) "Unlimited" else "$kib KiB/s" } },
                hint = "A network's own limit comes first",
            ) { v -> vm.update { setUploadLimit(v.roundToInt()) } }
        }
    }
    item(key = "Advanced torrents") {
        SectionCard("Advanced") {
            SliderRow("Max connections", s.torrent.maxConnections.toFloat(), 50f..1000f, steps = 18, format = { "${it.roundToInt()}" }) { v ->
                vm.update { setMaxConnections(v.roundToInt()) }
            }
            SwitchRow(
                "Announce to public trackers too",
                s.torrent.publicTrackers,
                hint = "Finds more peers in the first seconds; turn off for private-tracker setups",
            ) { v -> vm.update { setPublicTrackers(v) } }
            SwitchRow(
                "Fast disk engine",
                s.torrent.threadedDiskIo,
                hint = if (s.fastDiskFallbackAt > 0) {
                    "Turned off after Nagare crashed in it ${LocalFormats.current.dayInText(s.fastDiskFallbackAt)}; the plain engine is " +
                        "used instead. Turn it on to try again. Applies after restarting Nagare."
                } else {
                    "Writes and checks downloaded pieces on their own threads, so fast swarms aren't held back. Should Nagare " +
                        "crash in it, the plain engine takes over. Applies after restarting Nagare."
                },
            ) { v -> vm.update { setThreadedDiskIo(v) } }
        }
    }
    item(key = "Requests") {
        SectionCard("Request limits") {
            CardNote(
                "Nagare spaces out its requests so services don't rate-limit it; after a \"too many requests\" " +
                    "answer it waits as long as the service asks. Lower these if you still hit limits.",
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
            CardNote("Fewer at once loads a list's images in order, top first.")
        }
    }
}

/** What Nagare keeps on this device. */
private fun LazyListScope.storagePage(vm: SettingsViewModel, s: AppSettings, disk: DiskUsage) {
    item(key = "Storage") {
        SectionCard("Space") {
            val torrentLimitMb = if (s.torrent.cacheLimitBytes == Long.MAX_VALUE) 0 else (s.torrent.cacheLimitBytes shr 20).toInt()
            PresetRow(
                "Episode cache limit",
                TORRENT_CACHE_PRESETS_MB,
                torrentLimitMb,
                format = { if (it == 0) "No limit" else formatBytes(it.toLong() shl 20) },
                customUnit = "GB",
                toCustom = { if (it == 0) "" else "%.1f".format(it / 1024.0) },
                fromCustom = { text -> text.replace(',', '.').toDoubleOrNull()?.let { (it * 1024).roundToInt() } },
                hint = if (s.torrent.keepFiles || s.alerts.autoDownload) "Oldest episodes are deleted past this; ones you downloaded yourself stay"
                else "Applies when \"Keep downloaded episodes\" or automatic downloads are on",
            ) { v -> vm.update { setCacheLimitMb(v) } }
            var confirmClear by remember { mutableStateOf(false) }
            SizeRow("Episodes on disk", disk.episodes) { confirmClear = true }
            if (confirmClear) {
                ConfirmDialog(
                    title = "Clear episodes on disk?",
                    text = "Deletes every episode kept on this device, including the ones you downloaded yourself. " +
                        "What's playing or downloading right now stays.",
                    confirm = "Clear",
                    onDismiss = { confirmClear = false },
                    onConfirm = { vm.clearCache() },
                )
            }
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
        }
    }
    item(key = "Artwork") {
        SectionCard("Artwork") {
            CardNote(
                "Covers, banners and episode thumbnails come from AniList and ani.zip. With a free TMDB API key " +
                    "(themoviedb.org → Settings → API), show pages also get TMDB's sharper backdrops.",
            )
            TextSetting("TMDB API key or read access token", s.tmdbApiKey, shown = { "Saved" }) { v -> vm.update { setTmdbApiKey(v) } }
        }
    }
}

/** Backups, and clearing the watch history. */
private fun LazyListScope.backupPage(vm: SettingsViewModel) {
    item(key = "Backup") {
        SectionCard("Backup") {
            BackupRows(vm)
        }
    }
    item(key = "History") {
        SectionCard("Watch history") {
            var confirm by remember { mutableStateOf(false) }
            SettingRow("Clear watch history", "Resume positions and watched marks on this device", Modifier.clickable { confirm = true })
            if (confirm) {
                ConfirmDialog(
                    title = "Clear watch history?",
                    text = "Removes resume positions and watched marks on this device. Your list and AniList stay as they are.",
                    confirm = "Clear",
                    onDismiss = { confirm = false },
                    onConfirm = { vm.clearHistory() },
                )
            }
        }
    }
}

/** The version, updates, and the debug log. */
private fun LazyListScope.aboutPage(vm: SettingsViewModel, s: AppSettings, disk: DiskUsage) {
    item(key = "About") {
        SectionCard("Nagare") {
            CardNote(
                "Nagare ${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_ID})\n" +
                    "Copyright (C) 2026 CyberOwl7. Free software under the GNU GPL, version 3 or later, with no warranty.\n" +
                    "Nagare doesn't host or index any content. It plays streams from the sources you add; " +
                    "make sure you're allowed to access what you stream where you live.\n" +
                    "This product uses the TMDB API but is not endorsed or certified by TMDB.",
            )
            UpdateRow(vm)
            var licences by remember { mutableStateOf(false) }
            LinkRow("Licences", "Nagare's own, and those of the software in it", onClick = { licences = true })
            LicencesSheet(licences, onDismiss = { licences = false })
        }
    }
    item(key = "Debug") {
        SectionCard("Debug") {
            val context = LocalContext.current
            SwitchRow(
                "Debug mode",
                s.debugMode,
                hint = "Records what the player and torrent engine do, including the names of what you play, so a problem can be " +
                    "shared and fixed. Addresses are cut to the site's name before sharing, as they can have keys in them. " +
                    "Uses more battery and storage: turn it off when done.",
            ) { v -> vm.update { setDebugMode(v) } }
            if (s.debugMode) {
                val shareScope = rememberCoroutineScope()
                SizeRow("Debug log", disk.debugLog) { vm.clearDebugLog() }
                Button(
                    onClick = { shareScope.launch { shareDebugFile(context, vm.exportDebugLog()) } },
                    modifier = Modifier.padding(horizontal = 16.dp),
                ) { Text("Share debug log") }
            }
        }
    }
}

/** Settings → About: Check for updates, what it found, and Update when there's a newer release. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateRow(vm: SettingsViewModel) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<UpdateCheck?>(null) }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !checking, onClick = {
                checking = true
                scope.launch {
                    result = vm.checkForUpdates()
                    checking = false
                }
            }) { Text(if (checking) "Checking…" else "Check for updates") }
            (result as? UpdateCheck.Available)?.let { update ->
                Button(onClick = { vm.showUpdate(update) }) { Text("Update to ${update.version}") }
            }
        }
        val line = when (val r = result) {
            is UpdateCheck.Available -> "Nagare ${r.version} is out."
            UpdateCheck.UpToDate -> "This is the newest version."
            is UpdateCheck.Failed -> "Couldn't check: ${r.message}"
            null -> "Nagare also looks for a new version on its own, twice a day at most."
        }
        QuietText(line, Modifier.padding(top = 4.dp))
    }
}

/** Settings → Data: a full backup to a file, a restore from one or from an automatic copy, and undoing the last restore. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackupRows(vm: SettingsViewModel) {
    val context = LocalContext.current
    val busy by vm.backupBusy.collectAsStateWithLifecycle()
    val canUndo by vm.canUndoRestore.collectAsStateWithLifecycle()
    val ready by vm.restoreReady.collectAsStateWithLifecycle()
    val savedAt by vm.backupSavedAt.collectAsStateWithLifecycle()
    var confirmRestore by remember { mutableStateOf<Uri?>(null) }
    var confirmUndo by remember { mutableStateOf(false) }
    var chooseCopy by remember { mutableStateOf(false) }
    val copies by vm.databaseCopies.collectAsStateWithLifecycle(emptyList())
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let(vm::exportBackup) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> confirmRestore = uri }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        QuietText(
            "Everything Nagare keeps: library, progress, history, addons, settings, network profiles and show marks. " +
                "Not the AniList login (it stays on this phone). Any later Nagare restores it. Keep the file to yourself: " +
                "addon addresses can have your debrid key in them.",
        )
        QuietText(
            "Nagare also keeps automatic copies on this phone, and goes back to them by itself if its data gets damaged. " +
                "You can go back to one too, say when shows went missing." +
                copies.firstOrNull()?.let { " Last one: ${LocalFormats.current.dateTime(it.madeAt)}." }.orEmpty(),
            Modifier.padding(top = 4.dp),
        )
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy, onClick = { save.launch("nagare-backup-${LocalDate.now()}.zip") }) { Text("Back up") }
            OutlinedButton(enabled = !busy, onClick = { open.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text("Restore…") }
            if (copies.isNotEmpty()) OutlinedButton(enabled = !busy, onClick = { chooseCopy = true }) { Text("Automatic copies…") }
            if (canUndo) OutlinedButton(enabled = !busy, onClick = { confirmUndo = true }) { Text("Undo last restore") }
        }
        val done = if (busy) "One moment…" else savedAt?.let { "Backup saved (${LocalFormats.current.dateTime(it)})." }
        if (done != null) QuietText(done, Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.primary)
    }
    confirmRestore?.let { uri ->
        ConfirmDialog(
            title = "Restore this backup?",
            text = "It replaces the library, history, addons and settings here. What's here now is kept until the next restore, so this can be undone.",
            confirm = "Restore",
            onDismiss = { confirmRestore = null },
            onConfirm = { vm.restoreBackup(uri) },
        )
    }
    if (chooseCopy) {
        SlideAlertDialog(
            onDismissRequest = { chooseCopy = false },
            title = { Text("Go back to a copy") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("It replaces the library, history and addons here; the settings stay. What's here now is kept until the next restore, so this can be undone.")
                    for (copy in copies) {
                        SettingRow(
                            LocalFormats.current.dateTime(copy.madeAt),
                            (if (copy.shows == 1) "1 show" else "${copy.shows} shows") + if (copy.beforeReplace) ", before a list replaced the library" else "",
                            Modifier.clickable { chooseCopy = false; vm.restoreCopy(copy) },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { chooseCopy = false }) { Text("Cancel") } },
        )
    }
    if (confirmUndo) {
        ConfirmDialog(
            title = "Undo the last restore?",
            text = "Brings back the data from before it. What's here now is kept in its place, so this can be undone too.",
            confirm = "Undo",
            onDismiss = { confirmUndo = false },
            onConfirm = { vm.undoRestore() },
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

private fun refresherLabel(hours: Int) = when {
    hours <= 0 -> "Never"
    hours < 24 -> "After $hours hours"
    hours == 24 -> "After a day"
    hours == 168 -> "After a week"
    else -> "After ${hours / 24} days"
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

internal fun themeLabel(m: ThemeMode) = when (m) {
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
private fun <T> GestureChoice<T>.Row(g: PlayerGestures, onChange: (PlayerGestures) -> Unit) =
    ChoiceRow(title, options, get(g), name) { onChange(set(g, it)) }
