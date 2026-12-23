package io.github.cyberowl7.nagare.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import io.github.cyberowl7.nagare.ui.components.Hint
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The app's motion (after Ultraviolet's): short Material "emphasized" curves, the same for both ways of a transition,
 * so the two screens of a card slide stay in step and a predictive back gesture moves them with the finger.
 */
object Motion {
    const val SHORT = 150
    const val MEDIUM = 250
    /** Card slides between screens. */
    const val SLIDE = 320

    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    fun <T> enter(duration: Int = MEDIUM): FiniteAnimationSpec<T> = tween(duration, 0, EmphasizedDecelerate)
    fun <T> exit(duration: Int = SHORT): FiniteAnimationSpec<T> = tween(duration, 0, EmphasizedAccelerate)
    fun <T> move(duration: Int = MEDIUM): FiniteAnimationSpec<T> = tween(duration, 0, Emphasized)
    fun <T> slide(duration: Int = SLIDE): FiniteAnimationSpec<T> = tween(duration, 0, Emphasized)
}

/** One entry of a [PillTabBar]: its icon and its name (shown when there's room, always read out). */
data class PillItem(val icon: ImageVector, val label: String)

/**
 * A floating pill with one entry per tab or page. The highlight slides between the entries with the pager
 * ([position]: the page shown plus the fraction of a swipe in progress), so it follows the finger instead of jumping.
 */
