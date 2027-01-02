package io.github.cyberowl7.nagare.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.cyberowl7.nagare.core.data.PlayerGestures
import io.github.cyberowl7.nagare.core.data.SkipMode
import io.github.cyberowl7.nagare.core.data.SubtitleEdge
import io.github.cyberowl7.nagare.core.data.SubtitleStyle
import io.github.cyberowl7.nagare.core.data.VideoFit
import io.github.cyberowl7.nagare.core.model.Chapter
import io.github.cyberowl7.nagare.core.model.Chapters
import io.github.cyberowl7.nagare.core.model.Stream
import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.core.model.SubtitleLink
import io.github.cyberowl7.nagare.core.model.UsualOpening
import io.github.cyberowl7.nagare.core.data.repo.Translation
import io.github.cyberowl7.nagare.ui.components.DismissBack
import io.github.cyberowl7.nagare.ui.components.EvenGrid
import io.github.cyberowl7.nagare.ui.components.HintIconButton
import io.github.cyberowl7.nagare.ui.components.PlainSlider
import io.github.cyberowl7.nagare.ui.components.QuietText
import io.github.cyberowl7.nagare.ui.components.WatchProgress
import io.github.cyberowl7.nagare.ui.components.dismissDrag
import io.github.cyberowl7.nagare.ui.components.formatBytes
import io.github.cyberowl7.nagare.ui.components.rememberDismissDrag
import io.github.cyberowl7.nagare.ui.home.Motion
import kotlin.math.roundToInt

/**
 * A panel over the video: on the right in landscape (the video stays visible), from the bottom on narrow or
 * portrait screens. Never taller or wider than the screen; its content scrolls.
 */
@Composable
fun SidePanel(
    visible: Boolean,
    title: String,
    onDismiss: () -> Unit,
    onBack: (() -> Unit)? = null,
    /** The item to open at, once it's known. */
    openAt: Int? = null,
    content: LazyListScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = maxWidth > maxHeight && maxWidth >= 480.dp
        // Swiped towards its edge, or a back gesture, moves the panel with the finger; it then leaves the way it came.
        val drag = rememberDismissDrag(if (side) Orientation.Horizontal else Orientation.Vertical) { onDismiss(); true }
        LaunchedEffect(visible) { if (visible) drag.reset() }
        // On a sub-page Back goes up a level instead.
        BackHandler(enabled = visible && onBack != null) { onBack?.invoke() }
        DismissBack(drag, enabled = visible && onBack == null)
        AnimatedVisibility(visible, enter = QuickShow, exit = QuickHide) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            )
        }
        val panelWidth = if (side) (maxWidth * 0.45f).coerceIn(300.dp, 440.dp) else maxWidth
        AnimatedVisibility(
            visible,
            modifier = Modifier.align(if (side) Alignment.CenterEnd else Alignment.BottomCenter),
            // Slides only, no fading: the panel is whole until it's gone.
            enter = if (side) slideInHorizontally(Motion.slide()) { it } else slideInVertically(Motion.slide()) { it },
            exit = if (side) slideOutHorizontally(Motion.slide()) { it } else slideOutVertically(Motion.slide()) { it },
        ) {
            Surface(
                color = Color(0xF21B1B1F),
                contentColor = Color.White,
                shape = if (side) RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp) else RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                modifier = Modifier
                    .graphicsLayer { if (side) translationX = drag.offset else translationY = drag.offset }
                    .dismissDrag(drag)
                    .width(panelWidth)
                    .then(if (side) Modifier.fillMaxHeight() else Modifier.heightIn(max = maxHeight * 0.8f))
                    // Swallow taps so they don't reach the scrim.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            ) {
                Column(if (side) Modifier.safeDrawingPadding().padding(end = 8.dp) else Modifier.navigationBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (onBack != null) HintIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
                        Text(
                            title,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f).padding(start = if (onBack == null) 12.dp else 0.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        HintIconButton(Icons.Filled.Close, "Close", onDismiss)
                    }
                    // Each panel starts at its own top, not where the one before was scrolled to.
                    val list = key(title) { rememberLazyListState() }
                    // With the item before it in view, to show that there is one.
                    LaunchedEffect(list, openAt) { if (openAt != null) list.scrollToItem((openAt - 1).coerceAtLeast(0)) }
                    LazyColumn(state = list, contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 24.dp), content = content)
                }
            }
        }
    }
}

