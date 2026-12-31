package io.github.cyberowl7.nagare.ui.home

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import io.github.cyberowl7.nagare.ui.components.rememberDismissDrag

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
fun PullToDismiss(onDismiss: () -> Boolean, content: @Composable () -> Unit) {
    val drag = rememberDismissDrag(onDismiss = onDismiss)
    Box(
        // Only through the lists in it: a page isn't dragged by its other parts, as a sheet is (Modifier.dismissDrag).
        Modifier.fillMaxSize()
            .onSizeChanged { drag.size = it.height.toFloat() }
            .graphicsLayer {
                translationY = drag.offset
                val r = if (drag.offset > 0f) CARD_CORNER.toPx() else 0f
                shape = RoundedCornerShape(r)
                clip = r > 0f
            }
            .nestedScroll(drag.nestedScroll),
    ) { content() }
}

private val CARD_CORNER = 28.dp
private val CARD_SHADOW = 16.dp
private const val SCRIM_ALPHA = 0.32f
