package io.github.cyberowl7.nagare.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.cyberowl7.nagare.core.data.PlayerGestures
import io.github.cyberowl7.nagare.core.data.SideDoubleTap
import io.github.cyberowl7.nagare.core.data.SideSwipe
import io.github.cyberowl7.nagare.core.data.UpDownSwipe
import io.github.cyberowl7.nagare.core.model.Chapter
import io.github.cyberowl7.nagare.core.model.Chapters
import io.github.cyberowl7.nagare.core.model.Refresher
import io.github.cyberowl7.nagare.core.model.SkipSegment
import io.github.cyberowl7.nagare.core.model.SubtitleLink
import io.github.cyberowl7.nagare.core.model.UsualOpening
import io.github.cyberowl7.nagare.core.data.repo.Translation
import io.github.cyberowl7.nagare.ui.components.HintIconButton
import io.github.cyberowl7.nagare.ui.components.rememberLast
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The side panels the player opens. */
enum class Panel { NONE, TRACKS, SUBTITLE_STYLE, PLAYBACK, GESTURES, CHAPTERS, SOURCES, EPISODES, SLEEP, MORE }

/** A short message at the bottom ("Frame saved"), optionally with one action. */
data class PlayerMessage(val text: String, val action: String? = null, val onAction: (() -> Unit)? = null)

/** What a gesture is doing, shown in the middle of the screen while it lasts. */
sealed interface GestureFeedback {
    data class Seek(val targetMs: Long, val deltaMs: Long) : GestureFeedback
    data class Brightness(val level: Float) : GestureFeedback
    data class Volume(val level: Float) : GestureFeedback
    data class Zoom(val level: Float) : GestureFeedback
    /** A swipe that acts on release: what it will do, and whether it has gone far enough to ([armed]). */
    data class Action(val label: String, val armed: Boolean) : GestureFeedback
}

/** The player's on-screen state that isn't the view model's: what the player reports and what the UI shows. */
@Stable
class PlayerChrome {
    var controlsVisible by mutableStateOf(true)
    var isPlaying by mutableStateOf(false)
    var buffering by mutableStateOf(false)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var bufferedMs by mutableLongStateOf(0L)
    var speed by mutableFloatStateOf(1f)
    var zoom by mutableFloatStateOf(1f)
    var audio by mutableStateOf(emptyList<TrackOption>())
    var subtitles by mutableStateOf(emptyList<TrackOption>())
    var video by mutableStateOf(emptyList<TrackOption>())
    var subtitlesOff by mutableStateOf(false)
    /** Subtitle delay ([SubtitleDelay]); positive shows them later. */
    var subtitleDelayMs by mutableLongStateOf(0L)
    /** The delay is remembered for this release of the show (not only while the player is open). */
    var subtitleDelayRemembered by mutableStateOf(false)
    /** Subtitles found online for the media playing (Find subtitles online); null until asked. */
    var onlineSubtitles by mutableStateOf<List<SubtitleLink>?>(null)
    var findingSubtitles by mutableStateOf(false)
    /** Other translations found for the media playing (Find a more faithful translation); null until looked for. */
    var translations by mutableStateOf<List<Translation>?>(null)
    var findingTranslation by mutableStateOf(false)

    /** Why the last search took none of them ([whyNone]). */
    var noTranslation by mutableStateOf<String?>(null)
    /** The sleep timer: off, at the end of the episode, or at a time. */
    var sleep by mutableStateOf<SleepTimer>(SleepTimer.Off)
    /** How long until a timed sleep timer pauses, updated each second. */
    var sleepLeftMs by mutableLongStateOf(0L)
    /** The volume boost ([AudioEffects.BOOST_LEVELS] index), for this sitting. */
    var boost by mutableIntStateOf(0)
    /** Where the zoomed picture is moved to, in pixels from the middle ([PlayerActions.pan]). */
    var panX by mutableFloatStateOf(0f)
    var panY by mutableFloatStateOf(0f)
    var panel by mutableStateOf(Panel.NONE)
    var message by mutableStateOf<PlayerMessage?>(null)
    var gesture by mutableStateOf<GestureFeedback?>(null)
    var chapterPopup by mutableStateOf<String?>(null)
    /** "Episode 6 completed", for a moment when it is. */
    var completedPopup by mutableStateOf<String?>(null)
    /** Skip prompts the user used or swiped away, or that auto-skip already used. */
    var handledSkips by mutableStateOf(emptySet<SkipSegment>())
    /** Those of [handledSkips] the user swiped away, to watch that part. */
    var dismissedSkips by mutableStateOf(emptySet<SkipSegment>())
    /** Not for a part that was skipped: an ending can run to the video's very end, and skipping it lands just inside. */
    val inDismissedSkip: Boolean get() = dismissedSkips.any { positionMs >= it.startMs && positionMs < it.endMs }
    /** Where "Skip opening" was used in an episode whose opening isn't marked ([UsualOpening]); null when it wasn't. */
    var openingSkippedFromMs by mutableStateOf<Long?>(null)
    /** The next-episode prompt near the end was swiped away, for this episode. */
    var nextDismissed by mutableStateOf(false)

    fun dismissSkip(segment: SkipSegment) {
        handledSkips = handledSkips + segment
        dismissedSkips = dismissedSkips + segment
    }

