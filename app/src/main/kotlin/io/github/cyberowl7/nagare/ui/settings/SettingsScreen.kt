package io.github.cyberowl7.nagare.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cyberowl7.nagare.BuildConfig
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.ui.components.HintIconButton
import io.github.cyberowl7.nagare.ui.components.ScreenBar
import io.github.cyberowl7.nagare.ui.components.changesWaiting
import io.github.cyberowl7.nagare.ui.components.formatBytes
import io.github.cyberowl7.nagare.ui.components.label
import io.github.cyberowl7.nagare.ui.home.title

/** Where Settings' rows lead when it isn't one of its own pages. */
data class SettingsLinks(
    val addons: () -> Unit = {},
    val schedule: () -> Unit = {},
    val aniList: () -> Unit = {},
    val networks: () -> Unit = {},
    val downloads: () -> Unit = {},
)

/** Settings: a row for each page, saying how it's set now, and a search over all of them. */
@Composable
internal fun SettingsScreen(
    onBack: () -> Unit,
    /** Opens a page, at a section (its key) when it's a search hit. */
    onOpen: (SettingsPage, String?) -> Unit,
    links: SettingsLinks,
    /** The app's already loaded settings, shown until the screen's own arrive. */
    initial: AppSettings,
    vm: SettingsViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val disk by vm.diskUsage.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.refreshCacheSize() }
    // Until the screen's own values arrive (a few frames in, mid-slide), the app's copy: no flip of every row.
    val s = if (state.loaded) state.settings else initial
    // The search: null while closed; open, it replaces the page with what matches.
    var search by rememberSaveable { mutableStateOf<String?>(null) }
    fun open(page: SettingsPage, section: String? = null) = when (page) {
        SettingsPage.ANILIST -> links.aniList()
        SettingsPage.DOWNLOADS -> links.downloads()
        else -> onOpen(page, section)
    }
    BackHandler(enabled = search != null) { search = null }
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Settings", onBack) {
            if (search == null) {
                HintIconButton(Icons.Filled.Search, "Search settings", { search = "" })
            } else {
                HintIconButton(Icons.Filled.Close, "Close search", { search = null })
            }
        }
        search?.let { query ->
            SettingsSearchResults(query, onQuery = { search = it }) { open(it.page, it.section.key) }
            return@Column
        }
        val list = rememberLazyListState()
        BarLine(list.canScrollBackward)
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = settingsPadding()) {
            items(SETTINGS_LAYOUT, key = { it.title }) { group ->
                SectionCard(group.title) {
                    group.pages.forEach { page -> PageRow(page, state, s, disk) { open(page) } }
                }
            }
        }
    }
}

@Composable
private fun PageRow(page: SettingsPage, state: SettingsState, s: AppSettings, disk: DiskUsage, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val account = state.account
    val title = when {
        page != SettingsPage.ANILIST -> page.title
        account == null -> "Connect AniList"
        account.needsReauth -> "Log in to AniList again"
        else -> page.title
    }
    val problem = page == SettingsPage.ANILIST && account?.needsReauth == true
    SettingRow(
        title,
        page.summary(state, s, disk),
        Modifier.clickable(onClick = onClick),
        detailColor = if (problem) colors.error else colors.onSurfaceVariant,
        leading = {
            Surface(shape = CircleShape, color = colors.surfaceContainerHighest, contentColor = colors.primary) {
                Icon(page.icon, null, Modifier.padding(10.dp).size(20.dp))
            }
        },
    )
}

/** How a page is set now, or what's on it, under its name. */
private fun SettingsPage.summary(state: SettingsState, s: AppSettings, disk: DiskUsage): String = when (this) {
    SettingsPage.APPEARANCE -> "${themeLabel(s.themeMode)}, ${colourLabel(s.colourTheme)}, text at ${s.textScale}%"
    SettingsPage.HOME -> "Opens on ${s.defaultTab.title}; tab bar, swipes and lists"
    SettingsPage.ANILIST -> {
        val account = state.account
        when {
            account == null -> "Log in, or import a public list by user name"
            account.needsReauth -> "AniList rejected the saved login (${changesWaiting(state.pendingSync)})"
            state.pendingSync > 0 -> "Logged in as ${account.name}, ${changesWaiting(state.pendingSync)} to sync"
            else -> "Logged in as ${account.name}"
        }
    }
    SettingsPage.NOTIFICATIONS -> with(s.alerts) {
        listOfNotNull(
            "new episodes".takeIf { onAir },
            "reminders".takeIf { remindBeforeMinutes > 0 },
            "good streams".takeIf { whenStreamable },
            "background downloads".takeIf { autoDownload },
        ).joinToString(", ").replaceFirstChar(Char::uppercase).ifEmpty { "Off" }
    }
    SettingsPage.STREAMS -> when (state.addonCount) {
        0 -> "No sources yet: add one to find streams"
        1 -> "1 source, up to ${s.stream.maxQuality.label}"
        else -> "${state.addonCount} sources, up to ${s.stream.maxQuality.label}"
    }
    SettingsPage.PLAYBACK -> "Autoplay, languages and subtitles"
    SettingsPage.CONTROLS -> "Gestures, picture-in-picture and the notification"
    SettingsPage.NETWORK -> if (s.wifiOnly) "Streams on Wi-Fi only; speed and limits" else "Streams on any network; speed and limits"
    SettingsPage.DOWNLOADS -> "Episodes downloading and on this device"
    SettingsPage.STORAGE -> "${formatBytes(disk.episodes + disk.images)} used"
    SettingsPage.BACKUP -> "Save or restore everything Nagare keeps"
    SettingsPage.ABOUT -> "Version ${BuildConfig.VERSION_NAME}, updates and debugging"
}
