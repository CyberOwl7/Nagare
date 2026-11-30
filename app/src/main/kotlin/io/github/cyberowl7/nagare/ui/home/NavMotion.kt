package io.github.cyberowl7.nagare.ui.home

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.navigation.NavBackStackEntry
import kotlinx.coroutines.launch

/**
 * How screens come and go (after Ultraviolet's NavMotion): every page comes up from the bottom as a card over the
 * screen it was opened from, which stays put; back (or pulling the page down, [PullToDismiss]) slides it down again.
 * Nothing fades, so a screen is always whole, moving or still. Both ways use the same duration and curve, so a
 * predictive back gesture moves the card as far as the finger.
 */
object NavMotion {
    val enter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = { slideInVertically(Motion.slide()) { it } }

    /** Under a page coming up, the screen stays where it is until the page covers it. */
    val exit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = { ExitTransition.KeepUntilTransitionsFinished }

    val popEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = { EnterTransition.None }

    val popExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = { slideOutVertically(Motion.slide()) { it } }

    /** For a predictive back gesture (Navigation's own default shrinks the page into the centre): the same slides. */
    val predictivePopEnter: AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> EnterTransition = { popEnter(this) }
    val predictivePopExit: AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> ExitTransition = { popExit(this) }
}

/**
 * A screen as a card while it moves: rounded corners and a shadow, and a dark veil over what it uncovers above it,
 * lifting as the card leaves. In place it's a plain full-screen page.
 * Read from the screen's own enter/exit transition, so it follows a predictive back gesture too.
 */
@Composable
fun AnimatedVisibilityScope.CardFrame(content: @Composable () -> Unit) {
    val shown = transition.animateFloat(transitionSpec = { Motion.slide() }, label = "card") { if (it == EnterExitState.Visible) 1f else 0f }
    val scrim = MaterialTheme.colorScheme.scrim
    val background = MaterialTheme.colorScheme.background
    val corner = with(LocalDensity.current) { CARD_CORNER.toPx() }
    val elevation = with(LocalDensity.current) { CARD_SHADOW.toPx() }
    Box(
        Modifier.fillMaxSize()
            .drawBehind {
                val a = shown.value * SCRIM_ALPHA
                if (a <= 0f) return@drawBehind
                drawRect(scrim.copy(alpha = a), Offset(0f, -size.height), size)
            }
            .graphicsLayer {
                val moving = 1f - shown.value
                val r = corner * (moving * 4f).coerceAtMost(1f) // round as soon as it moves, square once in place
                shape = RoundedCornerShape(r)
                clip = r > 0f
                shadowElevation = if (moving > 0f) elevation else 0f
            }
            // The card's own opaque background, inside its rounded clip: screens that don't paint one (most lists only
            // paint their rows) would otherwise let the page underneath show through while it slides.
            .background(background),
    ) { content() }
}

/**
 * Pulling [content] down from the top of its list moves the whole page down with the finger; let go far enough (or
 * fast enough) and [onDismiss] runs (the page then slides the rest of the way off, from where the finger left it),
 * otherwise it springs back (also when [onDismiss] returns false: nothing went back).
 */
@Composable
fun PullToDismiss(onDismiss: () -> Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val height = remember { floatArrayOf(0f) }
    val flingVelocity = with(LocalDensity.current) { DISMISS_VELOCITY.toPx() }
    var dismissed = remember { booleanArrayOf(false) }
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // Pulled down already: pushing up first moves the page back, before the list scrolls.
                if (offset.value > 0f && available.y < 0f && source == NestedScrollSource.UserInput) {
                    val used = maxOf(available.y, -offset.value)
                    scope.launch { offset.snapTo(offset.value + used) }
                    return Offset(0f, used)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // The list is at its top and the finger keeps pulling down.
                if (available.y > 0f && source == NestedScrollSource.UserInput) {
                    scope.launch { offset.snapTo(offset.value + available.y) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (offset.value <= 0f) return Velocity.Zero
                if (!dismissed[0] && (offset.value > height[0] * DISMISS_FRACTION || available.y > flingVelocity)) {
                    dismissed[0] = true
                    // Not gone (a transition was still running): spring back instead of staying half pulled down.
                    if (!onDismiss()) {
                        dismissed[0] = false
                        offset.animateTo(0f, Motion.move())
                    }
                } else if (!dismissed[0]) {
                    offset.animateTo(0f, Motion.move())
                }
                return available
            }
        }
    }
    Box(
        modifier.fillMaxSize()
            .onSizeChanged { height[0] = it.height.toFloat() }
            .graphicsLayer {
                translationY = offset.value
                val r = if (offset.value > 0f) CARD_CORNER.toPx() else 0f
                shape = RoundedCornerShape(r)
                clip = r > 0f
            }
            .nestedScroll(connection),
    ) { content() }
}

private val CARD_CORNER = 28.dp
private val CARD_SHADOW = 16.dp
private const val SCRIM_ALPHA = 0.32f
/** Pulled down this far (a share of the page's height), the page goes back on release. */
private const val DISMISS_FRACTION = 0.18f
private val DISMISS_VELOCITY = 1200.dp