    var showRemaining by mutableStateOf(false)
    var inPip by mutableStateOf(false)
    /** The current media drew its first picture (until then, the loading screen covers the player). */
    var firstFrame by mutableStateOf(false)
    /** A double tap's running total (−30 s, +20 s…), shown on that side. */
    var doubleTapMs by mutableLongStateOf(0L)
    /** Bumped on every interaction, so the controls stay up while the user is busy. */
    var interaction by mutableLongStateOf(0L)
    /** Locked: every touch is ignored (say, while wiping the screen) until unlocked with the unlock button. */
    var locked by mutableStateOf(false)
    /** While locked: the unlock button shows (for a few seconds after a touch). */
    var unlockShown by mutableStateOf(false)
}

/** What the controls can ask the player to do. */
interface PlayerActions {
    fun back()
    fun togglePlay()
    fun seekBy(deltaMs: Long)
    fun seekTo(positionMs: Long)
    fun doubleTapSeek(deltaMs: Long)
    fun open(panel: Panel)
    fun screenshot()
    fun enterPip()
    fun playNext()
    fun playPrevious()
    fun toggleControls()
    /** Hides the controls if they're up; whether they were. */
    fun hideControls(): Boolean = false
    fun touched()
    fun gestureStart(kind: GestureKind)
    fun gestureDrag(kind: GestureKind, dx: Float, dy: Float, width: Float, height: Float)
    fun gestureEnd(kind: GestureKind)
    fun pinch(zoomChange: Float)
    /** Two fingers moved by ([dx], [dy]) px: moves the picture while it's zoomed in. */
    fun pan(dx: Float, dy: Float) = Unit
    /** Touch and hold began: true if the faster speed started; [holdEnd] comes on every release, held or not. */
    fun holdStart(): Boolean
    fun holdEnd()
    /** A touch and hold is playing faster now (swipes wait until it ends). */
    val holding: Boolean
    /** Ignores every touch until [unlock]. */
    fun lock()
    fun unlock()
    /** While locked, a touch shows the unlock button for a moment. */
    fun showUnlock()
    /** Settings: the screen stays on while the player is open, paused included, or only while playing. */
    fun toggleKeepScreenOn()
}

/** What a swipe on the video controls: continuously (seek, brightness, volume) or once on release (episode, close). */
enum class GestureKind { SEEK, BRIGHTNESS, VOLUME, EPISODE, CLOSE }

/**
 * The swipe a drag that has just passed the touch slop is, by its direction and where it started; null when that
 * swipe is off (the drag is then left alone).
 */
fun swipeKind(g: PlayerGestures, dx: Float, dy: Float, startX: Float, width: Float): GestureKind? =
    if (abs(dx) > abs(dy)) {
        when (g.sideSwipe) {
            SideSwipe.OFF -> null
            SideSwipe.SEEK -> GestureKind.SEEK
            SideSwipe.EPISODES -> GestureKind.EPISODE
        }
    } else {
        when (if (startX < width / 2f) g.leftSwipe else g.rightSwipe) {
            UpDownSwipe.OFF -> null
            UpDownSwipe.BRIGHTNESS -> GestureKind.BRIGHTNESS
            UpDownSwipe.VOLUME -> GestureKind.VOLUME
            // Only downwards: an upward swipe on that half does nothing.
            UpDownSwipe.CLOSE -> GestureKind.CLOSE.takeIf { dy > 0f }
        }
    }

