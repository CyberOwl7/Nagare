package io.github.cyberowl7.nagare.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.cyberowl7.nagare.ui.components.PlainSlider
import io.github.cyberowl7.nagare.ui.components.QuietText
import io.github.cyberowl7.nagare.ui.components.SlideAlertDialog
import io.github.cyberowl7.nagare.ui.components.formatBytes
import java.util.Locale

/** A line of a [SectionCard]: a setting's name, its value or what it does ([detail]), and what changes it ([trailing]). */
@Composable
internal fun SettingRow(
    label: String,
    detail: String?,
    modifier: Modifier = Modifier,
    detailColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) Row(Modifier.padding(end = 16.dp)) { leading() }
        Column(Modifier.weight(1f)) {
            Text(label)
            if (detail != null) QuietText(detail, color = detailColor)
        }
        if (trailing != null) Row(Modifier.padding(start = 12.dp)) { trailing() }
    }
}

/** What a [SectionCard] or some of its rows are about, in small print. */
@Composable
internal fun CardNote(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    QuietText(text, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = color)
}

/** A row that opens another page. */
@Composable
internal fun LinkRow(label: String, hint: String, onClick: () -> Unit, hintColor: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    SettingRow(label, hint, Modifier.clickable(onClick = onClick), hintColor) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun SwitchRow(label: String, checked: Boolean, hint: String? = null, onChange: (Boolean) -> Unit) {
    // The whole row is the switch, to a finger and to a screen reader.
    SettingRow(label, hint, Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange)) {
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** What a choice is set to; tapping it lists the others. */
@Composable
internal fun <T> ChoiceRow(label: String, options: List<T>, selected: T, name: (T) -> String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SettingRow(label, name(selected), Modifier.clickable { open = true })
    if (!open) return
    ChoiceDialog(label, onDismiss = { open = false }) {
        options.forEach { option ->
            OptionRow(name(option), option == selected) {
                open = false
                onSelect(option)
            }
        }
    }
}

/** Several of a few options, ticked in a list. */
@Composable
internal fun <T> MultiChoiceRow(label: String, options: List<T>, selected: Set<T>, name: (T) -> String, onChange: (Set<T>) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SettingRow(label, options.filter { it in selected }.joinToString(", ") { name(it) }.ifEmpty { "None" }, Modifier.clickable { open = true })
    if (!open) return
    ChoiceDialog(label, onDismiss = { open = false }, close = "Done") {
        options.forEach { o ->
            val on = o in selected
            Row(
                Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { onChange(if (on) selected - o else selected + o) }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = on, onCheckedChange = null)
                OptionText(name(o))
            }
        }
    }
}

/** A value, mostly a number: a few usual ones to pick from, or any other under
 * [customLabel]. [hint] goes with the list. */
@Composable
internal fun <T> PresetRow(
    label: String,
    presets: List<T>,
    value: T,
    format: (T) -> String,
    customUnit: String?,
    toCustom: (T) -> String,
    fromCustom: (String) -> T?,
    hint: String? = null,
    customLabel: String = "Custom",
    keyboard: KeyboardType = KeyboardType.Decimal,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    SettingRow(label, format(value), Modifier.clickable { open = true })
    if (!open) return
    var custom by remember { mutableStateOf(value !in presets) }
    var text by remember { mutableStateOf(toCustom(value)) }
    val parsed = fromCustom(text)
    ChoiceDialog(
        label,
        onDismiss = { open = false },
        hint = hint,
        confirm = {
            if (custom) TextButton(enabled = parsed != null, onClick = { open = false; parsed?.let(onSelect) }) { Text("Set") }
        },
    ) {
        presets.forEach { p ->
            OptionRow(format(p), !custom && p == value) {
                open = false
                onSelect(p)
            }
        }
        OptionRow(customLabel, custom) { custom = true }
        if (custom) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                suffix = customUnit?.let { { Text(it) } },
                isError = text.isNotBlank() && parsed == null,
                keyboardOptions = KeyboardOptions(keyboardType = keyboard),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
    }
}

/** A language by its name; stored as the code players use ("ja", "pt-BR"). */
@Composable
internal fun LanguageRow(label: String, code: String, onSelect: (String) -> Unit) = PresetRow(
    label,
    LANGUAGES,
    code,
    format = ::languageName,
    customUnit = null,
    toCustom = { it },
    fromCustom = { text -> text.trim().takeIf { LANGUAGE_CODE.matches(it) } },
    customLabel = "Another, by its code (like \"nl\")",
    keyboard = KeyboardType.Ascii,
    onSelect = onSelect,
)

internal fun languageName(code: String): String =
    if (code.isBlank()) "No preference" else Locale.forLanguageTag(code).getDisplayName(Locale.ENGLISH).ifBlank { code }

private val LANGUAGES = listOf("", "ja", "en", "ar", "zh", "fr", "de", "id", "it", "ko", "pl", "pt", "ru", "es", "tr", "vi")
private val LANGUAGE_CODE = Regex("[A-Za-z]{2,3}([-_][A-Za-z0-9]{2,8})*")

/** The dialog behind a choice: its options in a list that scrolls when it's longer than the screen. */
@Composable
private fun ChoiceDialog(
    title: String,
    onDismiss: () -> Unit,
    hint: String? = null,
    close: String = "Cancel",
    confirm: @Composable () -> Unit = {},
    options: @Composable ColumnScope.() -> Unit,
) {
    SlideAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (hint != null) QuietText(hint, Modifier.padding(bottom = 8.dp))
                options()
            }
        },
        confirmButton = confirm,
        dismissButton = { TextButton(onClick = onDismiss) { Text(close) } },
    )
}

@Composable
private fun OptionRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        OptionText(text)
    }
}

@Composable
private fun OptionText(text: String) {
    Text(text, Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
}

/** A value on a scale, shown as it's dragged ([format]). */
@Composable
internal fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    format: (Float) -> String,
    hint: String? = null,
    onChange: (Float) -> Unit,
) {
    // Moves freely while dragged; the setting is written once, when the drag ends.
    val slider = remember(value, steps, range) { SliderState(value, steps, range) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row {
            Text(label, Modifier.weight(1f).padding(end = 12.dp))
            Text(format(slider.value), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (hint != null) QuietText(hint)
        PlainSlider(slider) { onChange(slider.value) }
    }
}

/** A setting that's typed: what it is now ([shown]; [empty] without any), and tapping it opens the field. */
@Composable
internal fun TextSetting(
    label: String,
    value: String,
    hint: String? = null,
    empty: String = "Not set",
    shown: (String) -> String = { it },
    onSave: (String) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    SettingRow(label, if (value.isBlank()) empty else shown(value), Modifier.clickable { open = true })
    if (!open) return
    var text by rememberSaveable(value) { mutableStateOf(value) } // kept over a rotation
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    SlideAlertDialog(
        onDismissRequest = { open = false },
        title = { Text(label) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                supportingText = hint?.let { { Text(it) } },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = { open = false; onSave(text) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
    )
}

/** What something takes on disk, with a button to delete it. */
@Composable
internal fun SizeRow(label: String, bytes: Long, onClear: () -> Unit) {
    SettingRow(label, formatBytes(bytes)) { OutlinedButton(onClick = onClear) { Text("Clear") } }
}
