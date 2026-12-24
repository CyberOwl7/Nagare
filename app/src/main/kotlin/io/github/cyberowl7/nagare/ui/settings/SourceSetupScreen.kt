package io.github.cyberowl7.nagare.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.ui.components.ScreenBar
import io.github.cyberowl7.nagare.ui.components.readableInset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Notes that the page was seen once it's left, whichever way (its buttons, Back, pulled down). */
@HiltViewModel
class SourceSetupViewModel @Inject constructor(
    private val settings: SettingsRepository,
    @param:ApplicationScope private val appScope: CoroutineScope,
) : ViewModel() {
    override fun onCleared() {
        appScope.launch { settings.setSourceSetupSeen() }
    }
}

/**
 * What it takes before an episode plays: a compatible source, which the user finds and adds. It names none, and says
 * so. Opened by a first launch, and from wherever a source is missing.
 */
@Composable
fun SourceSetupScreen(
    onDone: () -> Unit,
    onRestoreBackup: () -> Unit,
    vm: AddonsViewModel = hiltViewModel(),
    @Suppress("UNUSED_PARAMETER") seen: SourceSetupViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var url by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Set up streams", onDone)
        val scroll = rememberScrollState()
        BarLine(scroll.canScrollBackward)
        Column(
            Modifier.fillMaxSize().imePadding().verticalScroll(scroll).navigationBarsPadding()
                .padding(horizontal = readableInset()).padding(bottom = 24.dp),
        ) {
            // Not before the stored sources arrive: it would say the wrong thing for a moment.
            if (state.loaded) StatusCard(state.ready)
            SectionCard("What you need") {
                SettingRow(
                    "A compatible source",
                    "A Stremio addon that gives streams for anime. You have to find one yourself: Nagare doesn't include or recommend any.",
                    leading = { Step(1) },
                )
                SettingRow("Its link", "The addon's own page has it, often behind Install or Share. It ends in /manifest.json.", leading = { Step(2) })
                CardNote("You're responsible for the sources you add. Make sure you're allowed to watch what they give you.")
            }
            SectionCard("Add your source") {
                CardNote("Paste the link. Nagare checks that it works before adding it.")
                AddSourceField(url, { url = it }, state, onAdd = { vm.add(url) { url = "" } })
                state.notice?.let { SourceNoticeText(it) }
                state.addons.forEach { addon ->
                    SettingRow(
                        addon.name,
                        when {
                            !addon.enabled -> "Switched off in Settings → Streams"
                            addon.providesAnime -> "Gives streams"
                            addon.providesStreams -> "Not compatible with anime in Nagare"
                            else -> "Subtitles only"
                        },
                    )
                }
            }
            SectionCard("Used Nagare before?") {
                CardNote("Import the list saved with \"Save my sources\", or restore a full backup with your library and settings.")
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    ImportSourcesButton(vm, enabled = !state.adding)
                    OutlinedButton(onClick = onRestoreBackup, enabled = !state.adding) { Text("Restore a full backup") }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (state.ready) {
                    Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Start watching") }
                } else {
                    OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Skip for now") }
                    CardNote("You can still browse and keep your list, but no episode plays. Add a source any time in Settings → Streams.")
                }
            }
        }
    }
}

/** Whether episodes can play, first on the page and in colour: skipping past it shouldn't come as a surprise later. */
@Composable
private fun StatusCard(ready: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (ready) colors.secondaryContainer else colors.primaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (ready) Icons.Filled.CheckCircle else Icons.Outlined.Layers, null, Modifier.padding(end = 16.dp))
            Column {
                Text(if (ready) "You have a source" else "Nothing plays without a source", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (ready) "Nagare asks it for streams when you play an episode. You can add more, here or in Settings → Streams."
                    else "Nagare is a player and comes without any streams. To watch episodes, you need to add at least one compatible source.",
                    Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun Step(n: Int) = Text("$n", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)

/** The field for an addon's link, with what's wrong with it, and its button. */
@Composable
internal fun AddSourceField(url: String, onUrl: (String) -> Unit, state: AddonsState, onAdd: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = url,
            onValueChange = onUrl,
            label = { Text("Addon URL") },
            singleLine = true,
            isError = state.error != null,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onAdd() }),
            modifier = Modifier.weight(1f),
        )
        Box(Modifier.padding(start = 12.dp)) {
            if (state.adding) CircularProgressIndicator()
            else Button(onClick = onAdd, enabled = url.isNotBlank()) { Text("Add") }
        }
    }
    // Under both, not as the field's supporting text: beside the button that's a narrow column of short lines.
    state.error?.let { SourceNoticeText(SourceNotice(it, problem = true)) }
}

/** How adding or importing went, read out by screen readers when it appears. */
@Composable
internal fun SourceNoticeText(notice: SourceNotice) {
    Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        CardNote(notice.text, if (notice.problem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
internal fun ImportSourcesButton(vm: AddonsViewModel, enabled: Boolean) {
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::import) }
    // Any type: file managers often don't know .json, and a wrong file is told apart when it's read.
    OutlinedButton(onClick = { open.launch(arrayOf("*/*")) }, enabled = enabled) { Text("Import my sources") }
}