/** "1:02:03", "12:34". */
fun formatClock(ms: Long): String {
    val total = (ms.coerceAtLeast(0) / 1000)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** "+0:45", "−1:10". */
fun formatDelta(ms: Long): String = (if (ms < 0) "−" else "+") + formatClock(abs(ms))

private val Scrim = Color.Black.copy(alpha = 0.55f)

/** Over the whole picture while the controls are up, so they read on bright scenes without discs of their own. */
val ControlsDim = Color.Black.copy(alpha = 0.3f)

/** What floats over the video (prompts, pop-ups, messages, gesture feedback): one dark, slightly see-through surface. */
private val Floating = Color(0xD917171D)
private val FloatingBorder = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
private val OnVideo = Color.White
private val OnVideoDim = Color.White.copy(alpha = 0.72f)

/** Space between the bars and the screen's edges (inside the safe area), so corner buttons are easy to reach. */
val ControlsEdge = 16.dp

/**
 * Taps, double taps and swipes on the video, each as [g] sets it (swipes only with [PlayerGestures.swipes]). A tap shows or hides
 * the controls (hiding doesn't wait to see whether a second tap comes); a double tap on the left or right third seeks 5 or 10 s or changes episode, in the middle it plays or
 * pauses; touch and hold plays faster while held. Swipes: sideways, and up and down on each half ([swipeKind]); two
 * fingers zoom.
 */
fun Modifier.playerGestures(actions: PlayerActions, g: PlayerGestures): Modifier = this
    .pointerInput(g.sideDoubleTap, g.middleDoubleTapPlays, g.holdSpeed) {
        val sides = g.sideDoubleTap != SideDoubleTap.OFF
        val hold = g.holdSpeed > 0f
        val doubles = sides || g.middleDoubleTapPlays
        var longPressed = false
        // The tap already hid the controls as the finger lifted: [onTap], which comes later, has nothing left to do.
        var hidden = false
        detectTapGestures(
            onPress = {
                longPressed = false
                val lifted = tryAwaitRelease()
                if (hold) actions.holdEnd()
                if (doubles && lifted && !longPressed && actions.hideControls()) hidden = true
            },
            // When hold can't act (paused), the long press does what a tap would.
            onLongPress = if (hold) { _ ->
                longPressed = true
                if (!actions.holdStart()) actions.toggleControls()
            } else null,
            onTap = { if (hidden) hidden = false else actions.toggleControls() },
            // With no double taps at all, a single tap answers at once instead of waiting to see if a second comes.
            onDoubleTap = if (!doubles) null else { at ->
                hidden = false
                val third = size.width / 3f
                val side = when {
                    at.x < third -> -1
                    at.x > 2 * third -> 1
                    else -> 0
                }
                when {
                    side == 0 -> if (g.middleDoubleTapPlays) actions.togglePlay()
                    g.sideDoubleTap == SideDoubleTap.SEEK -> actions.doubleTapSeek(side * 5_000L)
                    g.sideDoubleTap == SideDoubleTap.SEEK_10 -> actions.doubleTapSeek(side * 10_000L)
                    g.sideDoubleTap == SideDoubleTap.EPISODES -> if (side > 0) actions.playNext() else actions.playPrevious()
                }
            },
        )
    }
    .pointerInput(g.swipes, g.sideSwipe, g.leftSwipe, g.rightSwipe, g.pinchZoom) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var kind: GestureKind? = null
            var decided = false
            var pinching = false
            var total = Offset.Zero
            while (true) {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) break
                if (pressed.size >= 2) {
                    if (kind != null) {
                        actions.gestureEnd(kind)
                        kind = null
                    }
                    pinching = true
                    if (g.pinchZoom) {
                        val zoom = event.calculateZoom()
                        if (zoom != 1f) actions.pinch(zoom)
                        val pan = event.calculatePan()
                        if (pan != Offset.Zero) actions.pan(pan.x, pan.y)
                        event.changes.forEach { it.consume() }
                    }
                    continue
                }
                if (pinching || !g.swipes || actions.holding) continue
                val change = pressed.first()
                val delta = change.positionChange()
                total += delta
                if (!decided && total.getDistance() > viewConfiguration.touchSlop * 1.5f) {
                    decided = true
                    kind = swipeKind(g, total.x, total.y, down.position.x, size.width.toFloat())
                    kind?.let(actions::gestureStart)
                }
                if (kind != null) {
                    actions.gestureDrag(kind, delta.x, delta.y, size.width.toFloat(), size.height.toFloat())
                    change.consume()
                }
            }
            kind?.let(actions::gestureEnd)
        }
    }

/** One of the player's actions: all are in the More panel, the [pinned] ones in the top bar too. */
data class PlayerMenuAction(val label: String, val icon: ImageVector, val pinned: Boolean = false, val run: () -> Unit)

/** The player's actions, the most used first (on a narrow window the top bar keeps only the first pinned ones). */
fun playerMenu(hasChapters: Boolean, hasSources: Boolean, keepScreenOn: Boolean, actions: PlayerActions, sleepOn: Boolean = false) = listOfNotNull(
    PlayerMenuAction("Audio & subtitles", Icons.Filled.Subtitles, pinned = true) { actions.open(Panel.TRACKS) },
    PlayerMenuAction("Save frame", Icons.Filled.PhotoCamera, pinned = true) { actions.screenshot() },
    PlayerMenuAction("Lock the screen", Icons.Filled.Lock, pinned = true) { actions.lock() },
    PlayerMenuAction("Chapters", Icons.AutoMirrored.Filled.List) { actions.open(Panel.CHAPTERS) }.takeIf { hasChapters },
    PlayerMenuAction("Sources", Icons.Filled.Layers) { actions.open(Panel.SOURCES) }.takeIf { hasSources },
    PlayerMenuAction("Picture in picture", Icons.Filled.PictureInPictureAlt) { actions.enterPip() },
    PlayerMenuAction(
        if (keepScreenOn) "Screen stays on" else "Screen sleeps when paused",
        if (keepScreenOn) Icons.Filled.LightMode else Icons.Filled.Bedtime,
    ) { actions.toggleKeepScreenOn() },
    PlayerMenuAction(if (sleepOn) "Sleep timer is on" else "Sleep timer", if (sleepOn) Icons.Filled.Snooze else Icons.Filled.Timer, pinned = sleepOn) { actions.open(Panel.SLEEP) },
    PlayerMenuAction("Playback settings", Icons.Filled.Settings) { actions.open(Panel.PLAYBACK) },
)

/** When the sleep timer pauses playback. */
sealed interface SleepTimer {
    data object Off : SleepTimer
    /** When the episode ends, instead of going on to the next one. */
    data object EndOfEpisode : SleepTimer
    /** After [minutes]; [endsAt] is on the `SystemClock.elapsedRealtime` clock. */
    data class After(val minutes: Int, val endsAt: Long) : SleepTimer
}

