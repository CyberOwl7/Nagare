package io.github.cyberowl7.nagare.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val THUMB_HEIGHT = 48.dp
private val TOUCH_WIDTH = 28.dp

/**
 * A draggable handle on the right edge of a lazy list for jumping through it quickly. It shows while the list
 * scrolls or the handle is dragged, fades out shortly after, and takes no touches while hidden.
 */
@Composable
fun FastScrollbar(state: LazyListState, modifier: Modifier = Modifier) {
    val scrollable by remember { derivedStateOf { state.canScrollForward || state.canScrollBackward } }
    if (!scrollable) return
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(state.isScrollInProgress, dragging) {
        if (state.isScrollInProgress || dragging) visible = true else {
            delay(1_500)
            visible = false
        }
    }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, label = "scrollbar")

    BoxWithConstraints(modifier.fillMaxHeight().width(TOUCH_WIDTH)) {
        val thumbPx = with(LocalDensity.current) { THUMB_HEIGHT.toPx() }
        val range = (constraints.maxHeight - thumbPx).coerceAtLeast(1f)
        Box(
            Modifier
                // Read while placing, not while composing: the list's position changes with every frame of a scroll.
                .offset { IntOffset(0, (if (dragging) dragY else state.scrollFraction() * range).roundToInt()) }
                .size(TOUCH_WIDTH, THUMB_HEIGHT)
                .graphicsLayer { this.alpha = alpha }
                .then(
                    if (!visible) Modifier else Modifier.pointerInput(state, range) {
                        detectVerticalDragGestures(
                            onDragStart = { dragY = state.scrollFraction() * range; dragging = true },
                            onDragEnd = { dragging = false },
                            onDragCancel = { dragging = false },
                        ) { change, dy ->
                            change.consume()
                            dragY = (dragY + dy).coerceIn(0f, range)
                            val target = dragY / range
                            scope.launch { state.scrollToFraction(target) }
                        }
                    },
                ),
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp)
                    .size(if (dragging) 8.dp else 6.dp, THUMB_HEIGHT)
                    .background(
                        if (dragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        RoundedCornerShape(50),
                    ),
            )
        }
    }
}

/** How far down the list is, 0 to 1, counted in items (rows differ in height, so this is approximate). */
private fun LazyListState.scrollFraction(): Float {
    if (!canScrollForward) return 1f
    val visible = layoutInfo.visibleItemsInfo
    val first = visible.firstOrNull() ?: return 0f
    val span = (layoutInfo.totalItemsCount - visible.size).coerceAtLeast(1)
    val position = firstVisibleItemIndex + firstVisibleItemScrollOffset.toFloat() / first.size.coerceAtLeast(1)
    return (position / span).coerceIn(0f, 1f)
}

private suspend fun LazyListState.scrollToFraction(fraction: Float) {
    val total = layoutInfo.totalItemsCount
    if (total == 0) return
    if (fraction >= 1f) return scrollToItem(total - 1)
    val span = (total - layoutInfo.visibleItemsInfo.size).coerceAtLeast(1)
    val position = fraction * span
    val index = position.toInt()
    val size = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.size ?: 0
    scrollToItem(index, ((position - index) * size).roundToInt())
}
