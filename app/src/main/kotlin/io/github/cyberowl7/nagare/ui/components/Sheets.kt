package io.github.cyberowl7.nagare.ui.components

import android.view.WindowManager
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.cyberowl7.nagare.ui.home.Motion
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Moves a card that came in from an edge back towards that edge with the finger: dragging it (or pulling a list in
 * it past its top), or a predictive back gesture ([DismissBack]). Let go far or fast enough and [onDismiss] runs; the
 * card's own exit slide then carries on from where it is, so it always leaves the way it came. Otherwise it springs
 * back. [offset] is how far it has been moved (px, towards its edge); add it to the card's translation.
 */
@Stable
class DismissDrag internal constructor(private val scope: CoroutineScope, private val flingVelocity: Float, val orientation: Orientation) {
    /** Runs on a dismissing release or back gesture; false if nothing happened (the card then springs back). */
    var onDismiss: () -> Boolean = { true }
    var offset by mutableFloatStateOf(0f)
        private set
    /** The card's size along [orientation] (px), set from its layout. */
    var size = 0f
    private var dismissed = false
    private var settle: Job? = null

    /** The card is shown again: back to where it belongs. */
    fun reset() {
        settle?.cancel()
        dismissed = false
        offset = 0f
    }

    fun dragBy(delta: Float) {
        if (dismissed) return
        settle?.cancel()
        offset = (offset + delta).coerceAtLeast(0f)
    }

    fun release(velocity: Float) {
        if (dismissed) return
        if (offset > 0f && (offset > size * DISMISS_FRACTION || velocity > flingVelocity)) dismiss() else springBack()
    }

    fun dismiss() {
        if (dismissed) return
        dismissed = true
        settle?.cancel()
        if (!onDismiss()) {
            dismissed = false
            springBack()
        }
    }

    internal fun follow(progress: Float) {
        settle?.cancel()
        offset = progress * size
    }

    internal fun springBack() {
        settle?.cancel()
        val from = offset
        if (from == 0f) return
        settle = scope.launch { animate(from, 0f, animationSpec = Motion.move()) { v, _ -> offset = v } }
    }

    internal val draggable = DraggableState { dragBy(it) }

    /** For a list inside the card: pulling down at its top moves the card; pushing back up moves it back first. */
    val nestedScroll = object : NestedScrollConnection {
        private fun Offset.along() = if (orientation == Orientation.Vertical) y else x
        private fun of(v: Float) = if (orientation == Orientation.Vertical) Offset(0f, v) else Offset(v, 0f)

        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            val d = available.along()
            if (offset > 0f && d < 0f && source == NestedScrollSource.UserInput) {
                val used = maxOf(d, -offset)
                dragBy(used)
                return of(used)
            }
            return Offset.Zero
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            val d = available.along()
            if (d > 0f && source == NestedScrollSource.UserInput) {
                dragBy(d)
                return of(d)
            }
            return Offset.Zero
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (offset <= 0f) return Velocity.Zero
            release(if (orientation == Orientation.Vertical) available.y else available.x)
            return available
        }
    }
}

@Composable
fun rememberDismissDrag(orientation: Orientation = Orientation.Vertical, onDismiss: () -> Boolean): DismissDrag {
    val scope = rememberCoroutineScope()
    val velocity = with(LocalDensity.current) { DISMISS_VELOCITY.toPx() }
    val drag = remember(orientation) { DismissDrag(scope, velocity, orientation) }
    val current by rememberUpdatedState(onDismiss)
    drag.onDismiss = { current() }
    return drag
}

/** The card follows the finger along [DismissDrag.orientation] and measures itself for it; also lists inside it. */
fun Modifier.dismissDrag(drag: DismissDrag): Modifier = this
    .onSizeChanged { drag.size = (if (drag.orientation == Orientation.Vertical) it.height else it.width).toFloat() }
    .nestedScroll(drag.nestedScroll)
    .draggable(
        state = drag.draggable,
        orientation = drag.orientation,
        onDragStopped = { drag.release(it) },
    )

/**
 * Back closes the card the way it came: a predictive back gesture moves it towards its edge with the finger (no
 * shrinking or fading), letting go finishes it, cancelling brings it back.
 */