/** Back, title, the pinned actions of the player's [menu] (see [playerMenu]) that fit, and the More panel with all. */
@Composable
fun TopBar(
    title: String,
    subtitle: String?,
    menu: List<PlayerMenuAction>,
    actions: PlayerActions,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = ControlsEdge, vertical = 8.dp)) {
        // Room for the back button and at least ~140 dp of title; every action is a 48 dp button.
        val fit = ((maxWidth - 48.dp - 140.dp) / 48.dp).toInt().coerceAtLeast(1)
        val shown = menu.filter { it.pinned }.take(fit - 1)
        // On a narrow screen the episode goes on the second line, so a long name doesn't push it out.
        val narrow = maxWidth < NARROW_BAR
        val (show, episode) = if (narrow) PlaybackRequest.split(title) else title to null
        val line = listOfNotNull(episode, subtitle?.takeIf { it.isNotEmpty() }).joinToString(" · ")
        Row(verticalAlignment = Alignment.CenterVertically) {
            HintIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", actions::back, tint = OnVideo)
            Column(Modifier.weight(1f).padding(end = 4.dp)) {
                // Upright there's room above the picture for a long name; over it, one line.
                Text(show, color = OnVideo, style = MaterialTheme.typography.titleMedium, maxLines = if (narrow) 2 else 1, overflow = TextOverflow.Ellipsis)
                if (line.isNotEmpty()) {
                    Text(line, color = OnVideoDim, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            shown.forEach { a -> HintIconButton(a.icon, a.label, a.run, tint = OnVideo) }
            // The rest in a panel over the video (not a separate window: that would bring the system bars back).
            HintIconButton(Icons.Filled.MoreVert, "More", { actions.open(Panel.MORE) }, tint = OnVideo)
        }
    }
}

private val NARROW_BAR = 480.dp

/**
 * Play/pause with the seek steps on a ring around it, like a dial: forward runs clockwise from the top
 * (+5 s, +10 s, +30 s), back counter-clockwise (−5 s, −10 s, −30 s), so ±10 s sit level with the play button.
 * The ring shrinks with the window and leaves room for the top and bottom bars; when even that doesn't fit, only
 * ±10 s stay, beside the play button.
 */
@Composable
fun CenterControls(chrome: PlayerChrome, actions: PlayerActions, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        // The full ring is about 3.1 steps tall; keep ~100 dp above and below it for the bars.
        val byHeight = (maxHeight - 200.dp) / 3.1f
        val minimal = byHeight < 40.dp
        val byWidth = maxWidth / 6.5f
        // A tablet is held further away and has the room: larger buttons.
        val large = minOf(maxWidth, maxHeight) >= 600.dp
        val step: Dp = (if (minimal) byWidth else minOf(byWidth, byHeight)).coerceIn(40.dp, if (large) 72.dp else 56.dp)
        val play: Dp = (step * 1.45f).coerceAtMost(if (large) 104.dp else 84.dp)
        val radius = play / 2 + step * 0.75f
        val ring = if (minimal) SeekRing.filter { abs(it.deltaMs) == 10_000L } else SeekRing
        val ringHeight = if (minimal) play else radius * 2 * cos(Math.toRadians(45.0)).toFloat() + step
        Box(Modifier.size(width = radius * 2 + step, height = maxOf(play, ringHeight))) {
            ring.forEach { s ->
                val angle = Math.toRadians(s.angle)
                SeekButton(
                    s.deltaMs,
                    s.icon,
                    step,
                    actions,
                    Modifier.align(Alignment.Center).offset(x = radius * sin(angle).toFloat(), y = -radius * cos(angle).toFloat()),
                )
            }
            Box(
                Modifier.align(Alignment.Center).size(play).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)).clickable { actions.togglePlay() },
                contentAlignment = Alignment.Center,
            ) {
                if (chrome.buffering) {
                    CircularProgressIndicator(Modifier.size(play * 0.6f), color = OnVideo, strokeWidth = 3.dp)
                } else {
                    Icon(
                        if (chrome.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        if (chrome.isPlaying) "Pause" else "Play",
                        tint = OnVideo,
                        modifier = Modifier.size(play * 0.6f),
                    )
                }
            }
        }
    }
}

/** A seek step and where it sits on the ring, in degrees clockwise from the top. */
private class RingStep(val deltaMs: Long, val icon: ImageVector, val angle: Double)

private val SeekRing = listOf(
    RingStep(-5_000, Icons.Filled.Replay5, -45.0),
    RingStep(-10_000, Icons.Filled.Replay10, -90.0),
    RingStep(-30_000, Icons.Filled.Replay30, -135.0),
    RingStep(5_000, Icons.Filled.Forward5, 45.0),
    RingStep(10_000, Icons.Filled.Forward10, 90.0),
    RingStep(30_000, Icons.Filled.Forward30, 135.0),
)

@Composable
private fun SeekButton(deltaMs: Long, icon: ImageVector, size: Dp, actions: PlayerActions, modifier: Modifier = Modifier) {
    val label = (if (deltaMs < 0) "Back " else "Forward ") + "${abs(deltaMs) / 1000} seconds"
    IconButton(onClick = { actions.seekBy(deltaMs) }, modifier = modifier.size(size)) {
        // The arrow's circle sits one part in 24 below the middle of its icon: moved up, it's level with the play button.
        val glyph = size * 0.62f
        Icon(icon, label, tint = OnVideo, modifier = Modifier.offset(y = -glyph / 24).size(glyph))
    }
}

