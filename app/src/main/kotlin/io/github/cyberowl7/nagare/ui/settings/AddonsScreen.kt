package io.github.cyberowl7.nagare.ui.settings

import io.github.cyberowl7.nagare.ui.components.Hint
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddonsScreen(onBack: () -> Unit, vm: AddonsViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var url by rememberSaveable { mutableStateOf(vm.initialUrl) } // a pasted URL survives rotation
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Stream sources") },
            navigationIcon = { Hint("Back") { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } } },
            actions = { Hint("Refresh manifests") { IconButton(onClick = { vm.refresh() }) { Icon(Icons.Filled.Refresh, "Refresh manifests") } } },
        )
        Text(
            "Nagare queries Stremio-compatible addons for streams. Paste an addon's manifest URL " +
                "(…/manifest.json). Configured addon URLs, e.g. with debrid settings, work as they are. " +
                "Addons higher in the list win ties.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("Addon URL") },
                singleLine = true,
                isError = state.error != null,
                supportingText = state.error?.let { { Text(it) } },
                modifier = Modifier.weight(1f),
            )
            if (state.adding) {
                CircularProgressIndicator(Modifier.padding(start = 12.dp))
            } else {
                Button(onClick = { vm.add(url) { url = "" } }, modifier = Modifier.padding(start = 12.dp)) { Text("Add") }
            }
        }
        LazyColumn {
            itemsIndexed(state.addons, key = { _, a -> a.transportUrl }) { i, addon ->
                ListItem(
                    supportingContent = {
                        Text(
                            listOfNotNull(addon.version.takeIf { it.isNotBlank() }?.let { "v$it" }, addon.description).joinToString(" · "),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Hint("Move up") { IconButton(onClick = { vm.move(addon, -1) }, enabled = i > 0) { Icon(Icons.Filled.KeyboardArrowUp, "Move up") } }
                            Hint("Move down") {
                                IconButton(onClick = { vm.move(addon, 1) }, enabled = i < state.addons.lastIndex) {
                                    Icon(Icons.Filled.KeyboardArrowDown, "Move down")
                                }
                            }
                            Switch(checked = addon.enabled, onCheckedChange = { vm.setEnabled(addon, it) })
                            Hint("Remove") { IconButton(onClick = { vm.remove(addon) }) { Icon(Icons.Filled.Delete, "Remove") } }
                        }
                    },
                ) { Text(addon.name) }
            }
        }
    }
}
