package io.github.cyberowl7.nagare.ui.settings

import io.github.cyberowl7.nagare.ui.components.SearchField
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 0.dp),
    )
}

/** A section's name, above its card or its rows. */
@Composable
internal fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 32.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

/** A section of a settings page: its name, and its rows together on one card. */
@Composable
internal fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Section(title)
        Surface(
            color = colors.surfaceContainer,
            shape = MaterialTheme.shapes.large,
            // E-ink's cards are the page's own black or white: a line shows where they end.
            border = if (colors.surfaceContainer == colors.background) BorderStroke(1.dp, colors.outlineVariant) else null,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        ) {
            Column(Modifier.padding(vertical = 8.dp), content = content)
        }
    }
}

/** The line under a page's top bar while something is scrolled beneath it; its space is always there. */
@Composable
internal fun BarLine(scrolled: Boolean) {
    HorizontalDivider(color = if (scrolled) MaterialTheme.colorScheme.outlineVariant else Color.Transparent)
}

/** A row that opens another page. */
@Composable
internal fun LinkRow(label: String, hint: String, onClick: () -> Unit, hintColor: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = hintColor)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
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
        SearchField(query, onQuery, "Search settings", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(focus))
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