/** Time, the timeline with its chapter and skip marks, and quick settings. */
@Composable
fun BottomBar(
    chrome: PlayerChrome,
    chapters: List<Chapter>,
    skips: List<SkipSegment>,
    stats: String?,
    hasNext: Boolean,
    loadingNext: Boolean,
    actions: PlayerActions,
    modifier: Modifier = Modifier,
    completed: Boolean = false,
    hasEpisodes: Boolean = false,
) {
    BoxWithConstraints(modifier.fillMaxWidth().padding(start = ControlsEdge, end = ControlsEdge, bottom = 12.dp)) {
        val compact = maxWidth < 520.dp
        Column {
            Timeline(chrome, chapters, skips, actions, Modifier.fillMaxWidth(), completed)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TimeLabel(chrome, actions)
                val chapter by remember(chrome, chapters) { derivedStateOf { Chapters.at(chapters, chrome.positionMs) } }
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    chapter?.title?.takeIf { it.isNotBlank() }?.let { title ->
                        TextButton(onClick = { actions.open(Panel.CHAPTERS) }) {
                            Text(
                                title,
                                color = OnVideoDim,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 200.dp),
                            )
                        }
                    }
                    if (!compact && stats != null) {
                        Text(stats, color = OnVideoDim, style = MaterialTheme.typography.labelSmall, maxLines = 1, modifier = Modifier.padding(horizontal = 8.dp))
                    }
                }
                if (!compact) {
                    TextButton(onClick = { actions.open(Panel.PLAYBACK) }) {
                        Text(speedLabel(chrome.speed), color = OnVideo)
                    }
                    if (chrome.zoom > 1.01f) {
                        TextButton(onClick = { actions.open(Panel.PLAYBACK) }) {
                            Icon(Icons.Filled.ZoomIn, null, tint = OnVideo, modifier = Modifier.size(18.dp))
                            Text(" ${(chrome.zoom * 100).roundToInt()}%", color = OnVideo)
                        }
                    }
                }
                if (hasEpisodes) HintIconButton(Icons.AutoMirrored.Filled.PlaylistPlay, "Episodes", { actions.open(Panel.EPISODES) }, tint = OnVideo)
                if (hasNext) {
                    TextButton(
                        onClick = actions::playNext,
                        enabled = !loadingNext,
                        colors = ButtonDefaults.textButtonColors(contentColor = OnVideo, disabledContentColor = OnVideoDim),
                    ) {
                        Icon(Icons.Filled.SkipNext, if (compact && !loadingNext) "Next episode" else null)
                        if (!compact || loadingNext) Text(if (loadingNext) "Loading…" else "Next", modifier = Modifier.padding(start = 4.dp))
                    }
                }
            }
        }
    }
}

/** "3:05 / 23:40", or with what's left after a tap. On its own, so that only it is drawn again each second. */
@Composable
private fun TimeLabel(chrome: PlayerChrome, actions: PlayerActions) {
    // The position ticks four times a second; the text changes once.
    val time by remember(chrome) {
        derivedStateOf {
            buildAnnotatedString {
                append(formatClock(chrome.positionMs))
                withStyle(SpanStyle(color = OnVideoDim)) {
                    append(" / ")
                    append(if (chrome.showRemaining) "−" + formatClock(chrome.durationMs - chrome.positionMs) else formatClock(chrome.durationMs))
                }
            }
        }
    }
    Text(
        time,
        color = OnVideo,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        modifier = Modifier.clickable { chrome.showRemaining = !chrome.showRemaining; actions.touched() }.padding(vertical = 8.dp, horizontal = 4.dp),
    )
}

fun speedLabel(speed: Float): String = (if (speed == speed.toInt().toFloat()) "${speed.toInt()}" else "%.2f".format(speed).trimEnd('0')) + "×"

/**
 * The seek bar: what's played, what's buffered, skippable parts tinted, split where chapters start. Drag or tap to
 * seek; while dragging, a bubble shows the time and chapter there. Once the episode is [completed], what's played
 * turns from the accent to [completedColor].
 */
