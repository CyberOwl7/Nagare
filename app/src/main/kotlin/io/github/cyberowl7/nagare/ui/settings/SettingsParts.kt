package io.github.cyberowl7.nagare.ui.settings

import io.github.cyberowl7.nagare.ui.components.Hint
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.cyberowl7.nagare.core.data.ColourTheme
import io.github.cyberowl7.nagare.core.data.Hemisphere
import io.github.cyberowl7.nagare.ui.components.MessageBox
import io.github.cyberowl7.nagare.ui.theme.swatchOf

/** A group's heading on the Settings page ("Look & feel", "Watching", …), above its sections. */
@Composable
internal fun GroupHeading(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 4.dp),
    )
}

/** The colour themes as swatches, the chosen one ticked; Material You only where Android has it (12+). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColourPicker(selected: ColourTheme, hemisphere: Hemisphere, dark: Boolean, onSelect: (ColourTheme) -> Unit) {
    val context = LocalContext.current
    val options = ColourTheme.entries.filter { it != ColourTheme.DYNAMIC || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text("Colours")
        Text(colourLabel(selected), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(
            Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            options.forEach { c ->
                val swatch = remember(c, hemisphere, dark) { swatchOf(c, hemisphere, dark, context) }
                val chosen = c == selected
                Box(
                    Modifier.size(40.dp).clip(CircleShape)
                        .background(swatch, CircleShape)
                        .border(if (chosen) 3.dp else 1.dp, if (chosen) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        .clickable(onClickLabel = colourLabel(c)) { onSelect(c) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (chosen) Icon(Icons.Filled.Check, colourLabel(c), tint = if (swatch.luminance() > 0.5f) Color.Black else Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

internal fun colourLabel(c: ColourTheme): String = when (c) {
    ColourTheme.NAGARE -> "Nagare (sakura)"
    ColourTheme.DYNAMIC -> "Material You (wallpaper)"
    ColourTheme.SEASONAL -> "Seasonal"
    ColourTheme.EINK -> "E-ink"
    else -> c.name.lowercase().replaceFirstChar(Char::uppercase)
}

/** The search field and what matches; tapping a match goes to its section. */
@Composable
internal fun SettingsSearchResults(query: String, onQuery: (String) -> Unit, onOpen: (SettingsSection) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize()) {
        TextField(
            value = query,
            onValueChange = onQuery,
            placeholder = { Text("Search settings") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) Hint("Clear") { IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, contentDescription = "Clear") } }
            },
            singleLine = true,
            shape = CircleShape,
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(focus),
        )
        val hits = remember(query) { SettingsSearch.find(query) }
        when {
            query.isBlank() -> MessageBox("Type part of a setting's name: \"theme\", \"subtitles\", \"cache\"…")
            hits.isEmpty() -> MessageBox("No setting matches \"${query.trim()}\"")
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
                items(hits, key = { "${it.section.key}/${it.label}" }) { hit ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(hit.section) }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(hit.label)
                            Text(
                                groupOf(hit.section) + " › " + hit.section.title,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    }
                }
            }
        }
    }
}

private fun groupOf(section: SettingsSection): String = SETTINGS_LAYOUT.first { section in it.sections }.title