@Composable
fun DismissBack(drag: DismissDrag, enabled: Boolean) {
    PredictiveBackHandler(enabled) { events ->
        try {
            events.collect { drag.follow(it.progress) }
            drag.dismiss()
        } catch (e: CancellationException) {
            drag.springBack()
            throw e
        }
    }
}

/**
 * A card that slides up from the bottom over everything (its own window, without the system's fade or zoom) and
 * always slides back down: on Back (a predictive back gesture moves it with the finger), a swipe down, a tap above it,
 * or [visible] turning false from code. Its content stays composed until it's off screen, so callers whose content
 * comes from state that's cleared on close should keep the last value ([rememberLast]).
 */
@Composable
fun SlideSheet(visible: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val shown = remember { Animatable(0f) }
    var present by remember { mutableStateOf(visible) }
    val currentDismiss by rememberUpdatedState(onDismiss)
    val drag = rememberDismissDrag { currentDismiss(); true }
    LaunchedEffect(visible) {
        if (visible) {
            drag.reset()
            present = true
            shown.animateTo(1f, Motion.slide())
        } else if (present) {
            shown.animateTo(0f, Motion.slide())
            present = false
        }
    }
    if (!present) return
    Dialog(
        onDismissRequest = { drag.dismiss() },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        // The window itself neither animates nor dims: the card slides and the veil below follows it.
        DialogWindowEffect {
            setWindowAnimations(0)
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        }
        DismissBack(drag, enabled = visible)
        val scrim = MaterialTheme.colorScheme.scrim
        Box(
            Modifier.fillMaxSize()
                .drawBehind {
                    val away = if (drag.size > 0f) (drag.offset / drag.size).coerceIn(0f, 1f) else 0f
                    drawRect(scrim.copy(alpha = SCRIM_ALPHA * shown.value * (1f - away)))
                }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { drag.dismiss() },
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = CORNER, topEnd = CORNER),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                // On a tablet a card in the middle, not one as wide as the screen.
                modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = SHEET_WIDTH).fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars).padding(top = 24.dp)
                    .graphicsLayer { translationY = (1f - shown.value) * size.height + drag.offset }
                    .dismissDrag(drag)
                    // Taps inside stay inside (not the veil's).
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            ) {
                Column(Modifier.navigationBarsPadding()) {
                    Box(
                        Modifier.align(Alignment.CenterHorizontally).padding(vertical = 12.dp).size(32.dp, 4.dp)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(2.dp)),
                    )
                    content()
                }
            }
        }
    }
}

/** [value], or the last non-null one: keeps a closing sheet's content while it slides away. */
@Composable
fun <T : Any> rememberLast(value: T?): T? {
    val last = remember { arrayOfNulls<Any>(1) }
    if (value != null) last[0] = value
    @Suppress("UNCHECKED_CAST")
    return last[0] as T?
}

private val CORNER = 28.dp
private val SHEET_WIDTH = 640.dp
private const val SCRIM_ALPHA = 0.32f
/** Moved this far (a share of the card's size), it goes on release. */
private const val DISMISS_FRACTION = 0.18f
private val DISMISS_VELOCITY = 1200.dp

/**
 * A menu as a card from the bottom ([SlideSheet]) instead of a dropdown that zooms out of its button: same items
 * ([MenuItem]), same behaviour (an item closes it by setting [expanded] false).
 */
@Composable
fun MenuSheet(expanded: Boolean, onDismissRequest: () -> Unit, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    SlideSheet(expanded, onDismiss = onDismissRequest) {
        // Scrolls when longer than the screen (Settings' sections in landscape); pulled down at its top, it closes.
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            if (title != null) SheetTitle(title)
            content()
        }
    }
}

/** What a sheet is about, on top of it. */
@Composable
fun SheetTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
}

/** One line of a [MenuSheet], with the parameters of Material's DropdownMenuItem. */
@Composable
fun MenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(Modifier.width(16.dp))
        }
        Box(Modifier.weight(1f)) {
            ProvideTextStyle(MaterialTheme.typography.bodyLarge) { text() }
        }
        trailingIcon?.invoke()
    }
}