@Composable
fun Timeline(
    chrome: PlayerChrome,
    chapters: List<Chapter>,
    skips: List<SkipSegment>,
    actions: PlayerActions,
    modifier: Modifier = Modifier,
    completed: Boolean = false,
) {
    val duration = chrome.durationMs
    var scrubbing by remember { mutableStateOf<Long?>(null) }
    var widthPx by remember { mutableFloatStateOf(1f) }
    val accent = MaterialTheme.colorScheme.primary
    val played by animateColorAsState(if (completed) completedColor(accent) else accent, label = "played")
    val skipTint = MaterialTheme.colorScheme.tertiary
    val barHeight by animateDpAsState(if (scrubbing != null) 6.dp else 3.dp, label = "bar")
    val thumbRadius by animateDpAsState(if (scrubbing != null) 9.dp else 6.dp, label = "thumb")
    fun at(x: Float): Long = if (duration <= 0) 0 else ((x / widthPx).coerceIn(0f, 1f) * duration).toLong()
    Box(modifier.padding(horizontal = 12.dp)) {
        // Called while drawing and describing, not while composing: the position ticks four times a second.
        fun shown() = scrubbing ?: chrome.positionMs
        Canvas(
            Modifier.fillMaxWidth().height(32.dp)
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .semantics { contentDescription = "Seek bar, ${formatClock(shown())} of ${formatClock(duration)}" + if (completed) ", completed" else "" }
                .pointerInput(duration) { detectTapGestures { actions.seekTo(at(it.x)); actions.touched() } }
                .pointerInput(duration) {
                    detectHorizontalDragGestures(
                        onDragStart = { scrubbing = at(it.x); actions.touched() },
                        onDragEnd = { scrubbing?.let(actions::seekTo); scrubbing = null },
                        onDragCancel = { scrubbing = null },
                        onHorizontalDrag = { change, _ -> scrubbing = at(change.position.x); actions.touched() },
                    )
                },
        ) {
            val h = barHeight.toPx()
            val y = size.height / 2 - h / 2
            fun x(ms: Long) = if (duration <= 0) 0f else (ms.toFloat() / duration).coerceIn(0f, 1f) * size.width
            // Split where chapters start: the gaps are left out rather than painted over, so the video shows through.
            val gap = 1.dp.toPx()
            val cuts = chapters.filter { it.startMs in 1 until duration }.map { x(it.startMs) }.sorted()
            val starts = listOf(0f) + cuts.map { it + gap }
            val ends = cuts.map { it - gap } + size.width
            fun bar(from: Float, to: Float, color: Color) = starts.forEachIndexed { i, start ->
                val left = maxOf(from, start)
                val right = minOf(to, ends[i])
                if (right > left) drawRect(color, Offset(left, y), Size(right - left, h))
            }
            clipPath(Path().apply { addRoundRect(RoundRect(0f, y, size.width, y + h, CornerRadius(h / 2, h / 2))) }) {
                bar(0f, size.width, Color.White.copy(alpha = 0.25f))
                bar(0f, x(chrome.bufferedMs), Color.White.copy(alpha = 0.3f))
                skips.forEach { s -> bar(x(s.startMs), x(s.endMs), skipTint.copy(alpha = 0.7f)) }
                bar(0f, x(shown()), played)
            }
            val thumb = thumbRadius.toPx()
            drawCircle(played, thumb, Offset(x(shown()), size.height / 2))
        }
        scrubbing?.let { ms ->
            val chapter = Chapters.at(chapters, ms)?.title?.takeIf { it.isNotBlank() }
            val x = if (duration > 0) ms.toFloat() / duration * widthPx else 0f
            Surface(
                color = Floating,
                contentColor = OnVideo,
                shape = RoundedCornerShape(10.dp),
                // Above the finger and centred on it, but never past either end of the bar; takes no room itself.
                modifier = Modifier.layout { measurable, constraints ->
                    val bubble = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    layout(0, 0) {
                        val left = (x - bubble.width / 2f).coerceIn(0f, (widthPx - bubble.width).coerceAtLeast(0f))
                        bubble.place(left.roundToInt(), -bubble.height - 4.dp.roundToPx())
                    }
                },
            ) {
                Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(formatClock(ms), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    if (chapter != null) Text(chapter, color = OnVideoDim, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp))
                }
            }
        }
    }
}

/** The gradient scrims behind the top and bottom bars. */
fun Modifier.topScrim() = background(Brush.verticalGradient(listOf(Scrim, Color.Transparent)))
fun Modifier.bottomScrim() = background(Brush.verticalGradient(listOf(Color.Transparent, Scrim)))

/** "Skip opening" while inside a skippable part; stays up when the controls are hidden. Swiped sideways, it goes. */
@Composable
fun SkipPrompt(
    segment: SkipSegment?,
    positionMs: () -> Long,
    onSkip: (SkipSegment) -> Unit,
    onDismiss: (SkipSegment) -> Unit,
    modifier: Modifier = Modifier,
) {
    val last = rememberLast(segment)
    AnimatedVisibility(segment != null, modifier, enter = QuickRise, exit = QuickHide) {
        val s = last ?: return@AnimatedVisibility
        SwipeAway(s, onDismiss = { onDismiss(s) }) {
            PromptPill(
                Icons.Filled.FastForward,
                "Skip ${s.type.label}",
                onClick = { onSkip(s) },
                progress = { ((positionMs() - s.startMs).toFloat() / (s.endMs - s.startMs)).coerceIn(0f, 1f) },
            )
        }
    }
}

/**
 * "Skip opening" for an episode whose opening isn't marked ([UsualOpening]): it comes and goes with the controls, so it's
 * never over the picture by itself, and says how far it jumps.
 */
@Composable
fun UsualOpeningPrompt(visible: Boolean, onSkip: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible, modifier, enter = QuickShow, exit = QuickHide) {
        PromptPill(Icons.Filled.FastForward, "Skip opening", onSkip, hint = formatDelta(UsualOpening.SKIP_MS))
    }
}