private fun LazyListScope.divider(key: String) = item(key = key) {
    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Color.White.copy(alpha = 0.1f))
}

private fun LazyListScope.header(text: String) = item(key = "h-$text") {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = Color.White.copy(alpha = 0.7f),
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun OptionRow(title: String, detail: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            if (selected) Icon(Icons.Filled.Check, "Selected", tint = MaterialTheme.colorScheme.primary)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = if (selected) FontWeight.SemiBold else null, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.6f), maxLines = 2)
        }
    }
}

@Composable
private fun NavRow(
    title: String,
    detail: String?,
    /** In a list of [OptionRow]s: under their titles, past the room for the tick. */
    indented: Boolean = true,
    onClick: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = if (indented) 36.dp else 0.dp, end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) QuietText(detail, color = Dim)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
    }
}

/** Every player action, for those the top bar has no room for: tiles, so that all of them show without scrolling. */
fun LazyListScope.morePanel(menu: List<PlayerMenuAction>) {
    item(key = "tiles") {
        val columns = if (LocalDensity.current.fontScale > 1.2f) 2 else 3
        EvenGrid(menu.size, columns, Modifier.padding(horizontal = 8.dp), gap = 8.dp) { i ->
            val a = menu[i]
            Column(
                Modifier.fillMaxWidth().heightIn(min = 92.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.06f))
                    .clickable(role = Role.Button, onClick = a.run).padding(horizontal = 8.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(a.icon, null)
                Text(
                    a.label,
                    Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    // Every tile as tall as the ones with a long name.
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Audio, subtitle (and, when there are several, video) tracks. */
fun LazyListScope.tracksPanel(
    chrome: PlayerChrome,
    onSelect: (TrackOption) -> Unit,
    onSubtitlesOff: () -> Unit,
    onStyle: () -> Unit,
    onSubtitleDelay: (Long) -> Unit,
    onLoadFile: () -> Unit,
    onFindOnline: () -> Unit,
    onPickOnline: (SubtitleLink) -> Unit,
    onFindTranslation: () -> Unit,
    onPickTranslation: (Translation) -> Unit,
) {
    header("Audio")
    if (chrome.audio.isEmpty()) item { Text("No audio tracks", Modifier.padding(16.dp), color = Color.White.copy(alpha = 0.6f)) }
    items(chrome.audio, key = { "a-${it.index}-${it.title}-${it.group.hashCode()}" }) { t ->
        OptionRow(t.title, t.detail, t.selected) { onSelect(t) }
    }
    header("Subtitles")
    item(key = "sub-off") { OptionRow("Off", null, chrome.subtitlesOff || chrome.subtitles.none { it.selected }) { onSubtitlesOff() } }
    items(chrome.subtitles, key = { "s-${it.index}-${it.title}-${it.group.hashCode()}" }) { t ->
        OptionRow(t.title, t.detail, t.selected && !chrome.subtitlesOff) { onSelect(t) }
    }
    val translations = chrome.translations
    item(key = "sub-faithful") {
        NavRow(
            if (chrome.findingTranslation) "Looking for a translation…" else "Find a more faithful translation",
            when {
                chrome.findingTranslation -> "Reading other releases' subtitles; this can take up to a minute"
                translations == null -> "English subtitles that keep to the Japanese (honorifics and all) instead of rewriting it"
                translations.isEmpty() -> chrome.noTranslation ?: "No other fan translation found for this episode"
                else -> listOfNotNull(chrome.noTranslation, "Other fan translations of this episode, to try:").joinToString(". ")
            },
        ) { if (!chrome.findingTranslation) onFindTranslation() }
    }
    translations?.let { list ->
        itemsIndexed(list, key = { i, _ -> "st-$i" }) { _, t ->
            OptionRow(t.name, if (t.timed) "Fan translation" else "Fan translation · timing not checked", false) { onPickTranslation(t) }
        }
    }
    item(key = "sub-file") { NavRow("Load from a file…", "An .ass, .ssa, .srt or .vtt file on this phone, for this episode", onClick = onLoadFile) }
    val online = chrome.onlineSubtitles
    item(key = "sub-online") {
        NavRow(
            if (chrome.findingSubtitles) "Finding subtitles…" else "Find subtitles online",
            when {
                online == null -> "From your addons, e.g. OpenSubtitles (add it in Settings → Streams)"
                online.isEmpty() -> "None found for this episode"
                else -> "${online.size} found"
            },
        ) { if (!chrome.findingSubtitles) onFindOnline() }
    }
    online?.take(MAX_ONLINE_SUBTITLES)?.let { links ->
        items(links, key = { "so-${it.url}" }) { link ->
            OptionRow(subtitleLanguage(link.lang), link.addonName, false) { onPickOnline(link) }
        }
    }
    item(key = "sub-delay") { SubtitleDelayRow(chrome.subtitleDelayMs, chrome.subtitleDelayRemembered, onSubtitleDelay) }
    item(key = "sub-style") { NavRow("Subtitle style", "Size, colour, background, position", onClick = onStyle) }
    if (chrome.video.size > 1) {
        header("Video")
        items(chrome.video, key = { "v-${it.index}-${it.title}-${it.group.hashCode()}" }) { t ->
            OptionRow(t.detail.ifEmpty { t.title }, null, t.selected) { onSelect(t) }
        }
    }
}

/** Online subtitles listed at most; the rest are seldom wanted (an addon can send hundreds). */
private const val MAX_ONLINE_SUBTITLES = 40

/** "English" for "eng" or "en", named as the episode's own tracks are; "Unknown language" when the addon gave none. */
internal fun subtitleLanguage(code: String): String = PlayerTracks.languageName(code) ?: "Unknown language"

/** "+1.2 s", "−0.3 s", "0 s": a subtitle delay as shown. */
internal fun formatSubtitleDelay(ms: Long): String {
    if (ms == 0L) return "0 s"
    val sign = if (ms > 0) "+" else "\u2212"
    val abs = kotlin.math.abs(ms)
    return "$sign${abs / 1000}.${(abs % 1000) / 100} s"
}

/** Subtitle delay: nudges of 0.1 s and 1 s either way, and a reset. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubtitleDelayRow(delayMs: Long, remembered: Boolean, onChange: (Long) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        ValueLine("Subtitle delay", formatSubtitleDelay(delayMs))
        QuietText(
            "Later if they come before the speech, earlier if after. " +
                if (remembered) "Remembered for this release of the show; other releases start at 0." else "Kept until you leave the player.",
            color = Dim,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(-1000L to "\u22121 s", -100L to "\u22120.1 s", 100L to "+0.1 s", 1000L to "+1 s").forEach { (step, label) ->
                TextButton(onClick = { onChange(delayMs + step) }) { Text(label) }
            }
            TextButton(onClick = { onChange(0) }, enabled = delayMs != 0L) { Text("Reset") }
        }
    }
}

/** What explains a control, on the panel's dark ground. */
private val Dim = Color.White.copy(alpha = 0.6f)

private val TextColors = listOf(
    "White" to 0xFFFFFFFF.toInt(),
    "Yellow" to 0xFFFFE14D.toInt(),
    "Cyan" to 0xFF7FE7FF.toInt(),
    "Green" to 0xFF8CF29A.toInt(),
    "Pink" to 0xFFFF9FD2.toInt(),
)
private val Backgrounds = listOf("None" to 0, "Shaded" to 0x99000000.toInt(), "Black" to 0xFF000000.toInt())

@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.subtitleStylePanel(style: SubtitleStyle, onChange: (SubtitleStyle) -> Unit) {
    item(key = "preview") { SubtitlePreview(style) }
    item(key = "size") {
        PanelSlider("Size", style.scale, 0.5f..2.5f, steps = 39) { onChange(style.copy(scale = it)) }
    }
    item(key = "position") {
        PanelSlider("Distance from bottom", style.bottomOffset, 0f..0.4f, steps = 39) { onChange(style.copy(bottomOffset = it)) }
    }
    header("Text colour")
    item(key = "colors") {
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextColors.forEach { (name, color) ->
                val selected = style.textColor == color
                Box(
                    Modifier.size(40.dp).background(Color(color), CircleShape)
                        .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.3f), CircleShape)
                        .clickable { onChange(style.copy(textColor = color)) },
                    contentAlignment = Alignment.Center,
                ) { if (selected) Icon(Icons.Filled.Check, name, tint = Color.Black) }
            }
        }
    }
    header("Background")
    item(key = "bg") { Chips(Backgrounds, Backgrounds.firstOrNull { it.second == style.backgroundColor }, { it.first }) { onChange(style.copy(backgroundColor = it.second)) } }
    header("Edges")
    item(key = "edge") {
        val names = mapOf(SubtitleEdge.NONE to "None", SubtitleEdge.OUTLINE to "Outline", SubtitleEdge.SHADOW to "Shadow")
        Chips(SubtitleEdge.entries, style.edge, names::getValue) { onChange(style.copy(edge = it)) }
    }
    item(key = "bold") { SwitchLine("Bold", style.bold) { onChange(style.copy(bold = it)) } }
    item(key = "reset") {
        TextButton(onClick = { onChange(SubtitleStyle()) }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Reset to default") }
    }
    item(key = "note") {
        QuietText(
            "Styled ASS/SSA subtitles keep their own fonts and colours; size and position apply to plain subtitles (SRT, WebVTT). " +
                "To restyle ASS too, set the subtitle renderer in Settings to Static (no animations).",
            Modifier.padding(16.dp),
            Dim,
        )
    }
}

@Composable
private fun SubtitlePreview(style: SubtitleStyle) {
    Box(
        Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 72.dp).background(Color(0xFF3A4A5A), RoundedCornerShape(12.dp)).padding(12.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val shadow = when (style.edge) {
            SubtitleEdge.NONE -> null
            SubtitleEdge.OUTLINE -> Shadow(Color.Black, blurRadius = 4f)
            SubtitleEdge.SHADOW -> Shadow(Color.Black, offset = Offset(3f, 3f), blurRadius = 3f)
        }
        Text(
            "The wind carries us onward.",
            style = TextStyle(
                color = Color(style.textColor),
                fontSize = (16 * style.scale).sp,
                fontWeight = if (style.bold) FontWeight.Bold else FontWeight.Normal,
                shadow = shadow,
                background = Color(style.backgroundColor),
            ),
            modifier = Modifier.padding(bottom = (style.bottomOffset * 60).dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(options: List<T>, selected: T?, name: (T) -> String, onSelect: (T) -> Unit) {
    ChipLines {
        options.forEach { o -> FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(name(o)) }) }
    }
}

@Composable
private fun SwitchLine(label: String, checked: Boolean, hint: String? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label)
            if (hint != null) QuietText(hint, color = Dim)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** What a control sets, and at the end of the line what it's set to. */
@Composable
private fun ValueLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        Text(value, color = Color.White.copy(alpha = 0.7f))
    }
}

/** Chips that wrap, their lines closer together than the 48 dp each would take. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipLines(content: @Composable FlowRowScope.() -> Unit) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp) {
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PanelSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, onChange: (Float) -> Unit) {
    // Moves freely while dragged, shown as it goes; the value is applied when the drag ends.
    val slider = remember(value, steps, range) { SliderState(value, steps, range) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        ValueLine(label, "${(slider.value * 100).roundToInt()}%")
        PlainSlider(slider) { onChange(slider.value) }
    }
}

val SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

/** Speed, how the video fills the screen, zoom, skipping, gestures. */
@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.playbackPanel(
    chrome: PlayerChrome,
    fit: VideoFit,
    skipMode: SkipMode,
    hasSources: Boolean,
    onSpeed: (Float) -> Unit,
    onFit: (VideoFit) -> Unit,
    onZoom: (Float) -> Unit,
    onSkipMode: (SkipMode) -> Unit,
    onGesturePage: () -> Unit,
    onSources: () -> Unit,
    night: Boolean,
    onBoost: (Int) -> Unit,
    onNight: (Boolean) -> Unit,
) {
    header("Speed")
    item(key = "speed") {
        Chips(SPEEDS, chrome.speed, ::speedLabel, onSpeed)
    }
    header("Sound")
    item(key = "boost") {
        Column {
            Text("Volume boost, for quiet releases", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 2.dp))
            Chips(AudioEffects.BOOST_LEVELS, AudioEffects.BOOST_LEVELS[chrome.boost], { it.label }) { onBoost(AudioEffects.BOOST_LEVELS.indexOf(it)) }
        }
    }
    if (AudioEffects.nightSupported) {
        item(key = "night") {
            SwitchLine("Night mode", night, hint = "Evens out loud scenes and quiet dialogue") { onNight(it) }
        }
    }
    header("Picture")
    item(key = "fit") {
        val names = mapOf(VideoFit.FIT to "Fit", VideoFit.CROP to "Fill screen", VideoFit.STRETCH to "Stretch")
        Chips(VideoFit.entries, fit, names::getValue, onFit)
    }
    item(key = "zoom") {
        PanelSlider("Zoom", chrome.zoom, 1f..4f, steps = 29, onChange = onZoom)
    }
    item(key = "zoom-presets") {
        ChipLines {
            listOf(1f, 1.25f, 1.5f, 2f, 3f).forEach { z ->
                FilterChip(selected = (chrome.zoom * 100).roundToInt() == (z * 100).roundToInt(), onClick = { onZoom(z) }, label = { Text("${(z * 100).roundToInt()}%") })
            }
        }
    }
    header("Openings and endings")
    item(key = "skip") {
        val names = mapOf(SkipMode.OFF to "Off", SkipMode.ASK to "Offer to skip", SkipMode.AUTO to "Skip automatically")
        Chips(SkipMode.entries, skipMode, names::getValue, onSkipMode)
    }
    item(key = "skip-note") {
        QuietText(
            "From the file's chapters (\"Opening\", \"Ending\"…), else from AniSkip's community times. " +
                "With neither, \"Skip opening\" shows with the controls in the first minutes and jumps ${formatClock(UsualOpening.SKIP_MS)} ahead.",
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            Dim,
        )
    }
    divider("div")
    item(key = "gesture-page") { NavRow("Gestures", "What each swipe, tap and hold does", indented = false, onGesturePage) }
    if (hasSources) item(key = "sources") { NavRow("Sources", "Switch to another release", indented = false, onSources) }
}

/** The sleep timer's choices, in minutes; 0 is the end of the episode. */
val SLEEP_MINUTES = listOf(15, 30, 45, 60, 90)

/** Off, the end of the episode, or a number of minutes; while one runs, how long is left. */
@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.sleepPanel(chrome: PlayerChrome, onSet: (SleepTimer) -> Unit, onMinutes: (Int) -> Unit) {
    item(key = "sleep-state") {
        val text = when (val t = chrome.sleep) {
            SleepTimer.Off -> "Pauses playback after a while, fading the sound out first."
            SleepTimer.EndOfEpisode -> "Pauses when this episode ends; the next one won't start."
            is SleepTimer.After -> "Pauses in ${formatClock(chrome.sleepLeftMs)} (${t.minutes} min timer)."
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
    item(key = "sleep-choices") {
        ChipLines {
            FilterChip(selected = chrome.sleep == SleepTimer.Off, onClick = { onSet(SleepTimer.Off) }, label = { Text("Off") })
            FilterChip(selected = chrome.sleep == SleepTimer.EndOfEpisode, onClick = { onSet(SleepTimer.EndOfEpisode) }, label = { Text("End of episode") })
            SLEEP_MINUTES.forEach { m ->
                FilterChip(selected = (chrome.sleep as? SleepTimer.After)?.minutes == m, onClick = { onMinutes(m) }, label = { Text("$m min") })
            }
        }
    }
}

/** Each gesture's action, as in Settings → Player gestures. */
fun LazyListScope.gesturesPanel(g: PlayerGestures, onChange: (PlayerGestures) -> Unit) {
    item(key = "swipes") { SwitchLine(GestureLabels.SWIPES, g.swipes) { onChange(g.copy(swipes = it)) } }
    GestureLabels.choices(g).forEach { choice(it, g, onChange) }
    divider("div-g")
    item(key = "middle") { SwitchLine(GestureLabels.MIDDLE_DOUBLE_TAP, g.middleDoubleTapPlays) { onChange(g.copy(middleDoubleTapPlays = it)) } }
    item(key = "pinch") { SwitchLine(GestureLabels.PINCH, g.pinchZoom) { onChange(g.copy(pinchZoom = it)) } }
}

private fun <T> LazyListScope.choice(c: GestureChoice<T>, g: PlayerGestures, onChange: (PlayerGestures) -> Unit) {
    header(c.title)
    item(key = c.title) {
        Chips(c.options, c.get(g), c.name) { onChange(c.set(g, it)) }
    }
}

fun LazyListScope.chaptersPanel(chapters: List<Chapter>, positionMs: Long, onSeek: (Long) -> Unit) {
    val current = Chapters.at(chapters, positionMs)
    itemsIndexed(chapters, key = { i, c -> "c-$i-${c.startMs}" }) { i, c ->
        val length = (c.endMs ?: c.startMs) - c.startMs
        OptionRow(
            c.title.ifBlank { "Chapter ${i + 1}" },
            formatClock(c.startMs) + if (length > 0) " · ${formatClock(length)}" else "",
            c == current,
        ) { onSeek(c.startMs) }
    }
}

/** The show's episodes, the one [playing] marked; tapping another plays it. */
fun LazyListScope.episodesPanel(episodes: List<EpisodeChoice>, playing: Int, onPick: (Int) -> Unit) {
    items(episodes, key = { it.number }) { e ->
        val current = e.number == playing
        Row(
            Modifier.fillMaxWidth().clickable { onPick(e.number) }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${e.number}",
                Modifier.widthIn(min = 32.dp),
                style = MaterialTheme.typography.titleSmall,
                color = if (current) MaterialTheme.colorScheme.primary else Dim,
            )
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(
                    e.title ?: "Episode ${e.number}",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (current) FontWeight.SemiBold else null,
                    color = if (e.watched && !current) Color.White.copy(alpha = 0.7f) else Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (current) Text("Playing now", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                else if (e.progress != null) WatchProgress(e.progress, Modifier.padding(top = 6.dp).clip(CircleShape))
            }
            if (e.watched) Icon(Icons.Filled.CheckCircle, "Watched", Modifier.size(20.dp), tint = Dim)
        }
    }
}

fun LazyListScope.sourcesPanel(state: PlayerUiState, onPick: (Stream) -> Unit) {
    items(state.candidates, key = { it.key }) { stream ->
        SourceRow(stream, playing = stream.key == state.currentKey, tried = stream.key in state.tried) { onPick(stream) }
    }
}

/** A source to play from: its quality, who released it and how well it's shared, over the file's own long name. */
@Composable
private fun SourceRow(stream: Stream, playing: Boolean, tried: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(
            color = if (playing) colors.primary else Color.White.copy(alpha = 0.1f),
            contentColor = if (playing) colors.onPrimary else Color.White,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.widthIn(min = 56.dp),
        ) {
            Text(stream.quality.label, Modifier.padding(horizontal = 6.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(
                listOfNotNull(stream.releaseGroup ?: stream.provider ?: stream.addonName, "Playing now".takeIf { playing } ?: "Tried".takeIf { tried }).joinToString(" · "),
                fontWeight = if (playing) FontWeight.SemiBold else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val facts = listOfNotNull(
                stream.seeders?.let { if (it == 1) "1 seeder" else "$it seeders" },
                stream.sizeBytes?.let { formatBytes(it) },
                "Direct".takeIf { stream.source is StreamSource.Http },
            ) + stream.tags.map { it.label }
            if (facts.isNotEmpty()) QuietText(facts.joinToString(" · "), color = Color.White.copy(alpha = 0.8f), maxLines = 1)
            Text(stream.label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.55f), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        }
    }
}
