package io.github.cyberowl7.nagare.ui.settings

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.cyberowl7.nagare.core.data.ColourTheme
import io.github.cyberowl7.nagare.core.data.Hemisphere
import io.github.cyberowl7.nagare.ui.components.EvenGrid
import io.github.cyberowl7.nagare.ui.components.MessageBox
import io.github.cyberowl7.nagare.ui.components.QuietText
import io.github.cyberowl7.nagare.ui.components.SearchField
import io.github.cyberowl7.nagare.ui.components.readableInset
import io.github.cyberowl7.nagare.ui.theme.swatchOf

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

/** Around a settings page's sections: room for the navigation bar below, and on a tablet no wider than reads well. */
@Composable
internal fun settingsPadding(): PaddingValues {
    val side = readableInset()
    return PaddingValues(start = side, end = side, bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
}

/** The line under a page's top bar while something is scrolled beneath it; its space is always there. */
@Composable
internal fun BarLine(scrolled: Boolean) {
    HorizontalDivider(color = if (scrolled) MaterialTheme.colorScheme.outlineVariant else Color.Transparent)
}

/** The colour themes as swatches, the chosen one ticked; Material You only where Android has it (12+). */
@Composable
internal fun ColourPicker(selected: ColourTheme, hemisphere: Hemisphere, dark: Boolean, onSelect: (ColourTheme) -> Unit) {
    val options = ColourTheme.entries.filter { it != ColourTheme.DYNAMIC || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text("Colours", Modifier.padding(horizontal = 16.dp))
        QuietText(colourLabel(selected), Modifier.padding(horizontal = 16.dp))
        BoxWithConstraints(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp)) {
            EvenGrid(options.size, columns = (maxWidth / SWATCH_CELL).toInt().coerceAtLeast(1), gap = 0.dp) { i ->
                Swatch(options[i], options[i] == selected, hemisphere, dark) { onSelect(options[i]) }
            }
        }
    }
}

/** One of the [ColourPicker]'s colours: a dot that's pressed anywhere in its cell. */
@Composable
private fun Swatch(colour: ColourTheme, chosen: Boolean, hemisphere: Hemisphere, dark: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val fill = remember(colour, hemisphere, dark) { swatchOf(colour, hemisphere, dark, context) }
    // Seasonal takes turns: a slice of each, or it would look the same as the season it is now.
    val slices = remember(colour, hemisphere, dark) {
        if (colour == ColourTheme.SEASONAL) ColourTheme.SEASONS.map { swatchOf(it, hemisphere, dark, context) } else null
    }
    val ring = if (chosen) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant
    Box(
        Modifier.fillMaxWidth().height(SWATCH_CELL).clip(CircleShape)
            .selectable(chosen, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = colourLabel(colour) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape)
                .drawBehind {
                    drawRect(fill)
                    slices?.forEachIndexed { i, c -> drawArc(c, startAngle = -90f + 90f * i, sweepAngle = 90f, useCenter = true) }
                }
                .border(if (chosen) 3.dp else 1.dp, ring, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (chosen) Icon(Icons.Filled.Check, null, tint = if (fill.luminance() > 0.5f) Color.Black else Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

private val SWATCH_CELL = 43.dp

internal fun colourLabel(c: ColourTheme): String = when (c) {
    ColourTheme.NAGARE -> "Nagare (sakura)"
    ColourTheme.DYNAMIC -> "Material You (wallpaper)"
    ColourTheme.SEASONAL -> "Seasonal"
    ColourTheme.EINK -> "E-ink"
    else -> c.name.lowercase().replaceFirstChar(Char::uppercase)
}

/** The search field and what matches; tapping a match opens its page there. */
@Composable
internal fun SettingsSearchResults(query: String, onQuery: (String) -> Unit, onOpen: (SettingsSearch.Hit) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize()) {
        SearchField(query, onQuery, "Search settings", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(focus))
        val hits = remember(query) { SettingsSearch.find(query) }
        when {
            query.isBlank() -> MessageBox("Type part of a setting's name, like \"theme\", \"subtitles\" or \"cache\"", icon = Icons.Filled.Search)
            hits.isEmpty() -> MessageBox("No setting matches \"${query.trim()}\"", icon = Icons.Filled.SearchOff)
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = settingsPadding()) {
                items(hits, key = { "${it.page}/${it.section.key}/${it.label}" }) { hit ->
                    LinkRow(hit.label, listOf(hit.page.title, hit.section.title).distinct().joinToString(" › "), { onOpen(hit) })
                }
            }
        }
    }
}