/** "Next episode" near the end, in the skip prompt's place and look; swiped sideways, it goes. */
@Composable
fun NextPrompt(visible: Boolean, loading: Boolean, onNext: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible, modifier, enter = QuickRise, exit = QuickHide) {
        SwipeAway(Unit, onDismiss) {
            PromptPill(Icons.Filled.SkipNext, if (loading) "Loading…" else "Next episode", onNext, enabled = !loading)
        }
    }
}

/** "Refresher of episode 6" when the episode after it starts; swiped sideways, it goes. Null [episode]: none to offer. */
@Composable
fun RefresherPrompt(episode: Int?, onStart: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val last = rememberLast(episode)
    AnimatedVisibility(episode != null, modifier, enter = QuickRise, exit = QuickHide) {
        val e = last ?: return@AnimatedVisibility
        SwipeAway(e, onDismiss) { PromptPill(Icons.Filled.History, "Refresher of episode $e", onStart) }
    }
}

/** While a refresher plays: what it is and how far along (the fill), and the way on to the episode. */
@Composable
fun RefresherPill(refresher: RefresherState, positionMs: () -> Long, onLeave: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier) {
        PromptPill(
            Icons.Filled.SkipNext,
            "Refresher · Go to episode ${refresher.then}",
            onLeave,
            progress = { Refresher.progress(refresher.scenes, positionMs()) },
        )
    }
}

