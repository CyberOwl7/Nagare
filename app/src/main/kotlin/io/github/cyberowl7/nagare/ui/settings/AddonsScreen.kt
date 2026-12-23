package io.github.cyberowl7.nagare.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cyberowl7.nagare.core.model.Addon
import io.github.cyberowl7.nagare.ui.components.HintIconButton
import io.github.cyberowl7.nagare.ui.components.ScreenBar
import io.github.cyberowl7.nagare.ui.components.SlideAlertDialog
import io.github.cyberowl7.nagare.ui.components.readableInset
import java.time.LocalDate

/** Settings → Stream sources: the addons Nagare asks for streams, best first, and adding one by its URL. */
@Composable
fun AddonsScreen(onBack: () -> Unit, vm: AddonsViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var url by rememberSaveable { mutableStateOf(vm.initialUrl) } // a pasted URL survives rotation
    var removing by remember { mutableStateOf<Addon?>(null) }
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Stream sources", onBack) { HintIconButton(Icons.Filled.Refresh, "Refresh manifests", { vm.refresh() }) }
        val scroll = rememberScrollState()
        BarLine(scroll.canScrollBackward)
        Column(Modifier.fillMaxSize().verticalScroll(scroll).navigationBarsPadding().padding(horizontal = readableInset()).padding(bottom = 24.dp)) {
            SectionCard("Add a source") {
                CardNote(
                    "Episodes only play through Stremio-compatible addons, and Nagare comes with none: find one that has " +
                        "anime, then paste its manifest URL (…/manifest.json). Configured URLs, e.g. with debrid settings, work as they are.",
                )
                AddSourceField(url, { url = it }, state, onAdd = { vm.add(url) { url = "" } })
                state.notice?.let { SourceNoticeText(it) }
            }
            if (state.addons.isNotEmpty()) SectionCard("Your sources") {
                if (state.addons.size > 1) CardNote("The higher one goes first when streams are equally good.")
                state.addons.forEachIndexed { i, addon ->
                    key(addon.transportUrl) {
                        if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        AddonRows(
                            addon,
                            canMoveUp = i > 0,
                            canMoveDown = i < state.addons.lastIndex,
                            onMove = { vm.move(addon, it) },
                            onEnabled = { vm.setEnabled(addon, it) },
                            onRemove = { removing = addon },
                        )
                    }
                }
            }
            SectionCard("Move your sources") {
                CardNote("Save the list to a file, and import it on another phone or after a reinstall. Links can have your debrid key in them, so keep the file to yourself.")
                FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.addons.isNotEmpty()) {
                        val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let(vm::export) }
                        OutlinedButton(onClick = { save.launch("nagare-sources-${LocalDate.now()}.json") }, enabled = !state.adding) { Text("Save my sources") }
                    }
                    ImportSourcesButton(vm, enabled = !state.adding)
                }
            }
        }
    }
    removing?.let { addon ->
        SlideAlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${addon.name}?") },
            text = { Text("To add it again you need its URL, with any settings made on its page.") },
            confirmButton = { TextButton(onClick = { removing = null; vm.remove(addon) }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

/** An addon: what it is and whether it's asked for streams, with its place in the order and its removal under that. */
@Composable
private fun AddonRows(
    addon: Addon,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: (Int) -> Unit,
    onEnabled: (Boolean) -> Unit,
    onRemove: () -> Unit,
) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    SwitchRow(
        addon.name,
        addon.enabled,
        hint = listOfNotNull(addon.version.takeIf { it.isNotBlank() }?.let { "v$it" }, addon.description?.takeIf { it.isNotBlank() }).joinToString(" · ").ifEmpty { null },
        onChange = onEnabled,
    )
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 4.dp)) {
        if (canMoveUp || canMoveDown) {
            HintIconButton(Icons.Filled.KeyboardArrowUp, "Move up", { onMove(-1) }, enabled = canMoveUp)
            HintIconButton(Icons.Filled.KeyboardArrowDown, "Move down", { onMove(1) }, enabled = canMoveDown)
        }
        Spacer(Modifier.weight(1f))
        HintIconButton(Icons.Outlined.Delete, "Remove", onRemove, tint = quiet)
    }
}
