package io.github.cyberowl7.nagare.player

import io.github.cyberowl7.nagare.ui.components.HintIconButton
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Bedtime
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
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.cyberowl7.nagare.core.data.PlayerGestures
import io.github.cyberowl7.nagare.core.data.SideDoubleTap
import io.github.cyberowl7.nagare.core.data.SideSwipe
import io.github.cyberowl7.nagare.core.data.UpDownSwipe
import io.github.cyberowl7.nagare.core.model.Chapter
import io.github.cyberowl7.nagare.core.model.Chapters
import io.github.cyberowl7.nagare.core.model.SkipSegment
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** The side panels the player opens. */
enum class Panel { NONE, TRACKS, SUBTITLE_STYLE, PLAYBACK, GESTURES, CHAPTERS, SOURCES, SLEEP, MORE }

/** A short message at the bottom ("Frame saved"), optionally with one action. */
data class PlayerMessage(val text: String, val action: String? = null, val onAction: (() -> Unit)? = null, val id: Long = System.nanoTime())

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
    var onlineSubtitles by mutableStateOf<List<io.github.cyberowl7.nagare.core.model.SubtitleLink>?>(null)
    var findingSubtitles by mutableStateOf(false)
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
    /** Skip prompts the user closed, or that auto-skip already used. */
    var handledSkips by mutableStateOf(emptySet<SkipSegment>())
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
    fun skip(segment: SkipSegment)
    fun toggleControls()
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
private val OnVideo = Color.White
private val OnVideoDim = Color.White.copy(alpha = 0.72f)

/** Space between the bars and the screen's edges (inside the safe area), so corner buttons are easy to reach. */
val ControlsEdge = 16.dp

/**
 * Taps, double taps and swipes on the video, each as [g] sets it (swipes only with [PlayerGestures.swipes]). A tap shows or hides
 * the controls; a double tap on the left or right third seeks 10 s or changes episode, in the middle it plays or
 * pauses; touch and hold plays faster while held. Swipes: sideways, and up and down on each half ([swipeKind]); two
 * fingers zoom.
 */
