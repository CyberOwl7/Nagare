package io.github.cyberowl7.nagare.ui.settings

import android.os.Build
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cyberowl7.nagare.BuildConfig
import io.github.cyberowl7.nagare.core.data.SubtitleRenderMode
import io.github.cyberowl7.nagare.core.data.TabBarPosition
import io.github.cyberowl7.nagare.core.data.ThemeMode
import io.github.cyberowl7.nagare.core.model.Quality
import io.github.cyberowl7.nagare.core.model.TitleLanguage
import io.github.cyberowl7.nagare.ui.components.formatBytes
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenAddons: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val cacheSize by vm.cacheSize.collectAsStateWithLifecycle()
    val message by vm.messages.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = state.settings
    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            vm.consumeMessage()
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Settings") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
        )
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Section("Appearance")
            ChoiceRow("Theme", ThemeMode.entries, s.themeMode, ::themeLabel) { m -> vm.update { setThemeMode(m) } }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SwitchRow("Use wallpaper colours", s.dynamicColor) { v -> vm.update { setDynamicColor(v) } }
            }
            ChoiceRow("Tab bar", TabBarPosition.entries, s.tabBarPosition, { if (it == TabBarPosition.BOTTOM) "Bottom" else "Top" }) { p ->
                vm.update { setTabBarPosition(p) }
            }
            ChoiceRow("Titles", TitleLanguage.entries, s.titleLanguage, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { l ->
                vm.update { setTitleLanguage(l) }
            }

            Section("Artwork")
            Text(
                "Covers, banners and episode thumbnails come from AniList and ani.zip. With a free TMDB API key " +
                    "(themoviedb.org → Settings → API), show pages also get TMDB's sharper backdrops.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            TextSetting("TMDB API key or read access token", s.tmdbApiKey) { v -> vm.update { setTmdbApiKey(v) } }

            Section("AniList")
            val account = state.account
            if (account == null || account.needsReauth) {
                Text(
                    if (account?.needsReauth == true) {
                        "AniList rejected the saved login. Log in again to resume syncing (${state.pendingSync} changes waiting)."
                    } else {
                        "Log in to sync your list and episode progress with AniList. Without an account, progress is kept on this device."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Button(
                    onClick = {
                        scope.launch {
                            val url = vm.loginUrl()
                            if (url == null) {
                                Toast.makeText(context, "Set an AniList client ID below first", Toast.LENGTH_LONG).show()
                            } else {
                                CustomTabsIntent.Builder().build().launchUrl(context, url.toUri())
                            }
                        }
                    },
                    modifier = Modifier.padding(16.dp),
                ) { Text("Log in with AniList") }
            } else {
                Text("Logged in as ${account.name}", modifier = Modifier.padding(horizontal = 16.dp))
                Text(
                    if (state.pendingSync > 0) "${state.pendingSync} changes waiting to sync" else "Everything synced",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Row(Modifier.padding(16.dp)) {
                    Button(onClick = vm::syncNow) { Text("Sync now") }
                    OutlinedButton(onClick = { vm.logout() }, modifier = Modifier.padding(start = 12.dp)) { Text("Log out") }
                }
            }
            SwitchRow("Sync progress automatically", s.syncEnabled) { v -> vm.update { setSyncEnabled(v) } }
            TextSetting(
                "AniList client ID",
                s.aniListClientId,
                hint = if (BuildConfig.ANILIST_CLIENT_ID.isNotBlank()) "Optional: overrides the built-in one" else
                    "Create a client at anilist.co/settings/developer with redirect URL nagare://anilist-auth",
            ) { v -> vm.update { setAniListClientId(v) } }

            Section("Stream sources")
            Text(
                "${state.addonCount} addon(s) installed",
                modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenAddons).padding(16.dp),
            )

            Section("Streams")
            ChoiceRow("Preferred maximum quality", Quality.entries.filter { it != Quality.UNKNOWN && it != Quality.P360 && it != Quality.P576 }, s.stream.maxQuality, { it.label }) { q ->
                vm.update { setMaxQuality(q) }
            }
            SwitchRow("Prefer dual audio releases", s.stream.preferDualAudio) { v -> vm.update { setPreferDualAudio(v) } }
            SwitchRow("Avoid HEVC (for older devices)", s.stream.avoidHevc) { v -> vm.update { setAvoidHevc(v) } }
            TextSetting("Preferred release groups", s.stream.preferredGroups.joinToString(", "), hint = "Comma separated, best first") { v ->
                vm.update { setPreferredGroups(v.split(',').map { it.trim() }.filter { it.isNotEmpty() }) }
            }

            Section("Playback")
            SwitchRow("Play next episode automatically", s.autoPlayNext) { v -> vm.update { setAutoPlayNext(v) } }
            SliderRow(
                "Count as watched after ${(s.completionThreshold * 100).roundToInt()}%",
                s.completionThreshold, 0.5f..1f, steps = 9,
            ) { v -> vm.update { setCompletionThreshold(v) } }
            TextSetting("Preferred audio language", s.preferredAudioLanguage, hint = "ISO code, e.g. ja") { v -> vm.update { setPreferredAudioLanguage(v) } }
            TextSetting("Preferred subtitle language", s.preferredSubtitleLanguage, hint = "ISO code, e.g. en") { v -> vm.update { setPreferredSubtitleLanguage(v) } }
            ChoiceRow("Subtitle renderer (ASS/SSA)", SubtitleRenderMode.entries, s.subtitleRenderMode, ::renderModeLabel) { m ->
                vm.update { setSubtitleRenderMode(m) }
            }

            Section("Torrents")
            SwitchRow("Wi-Fi only", s.wifiOnly) { v -> vm.update { setWifiOnly(v) } }
            SliderRow("Max connections: ${s.torrent.maxConnections}", s.torrent.maxConnections.toFloat(), 50f..500f, steps = 8) { v ->
                vm.update { setMaxConnections(v.roundToInt()) }
            }
            SliderRow(
                "Upload limit: " + if (s.torrent.uploadLimitKiBps == 0) "unlimited" else "${s.torrent.uploadLimitKiBps} KiB/s",
                s.torrent.uploadLimitKiBps.toFloat(), 0f..2000f, steps = 19,
            ) { v -> vm.update { setUploadLimit(v.roundToInt()) } }
            SwitchRow("Keep downloaded episodes", s.torrent.keepFiles) { v -> vm.update { setKeepFiles(v) } }
            if (s.torrent.keepFiles) {
                SliderRow("Cache limit: ${formatBytes(s.torrent.cacheLimitBytes)}", (s.torrent.cacheLimitBytes shr 20).toFloat(), 1024f..32768f, steps = 30) { v ->
                    vm.update { setCacheLimitMb(v.roundToInt()) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Cache: ${formatBytes(cacheSize)}", modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { vm.clearCache() }) { Text("Clear") }
            }

            Section("Data")
            var confirm by remember { mutableStateOf(false) }
            TextButton(onClick = { confirm = true }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Clear watch history") }
            if (confirm) {
                AlertDialog(
                    onDismissRequest = { confirm = false },
                    title = { Text("Clear watch history?") },
                    text = { Text("Removes resume positions and watched marks on this device. Your list and AniList stay as they are.") },
                    confirmButton = { TextButton(onClick = { confirm = false; vm.clearHistory() }) { Text("Clear") } },
                    dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
                )
            }

            Section("About")
            Text(
                "Nagare ${BuildConfig.VERSION_NAME} · GPL-3.0\n" +
                    "Nagare doesn't host or index any content. It plays streams from the sources you add; " +
                    "make sure you're allowed to access what you stream where you live.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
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
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 8.dp))
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(16.dp))
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, onChange: (Float) -> Unit) {
    var local by remember(value) { mutableStateOf(value) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(label)
        Slider(value = local, onValueChange = { local = it }, onValueChangeFinished = { onChange(local) }, valueRange = range, steps = steps)
    }
}

@Composable
private fun <T> ChoiceRow(label: String, options: List<T>, selected: T, name: (T) -> String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { open = true }.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(label)
        Text(name(selected), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) {
        AlertDialog(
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
private fun TextSetting(label: String, value: String, hint: String? = null, onSave: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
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