/** A prompt's button; [progress], read as it's drawn, fills it from the left; [hint] follows the label dimly. */
@Composable
private fun PromptPill(icon: ImageVector, label: String, onClick: () -> Unit, enabled: Boolean = true, progress: () -> Float = { 0f }, hint: String? = null) {
    Surface(onClick = onClick, enabled = enabled, color = Floating, contentColor = OnVideo, shape = RoundedCornerShape(50), border = FloatingBorder) {
        Row(
            Modifier.drawBehind { drawRect(Color.White.copy(alpha = 0.16f), size = Size(size.width * progress(), size.height)) }
                .heightIn(min = 48.dp).padding(start = 16.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, modifier = Modifier.size(20.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp))
            if (hint != null) Text(hint, color = OnVideoDim, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/**
 * [content] follows a sideways drag, fading as it goes. Let go past a third of its width, or flung, it leaves that way
 * and [onDismiss] runs; short of that it springs back. A new [key] starts in place again.
 */
@Composable
private fun SwipeAway(key: Any, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    // Plain state, set as the finger moves: only letting go animates, so no late drag step can cut that short.
    var offset by remember(key) { mutableFloatStateOf(0f) }
    val settling = remember { object { var job: Job? = null } }
    var width by remember { mutableIntStateOf(1) }
    val fling = with(LocalDensity.current) { 500.dp.toPx() }
    val dismissed by rememberUpdatedState(onDismiss)
    Box(
        Modifier
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .graphicsLayer {
                translationX = offset
                alpha = 1f - (abs(offset) / width).coerceIn(0f, 1f)
            }
            .draggable(
                rememberDraggableState { delta -> offset += delta },
                Orientation.Horizontal,
                // Caught again while it settles: it follows the finger.
                onDragStarted = { settling.job?.cancel() },
                onDragStopped = { velocity ->
                    val at = offset
                    // A fling back towards the start keeps it.
                    val away = if (abs(velocity) > fling) velocity * at > 0f else abs(at) > width / 3f
                    val target = if (!away) 0f else if (at > 0f) width.toFloat() else -width.toFloat()
                    settling.job = scope.launch {
                        // Dragged past its own width already, it's out of sight: nothing left to animate.
                        if (!away || abs(at) < width) animate(at, target, initialVelocity = velocity) { value, _ -> offset = value }
                        if (away) dismissed()
                    }
                },
            )
            .semantics { dismiss("Dismiss") { dismissed(); true } },
    ) { content() }
}

/** The skippable part at [positionMs] that hasn't been dealt with yet. */
fun pendingSkip(skips: List<SkipSegment>, positionMs: Long, handled: Set<SkipSegment>): SkipSegment? =
    Chapters.skipAt(skips, positionMs)?.takeIf { it !in handled }

/** What the position decides about the prompts at the bottom. It stays the same through nearly all of a video's ticks. */
internal data class PromptCues(
    val skip: SkipSegment?,
    val inDismissedSkip: Boolean,
    /** The next episode may be offered. */
    val nearEnd: Boolean,
    /** A refresher may be offered. */
    val atStart: Boolean,
    val usualOpening: Boolean,
)

internal fun PlayerChrome.promptCues(skips: List<SkipSegment>) = PromptCues(
    skip = pendingSkip(skips, positionMs, handledSkips),
    inDismissedSkip = inDismissedSkip,
    nearEnd = durationMs > 0 && durationMs - positionMs < NEAR_END_MS,
    atStart = positionMs < Refresher.OFFER_UNTIL_MS,
    usualOpening = UsualOpening.offeredAt(positionMs, skips, openingSkippedFromMs),
)

/** How long before the end the next episode is offered. */
private const val NEAR_END_MS = 90_000L

/** "Chapter 3 of 7 · Part B" for a moment when a new chapter starts. */
@Composable
fun ChapterPopup(text: String?, modifier: Modifier = Modifier) = TopPopup(text, Icons.AutoMirrored.Filled.List, OnVideo, modifier)

/** "Episode 6 completed" for a moment when it counts as watched, in the colour the seek bar turns to. */
@Composable
fun CompletedPopup(text: String?, modifier: Modifier = Modifier) =
    TopPopup(text, Icons.Filled.CheckCircle, completedColor(MaterialTheme.colorScheme.primary), modifier)

/** Green for completed, or gold where the [accent] is a green itself and the change wouldn't show. */
internal fun completedColor(accent: Color): Color {
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(accent.toArgb(), it) }
    return if (hsv[0] in 80f..180f && hsv[1] > 0.15f) Color(0xFFF2CF5B) else Color(0xFF6FD98A)
}

@Composable
private fun TopPopup(text: String?, icon: ImageVector, tint: Color, modifier: Modifier) {
    val last = rememberLast(text)
    AnimatedVisibility(text != null, modifier, enter = QuickShow + slideInVertically(tween(SHOW_MS)) { -it }, exit = QuickHide + slideOutVertically(tween(HIDE_MS)) { -it }) {
        Surface(color = Floating, contentColor = OnVideo, shape = RoundedCornerShape(50)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
                Text(last.orEmpty(), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
fun MessageBar(message: PlayerMessage?, modifier: Modifier = Modifier) {
    AnimatedVisibility(message != null, modifier, enter = QuickRise, exit = QuickHide) {
        val m = message ?: return@AnimatedVisibility
        Surface(color = Floating, contentColor = OnVideo, shape = RoundedCornerShape(12.dp), modifier = Modifier.widthIn(max = 520.dp)) {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(m.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f, fill = false).padding(vertical = 10.dp))
                if (m.action != null && m.onAction != null) {
                    TextButton(onClick = m.onAction) { Text(m.action, color = MaterialTheme.colorScheme.primary) }
                } else {
                    Spacer(Modifier.width(8.dp))
                }
            }
        }
    }
}

/** The running double-tap total, on the side it seeks to. */
@Composable
fun DoubleTapBadge(deltaMs: Long, modifier: Modifier = Modifier) {
    if (deltaMs == 0L) return
    Surface(color = Floating, contentColor = OnVideo, shape = RoundedCornerShape(50), modifier = modifier) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (deltaMs < 0) Icons.Filled.FastRewind else Icons.Filled.FastForward, null)
            Text("${abs(deltaMs) / 1000} s", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** Seek target, brightness, volume or zoom while a gesture lasts. */
@Composable
fun GestureIndicator(feedback: GestureFeedback?, modifier: Modifier = Modifier) {
    val f = feedback ?: return
    Surface(color = Floating, contentColor = OnVideo, shape = RoundedCornerShape(16.dp), modifier = modifier) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when (f) {
                is GestureFeedback.Seek -> {
                    Text(formatClock(f.targetMs), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text(formatDelta(f.deltaMs), color = OnVideoDim, style = MaterialTheme.typography.labelLarge)
                }
                is GestureFeedback.Brightness -> Level(Icons.Filled.BrightnessMedium, "Brightness", f.level)
                is GestureFeedback.Volume -> Level(Icons.AutoMirrored.Filled.VolumeUp, "Volume", f.level)
                is GestureFeedback.Zoom -> {
                    Icon(Icons.Filled.ZoomIn, null)
                    Text("${(f.level * 100).roundToInt()}%", style = MaterialTheme.typography.titleMedium)
                }
                is GestureFeedback.Action -> Text(
                    f.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (f.armed) OnVideo else OnVideoDim,
                    fontWeight = if (f.armed) FontWeight.SemiBold else null,
                )
            }
        }
    }
}

@Composable
private fun Level(icon: ImageVector, label: String, level: Float) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, label)
        LinearProgressIndicator(
            progress = { level.coerceIn(0f, 1f) },
            modifier = Modifier.padding(start = 12.dp).width(120.dp).height(6.dp),
            color = OnVideo,
            trackColor = Color.White.copy(alpha = 0.25f),
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        Text("${(level * 100).roundToInt()}%", modifier = Modifier.padding(start = 12.dp).widthIn(min = 40.dp), textAlign = TextAlign.End, maxLines = 1, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * Over the locked player: on top of everything, so it gets every touch and nothing under it reacts while the screen
 * is wiped. A touch shows the unlock button for a moment ([PlayerActions.showUnlock]); only that button does anything.
 * The touches aren't consumed here: that would cancel the unlock button's own tap.
 */
@Composable
fun LockedOverlay(chrome: PlayerChrome, actions: PlayerActions, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxSize().pointerInput(actions) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                actions.showUnlock()
                do {
                    val event = awaitPointerEvent()
                } while (event.changes.any { it.pressed })
            }
        },
    ) {
        AnimatedVisibility(chrome.unlockShown, Modifier.align(Alignment.Center), enter = QuickShow, exit = QuickHide) {
            // The button is in the middle, not the button and its text together.
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(72.dp).background(Scrim, CircleShape).clip(CircleShape)
                        .clickable(onClickLabel = "Unlock") { actions.unlock() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.LockOpen, "Unlock", tint = OnVideo, modifier = Modifier.size(36.dp))
                }
                Text(
                    "Screen locked · tap to unlock",
                    color = OnVideo,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.offset(y = 60.dp).background(Scrim, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}