@Composable
fun PillTabBar(
    items: List<PillItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    position: (() -> Float)? = null,
    /** False: icons only (the names are still read out by accessibility services). */
    showLabels: Boolean = true,
    /** Smaller, for the header row. */
    compact: Boolean = false,
) {
    val bounds = remember(items) { mutableStateMapOf<Int, Pair<Float, Float>>() }
    val highlight = MaterialTheme.colorScheme.primaryContainer
    val labelStyle = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val labelWidths = remember(items, labelStyle, density) {
            items.map { with(density) { measurer.measure(it.label, labelStyle, maxLines = 1, softWrap = false).size.width.toDp() } }
        }
        val mode = if (showLabels) tabLabelMode(maxWidth, labelWidths, compact) else TabLabels.IconsOnly
        val side = if (compact) COMPACT_TAB_PADDING else TAB_PADDING
        BarSurface {
            Row(
                Modifier.padding(if (compact) COMPACT_BAR_PADDING else BAR_PADDING)
                    .slidingHighlight(bounds, items.size, highlight) { position?.invoke() ?: selected.toFloat() },
                horizontalArrangement = Arrangement.spacedBy(TAB_SPACING),
            ) {
                items.forEachIndexed { index, item ->
                    val isSelected = index == selected
                    val tint by animateColorAsState(
                        if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        Motion.move(Motion.SHORT),
                        label = "tabTint",
                    )
                    val showLabel = mode == TabLabels.All || (mode == TabLabels.SelectedOnly && isSelected)
                    // With room for one label, it moves with the highlight: this one closes as the next one opens.
                    fun open(): Float = (1f - abs((position?.invoke() ?: selected.toFloat()) - index)).coerceIn(0f, 1f)
                    // Measured outside the Hint: its modifier goes on a box inside the tooltip's own, where the
                    // position is always 0 and the highlight would stay on the first entry.
                    Box(Modifier.onPlaced { bounds[index] = it.positionInParent().x to it.size.width.toFloat() }) {
                        // Icon only: holding it pops up its name.
                        Hint(item.label, enabled = !showLabel) {
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .semantics { this.selected = isSelected; role = Role.Tab }
                                    .clickable { onSelect(index) }
                                    .padding(horizontal = side, vertical = if (compact) 8.dp else 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(item.icon, if (showLabel) null else item.label, tint = tint, modifier = Modifier.size(TAB_ICON))
                                if (mode != TabLabels.IconsOnly) {
                                    Text(
                                        item.label, color = tint, style = labelStyle, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                                        modifier = Modifier
                                            .then(if (mode == TabLabels.SelectedOnly) Modifier.openWidth(::open) else Modifier)
                                            .then(if (showLabel) Modifier else Modifier.clearAndSetSemantics {})
                                            .padding(start = TAB_GAP),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The selected entry's background, sliding between the entries' [bounds] (start and width) with [position]. */
private fun Modifier.slidingHighlight(bounds: Map<Int, Pair<Float, Float>>, count: Int, color: Color, position: () -> Float): Modifier = drawBehind {
    val at = position().coerceIn(0f, (count - 1).coerceAtLeast(0).toFloat())
    val from = bounds[floor(at).toInt()] ?: return@drawBehind
    val to = bounds[ceil(at).toInt()] ?: from
    val t = at - floor(at)
    drawRoundRect(
        color,
        Offset(lerp(from.first, to.first, t), 0f),
        Size(lerp(from.second, to.second, t), size.height),
        CornerRadius(size.height / 2f),
    )
}

/** Fades out the ends of a line that goes on past them, so it doesn't look cut off. */
private fun Modifier.fadingEnds(scroll: ScrollState): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val fade = (END_FADE.toPx() / size.width).coerceAtMost(0.5f)
    val start = if (scroll.canScrollBackward) Color.Transparent else Color.Black
    val end = if (scroll.canScrollForward) Color.Transparent else Color.Black
    drawRect(Brush.horizontalGradient(0f to start, fade to Color.Black, 1f - fade to Color.Black, 1f to end), blendMode = BlendMode.DstIn)
}

/** One entry of a [TabStrip]: its name, and how many things it holds (nothing said of 0). */
data class StripItem(val label: String, val count: Int = 0)

/**
 * More pages than a [PillTabBar] has room for, by name on one line that scrolls sideways when it's too long; the
 * selected one comes into view, and its highlight follows a swipe between the pages ([position]).
 */
@Composable
fun TabStrip(items: List<StripItem>, selected: Int, onSelect: (Int) -> Unit, position: () -> Float, modifier: Modifier = Modifier) {
    val bounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    val scroll = rememberScrollState()
    LaunchedEffect(selected, scroll.maxValue) {
        val (start, width) = bounds[selected] ?: return@LaunchedEffect
        scroll.animateScrollTo((start + width / 2 - scroll.viewportSize / 2).roundToInt().coerceIn(0, scroll.maxValue), Motion.move())
    }
    val colors = MaterialTheme.colorScheme
    Row(
        // Without anything to scroll to, a swipe here changes the page, as beside it.
        modifier.fadingEnds(scroll).horizontalScroll(scroll, enabled = scroll.maxValue > 0).slidingHighlight(bounds, items.size, colors.primaryContainer, position),
        horizontalArrangement = Arrangement.spacedBy(TAB_SPACING),
    ) {
        items.forEachIndexed { index, item ->
            val isSelected = index == selected
            Row(
                Modifier.onPlaced { bounds[index] = it.positionInParent().x to it.size.width.toFloat() }
                    .clip(CircleShape)
                    .semantics { this.selected = isSelected; role = Role.Tab }
                    .clickable { onSelect(index) }
                    .padding(horizontal = TAB_PADDING, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(TAB_GAP),
            ) {
                val style = MaterialTheme.typography.labelLarge
                Text(item.label, color = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant, style = style, maxLines = 1, softWrap = false)
                if (item.count > 0) {
                    val tint = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant
                    Text("${item.count}", color = tint.copy(alpha = 0.7f), style = style, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** Shows [fraction] of the content's width. Read while laying out, so following a finger doesn't recompose. */
private fun Modifier.openWidth(fraction: () -> Float): Modifier = clipToBounds().layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
    layout((placeable.width * fraction()).roundToInt(), placeable.height) { placeable.place(0, 0) }
}

internal enum class TabLabels { All, SelectedOnly, IconsOnly }

/** Which labels fit in [available] on one line; [labelWidths] are the labels' single-line widths. */
internal fun tabLabelMode(available: Dp, labelWidths: List<Dp>, compact: Boolean = false): TabLabels {
    val tab = TAB_ICON + (if (compact) COMPACT_TAB_PADDING else TAB_PADDING) * 2
    val base = (if (compact) COMPACT_BAR_PADDING else BAR_PADDING) * 2 + tab * labelWidths.size + TAB_SPACING * (labelWidths.size - 1).coerceAtLeast(0)
    val all = base + labelWidths.fold(0.dp) { sum, w -> sum + w + TAB_GAP }
    if (all <= available) return TabLabels.All
    val widest = labelWidths.maxOrNull() ?: 0.dp
    if (base + widest + TAB_GAP <= available) return TabLabels.SelectedOnly
    return TabLabels.IconsOnly
}

/** The floating pill the tab bar and the header's pages sit on. */
@Composable
fun BarSurface(content: @Composable () -> Unit) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = barOutline(),
        shadowElevation = 2.dp,
        content = content,
    )
}

/** The hairline around floating bars, which sets them off from the artwork under them without a heavy shadow. */
@Composable
internal fun barOutline() = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

/** The page's background fading out under the floating bars, so what scrolls beneath them doesn't clash with them. */
@Composable
internal fun Modifier.barScrim(top: Boolean): Modifier {
    val page = MaterialTheme.colorScheme.background
    val stops = remember(page, top) {
        // The header holds plain text and icons, so it stays solid for longer; the bottom bars have their own surface.
        if (top) arrayOf(0f to page.copy(alpha = 0.96f), 0.6f to page.copy(alpha = 0.85f), 1f to page.copy(alpha = 0f))
        else arrayOf(0f to page.copy(alpha = 0f), 0.5f to page.copy(alpha = 0.5f), 1f to page.copy(alpha = 0.92f))
    }
    return background(Brush.verticalGradient(*stops))
}

/** One of the header's actions: a plain round icon button. */
@Composable
fun BarButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Hint(label) {
        Box(Modifier.size(BAR_BUTTON).clip(CircleShape).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(TAB_ICON + 2.dp))
        }
    }
}

/**
 * Shows or hides a bar by sliding it towards its edge while the space it takes grows or shrinks; no fading, so it's
 * whole until it's gone.
 */
@Composable
fun SlidingBar(visible: Boolean, top: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(Motion.enter(), expandFrom = if (top) Alignment.Top else Alignment.Bottom, clip = false) +
            slideInVertically(Motion.enter()) { if (top) -it else it },
        exit = shrinkVertically(Motion.exit(), shrinkTowards = if (top) Alignment.Top else Alignment.Bottom, clip = false) +
            slideOutVertically(Motion.exit()) { if (top) -it else it },
        modifier = modifier,
    ) { content() }
}

/**
 * Claims sideways drags that start where [reserved] says (by height), before the content under the finger sees them:
 * a row that scrolls sideways there would otherwise take the swipe. Vertical drags and taps pass through untouched.
 */
fun Modifier.claimSideSwipes(
    reserved: (Float) -> Boolean,
    onStart: (Offset) -> Unit,
    onDelta: (Float) -> Unit,
    onStop: (Float) -> Unit,
): Modifier = composed {
    val isReserved by rememberUpdatedState(reserved)
    val start by rememberUpdatedState(onStart)
    val move by rememberUpdatedState(onDelta)
    val stop by rememberUpdatedState(onStop)
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!isReserved(down.position.y)) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
            var total = Offset.Zero
            var claimed = false
            var stopped = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    tracker.addPosition(change.uptimeMillis, change.position)
                    if (!change.pressed) {
                        if (claimed) {
                            change.consume()
                            stopped = true
                            stop(tracker.calculateVelocity().x)
                        }
                        break
                    }
                    val delta = change.positionChange()
                    if (claimed) {
                        move(delta.x)
                        change.consume()
                        continue
                    }
                    total += delta
                    if (abs(total.x) > slop && abs(total.x) > abs(total.y)) {
                        claimed = true
                        start(down.position)
                        move(total.x)
                        change.consume()
                    } else if (abs(total.y) > slop) {
                        break // a vertical drag: the list's
                    }
                }
            } finally {
                if (claimed && !stopped) stop(0f)
            }
        }
    }
}

/**
 * The start screen's sideways swipes, split by where the finger lands ([split]: a fraction of the height, from the
 * top). Each half swipes the bar on its side: the tab bar's half changes tabs, the other the tab's pages (whose bar
 * is in the header, on top). With the tab bar on top too, the top half changes tabs. [inverted] turns that around.
 */
data class SwipeZones(val split: Float = 0.5f, val inverted: Boolean = false) {
    fun swipesTabs(y: Float, height: Float, tabBarAtTop: Boolean): Boolean {
        if (height <= 0f) return true
        val top = y < height * split
        return (top == tabBarAtTop) != inverted
    }
}

/**
 * The page a swipe settles on: one page on from [startPage] in the fling's direction when [velocity] (px/s, positive =
 * finger moving right = back) passes [threshold], otherwise the page nearest to [position]; never more than one page
 * from where it started.
 */
fun settlePage(position: Float, startPage: Int, velocity: Float, threshold: Float, pageCount: Int): Int {
    val target = when {
        velocity <= -threshold -> startPage + 1
        velocity >= threshold -> startPage - 1
        else -> position.roundToInt()
    }
    return target.coerceIn(startPage - 1, startPage + 1).coerceIn(0, (pageCount - 1).coerceAtLeast(0))
}

private val TAB_ICON = 20.dp
private val TAB_PADDING = 14.dp
private val TAB_GAP = 6.dp
private val TAB_SPACING = 4.dp
private val BAR_PADDING = 6.dp
private val END_FADE = 28.dp
private val COMPACT_TAB_PADDING = 10.dp
private val COMPACT_BAR_PADDING = 4.dp
/** A header button's size. */
internal val BAR_BUTTON = 40.dp