fun Modifier.playerGestures(actions: PlayerActions, g: PlayerGestures): Modifier = this
    .pointerInput(g.sideDoubleTap, g.middleDoubleTapPlays, g.holdSpeed) {
        val sides = g.sideDoubleTap != SideDoubleTap.OFF
        val hold = g.holdSpeed > 0f
        detectTapGestures(
            onPress = {
                if (hold) {
                    tryAwaitRelease()
                    actions.holdEnd()
                }
            },
            // When hold can't act (paused), the long press does what a tap would.
            onLongPress = if (hold) { _ -> if (!actions.holdStart()) actions.toggleControls() } else null,
            onTap = { actions.toggleControls() },
            // With no double taps at all, a single tap answers at once instead of waiting to see if a second comes.
            onDoubleTap = if (!sides && !g.middleDoubleTapPlays) null else { at ->
                val third = size.width / 3f
                val side = when {
                    at.x < third -> -1
                    at.x > 2 * third -> 1
                    else -> 0
                }
                when {
                    side == 0 -> if (g.middleDoubleTapPlays) actions.togglePlay()
                    g.sideDoubleTap == SideDoubleTap.SEEK -> actions.doubleTapSeek(side * 10_000L)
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

/** One of the player's actions in the top bar or its More panel. */
data class PlayerMenuAction(val label: String, val icon: ImageVector, val run: () -> Unit)

/** The player's actions, in top-bar order. */
fun playerMenu(hasChapters: Boolean, hasSources: Boolean, keepScreenOn: Boolean, actions: PlayerActions, sleepOn: Boolean = false) = listOfNotNull(
    PlayerMenuAction("Lock the screen", Icons.Filled.Lock) { actions.lock() },
    PlayerMenuAction("Audio & subtitles", Icons.Filled.Subtitles) { actions.open(Panel.TRACKS) },
    PlayerMenuAction("Chapters", Icons.AutoMirrored.Filled.List) { actions.open(Panel.CHAPTERS) }.takeIf { hasChapters },
    PlayerMenuAction("Save frame", Icons.Filled.PhotoCamera) { actions.screenshot() },
    PlayerMenuAction("Sources", Icons.Filled.Layers) { actions.open(Panel.SOURCES) }.takeIf { hasSources },
    PlayerMenuAction("Picture in picture", Icons.Filled.PictureInPictureAlt) { actions.enterPip() },
    PlayerMenuAction(
        if (keepScreenOn) "Screen stays on" else "Screen sleeps when paused",
        if (keepScreenOn) Icons.Filled.LightMode else Icons.Filled.Bedtime,
    ) { actions.toggleKeepScreenOn() },
    PlayerMenuAction(if (sleepOn) "Sleep timer is on" else "Sleep timer", if (sleepOn) Icons.Filled.Snooze else Icons.Filled.Timer) { actions.open(Panel.SLEEP) },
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


/** Back, title, and the player's [menu] (see [playerMenu]); those that don't fit go into the More panel. */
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
        val shown = if (menu.size <= fit) menu else menu.take(fit - 1)
        val overflow = menu.drop(shown.size)
        Row(verticalAlignment = Alignment.CenterVertically) {
            HintIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", actions::back, tint = OnVideo)
            Column(Modifier.weight(1f).padding(end = 4.dp)) {
                Text(title, color = OnVideo, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrEmpty()) {
                    Text(subtitle, color = OnVideoDim, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            shown.forEach { a -> HintIconButton(a.icon, a.label, a.run, tint = OnVideo) }
            // The rest in a panel over the video (not a separate window: that would bring the system bars back).
            if (overflow.isNotEmpty()) {
                HintIconButton(Icons.Filled.MoreVert, "More", { actions.open(Panel.MORE) }, tint = OnVideo)
            }
        }
    }
}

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
        val step: Dp = (if (minimal) byWidth else minOf(byWidth, byHeight)).coerceIn(40.dp, 56.dp)
        val play: Dp = (step * 1.45f).coerceAtMost(84.dp)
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
                Modifier.align(Alignment.Center).size(play).background(Color.Black.copy(alpha = 0.35f), CircleShape).clickable { actions.togglePlay() },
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
        Icon(icon, label, tint = OnVideo, modifier = Modifier.size(size * 0.62f))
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
) {
    BoxWithConstraints(modifier.fillMaxWidth().padding(start = ControlsEdge, end = ControlsEdge, bottom = 12.dp)) {
        val compact = maxWidth < 520.dp
        Column {
            Timeline(chrome, chapters, skips, actions, Modifier.fillMaxWidth())
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val time = formatClock(chrome.positionMs) + " / " +
                    if (chrome.showRemaining) "−" + formatClock(chrome.durationMs - chrome.positionMs) else formatClock(chrome.durationMs)
                Text(
                    time,
                    color = OnVideo,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    modifier = Modifier.clickable { chrome.showRemaining = !chrome.showRemaining; actions.touched() }.padding(vertical = 8.dp, horizontal = 4.dp),
                )
                val chapter = Chapters.at(chapters, chrome.positionMs)
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    if (chapter != null && chapter.title.isNotBlank()) {
                        TextButton(onClick = { actions.open(Panel.CHAPTERS) }) {
                            Text(chapter.title, color = OnVideoDim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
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
                if (hasNext) {
                    FilledTonalButton(onClick = actions::playNext, enabled = !loadingNext) {
                        Icon(Icons.Filled.SkipNext, null)
                        if (!compact || loadingNext) Text(if (loadingNext) "Loading…" else "Next", modifier = Modifier.padding(start = 4.dp))
                    }
                }
            }
        }
    }
}

fun speedLabel(speed: Float): String = (if (speed == speed.toInt().toFloat()) "${speed.toInt()}" else "%.2f".format(speed).trimEnd('0')) + "×"

/**
 * The seek bar: what's played, what's buffered, skippable parts tinted, gaps at chapter starts. Drag or tap to
 * seek; while dragging, a bubble shows the time and chapter there.
 */
@Composable
fun Timeline(chrome: PlayerChrome, chapters: List<Chapter>, skips: List<SkipSegment>, actions: PlayerActions, modifier: Modifier = Modifier) {
    val duration = chrome.durationMs
    var scrubbing by remember { mutableStateOf<Long?>(null) }
    var widthPx by remember { mutableFloatStateOf(1f) }
    val primary = MaterialTheme.colorScheme.primary
    val skipTint = MaterialTheme.colorScheme.tertiary
    val density = LocalDensity.current
    fun at(x: Float): Long = if (duration <= 0) 0 else ((x / widthPx).coerceIn(0f, 1f) * duration).toLong()
    Box(modifier.padding(horizontal = 12.dp)) {
        val shown = scrubbing ?: chrome.positionMs
        Canvas(
            Modifier.fillMaxWidth().height(32.dp)
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .semantics { contentDescription = "Seek bar, ${formatClock(shown)} of ${formatClock(duration)}" }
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
            val h = (if (scrubbing != null) 6.dp else 4.dp).toPx()
            val y = size.height / 2 - h / 2
            val r = CornerRadius(h / 2, h / 2)
            fun x(ms: Long) = if (duration <= 0) 0f else (ms.toFloat() / duration).coerceIn(0f, 1f) * size.width
            drawRoundRect(Color.White.copy(alpha = 0.25f), Offset(0f, y), Size(size.width, h), r)
            drawRoundRect(Color.White.copy(alpha = 0.45f), Offset(0f, y), Size(x(chrome.bufferedMs), h), r)
            skips.forEach { s -> drawRect(skipTint.copy(alpha = 0.7f), Offset(x(s.startMs), y), Size(x(s.endMs) - x(s.startMs), h)) }
            drawRoundRect(primary, Offset(0f, y), Size(x(shown), h), r)
            // Chapter starts: a small gap in the bar.
            val gap = 2.dp.toPx()
            chapters.forEach { c -> if (c.startMs > 0) drawRect(Color.Black, Offset(x(c.startMs) - gap / 2, y - 1), Size(gap, h + 2)) }
            val thumb = (if (scrubbing != null) 9.dp else 7.dp).toPx()
            drawCircle(primary, thumb, Offset(x(shown), size.height / 2))
        }
        scrubbing?.let { ms ->
            val chapter = Chapters.at(chapters, ms)?.title?.takeIf { it.isNotBlank() }
            val xDp = with(density) { (if (duration > 0) ms.toFloat() / duration * widthPx else 0f).toDp() }
            Surface(
                color = Color.Black.copy(alpha = 0.85f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.offset { IntOffset((xDp - 48.dp).coerceAtLeast(0.dp).roundToPx(), (-44).dp.roundToPx()) },
            ) {
                Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(formatClock(ms), color = OnVideo, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    if (chapter != null) Text(chapter, color = OnVideoDim, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp))
                }
            }
        }
    }
}

/** The gradient scrims behind the top and bottom bars. */
fun Modifier.topScrim() = background(Brush.verticalGradient(listOf(Scrim, Color.Transparent)))
fun Modifier.bottomScrim() = background(Brush.verticalGradient(listOf(Color.Transparent, Scrim)))

/** "Skip opening" while inside a skippable part; stays up when the controls are hidden. */
@Composable
fun SkipPrompt(segment: SkipSegment?, positionMs: Long, onSkip: (SkipSegment) -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(segment != null, modifier, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
        val s = segment ?: return@AnimatedVisibility
        Surface(
            onClick = { onSkip(s) },
            color = Color.White,
            contentColor = Color.Black,
            shape = RoundedCornerShape(12.dp),
            shadowElevation = 4.dp,
        ) {
            Column(Modifier.width(168.dp)) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.FastForward, null, modifier = Modifier.size(20.dp))
                    Text("Skip ${s.type.label}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp))
                }
                val progress = ((positionMs - s.startMs).toFloat() / (s.endMs - s.startMs)).coerceIn(0f, 1f)
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(3.dp), color = Color.Black, trackColor = Color.Black.copy(alpha = 0.15f))
            }
        }
    }
}

/** The skippable part at [positionMs] that hasn't been dealt with yet. */
fun pendingSkip(skips: List<SkipSegment>, positionMs: Long, handled: Set<SkipSegment>): SkipSegment? =
    Chapters.skipAt(skips, positionMs)?.takeIf { it !in handled }

/** "Chapter 3 of 7 · Part B" for a moment when a new chapter starts. */
@Composable
fun ChapterPopup(text: String?, modifier: Modifier = Modifier) {
    AnimatedVisibility(text != null, modifier, enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
        Surface(color = Color.Black.copy(alpha = 0.75f), contentColor = OnVideo, shape = RoundedCornerShape(50)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.List, null, modifier = Modifier.size(18.dp))
                Text(text.orEmpty(), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
fun MessageBar(message: PlayerMessage?, modifier: Modifier = Modifier) {
    AnimatedVisibility(message != null, modifier, enter = fadeIn() + slideInVertically { it }, exit = fadeOut()) {
        val m = message ?: return@AnimatedVisibility
        Surface(color = Color(0xFF2A2A2E), contentColor = OnVideo, shape = RoundedCornerShape(12.dp), modifier = Modifier.widthIn(max = 520.dp)) {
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
    Surface(color = Color.Black.copy(alpha = 0.5f), contentColor = OnVideo, shape = RoundedCornerShape(50), modifier = modifier) {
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
    Surface(color = Color.Black.copy(alpha = 0.65f), contentColor = OnVideo, shape = RoundedCornerShape(16.dp), modifier = modifier) {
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
        )
        Text("${(level * 100).roundToInt()}%", modifier = Modifier.padding(start = 12.dp).width(44.dp), style = MaterialTheme.typography.labelLarge)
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
        AnimatedVisibility(chrome.unlockShown, Modifier.align(Alignment.Center), enter = fadeIn(), exit = fadeOut()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
                    modifier = Modifier.padding(top = 8.dp).background(Scrim, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}
