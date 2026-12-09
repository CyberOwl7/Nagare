package io.github.cyberowl7.nagare.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Touching and holding [content], a button that shows only an icon, pops up [label] (what the button does) for a
 * moment; a tap still just presses it. [enabled] false shows nothing, for a button that shows its name already.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Hint(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
        modifier = modifier,
        enableUserInput = enabled,
        content = content,
    )
}

/** An [IconButton] showing [icon] that names itself [label], both to screen readers and, held, in a [Hint]. */
@Composable
fun HintIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color = LocalContentColor.current,
) {
    Hint(label) { IconButton(onClick = onClick, enabled = enabled) { Icon(icon, label, tint = tint) } }
}
