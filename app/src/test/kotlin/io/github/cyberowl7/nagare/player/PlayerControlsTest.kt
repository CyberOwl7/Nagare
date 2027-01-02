package io.github.cyberowl7.nagare.player

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import io.github.cyberowl7.nagare.core.model.SubtitleText
import io.github.cyberowl7.nagare.core.data.repo.Translation
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.cyberowl7.nagare.core.data.PlayerGestures
import io.github.cyberowl7.nagare.core.data.SideDoubleTap
import io.github.cyberowl7.nagare.core.model.Chapter
import io.github.cyberowl7.nagare.core.model.Scene
import io.github.cyberowl7.nagare.core.model.SkipSegment
import io.github.cyberowl7.nagare.core.model.SkipType
import io.github.cyberowl7.nagare.ui.theme.NagareTheme
import io.github.cyberowl7.nagare.ui.theme.PALETTES
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The player's controls fit, unclipped, from a narrow split-screen window to a tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerControlsTest {
    @get:Rule val compose = createComposeRule()

    private val noop = object : PlayerActions {
        override fun back() = Unit
        override fun togglePlay() = Unit
        override fun seekBy(deltaMs: Long) = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun doubleTapSeek(deltaMs: Long) = Unit
        override fun open(panel: Panel) = Unit
        override fun screenshot() = Unit
        override fun enterPip() = Unit
        override fun playNext() = Unit
        override fun playPrevious() = Unit
        override fun toggleControls() = Unit
        override fun touched() = Unit
        override fun gestureStart(kind: GestureKind) = Unit
        override fun gestureDrag(kind: GestureKind, dx: Float, dy: Float, width: Float, height: Float) = Unit
        override fun gestureEnd(kind: GestureKind) = Unit
        override fun pinch(zoomChange: Float) = Unit
        override fun holdStart() = false
        override val holding = false
        override fun holdEnd() = Unit
        override fun lock() = Unit
        override fun unlock() = Unit
        override fun showUnlock() = Unit
        override fun toggleKeepScreenOn() = Unit
    }

    private val chapters = listOf(
        Chapter(0, 90_000, "Prologue"),
        Chapter(90_000, 180_000, "Opening"),
        Chapter(180_000, 1_300_000, "Part A"),
        Chapter(1_300_000, 1_420_000, "Ending"),
    )

    private fun show(name: String, marked: Boolean = true) {
        val chrome = PlayerChrome().apply {
            isPlaying = true
            positionMs = 125_000
            bufferedMs = 400_000
            durationMs = 1_420_000
        }
        compose.setContent {
            NagareTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF203040))) {
                    Box(Modifier.fillMaxSize().background(ControlsDim))
                    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().topScrim()) {
                        TopBar("Show Title That Is Rather Long · Episode 12", "1080p · Group · 120 seeders", menu = playerMenu(hasChapters = true, hasSources = true, keepScreenOn = false, actions = noop), actions = noop)
                    }
                    CenterControls(chrome, noop, Modifier.align(Alignment.Center))
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().bottomScrim()) {
                        BottomBar(chrome, if (marked) chapters else emptyList(), if (marked) listOf(SkipSegment(SkipType.OPENING, 90_000, 180_000)) else emptyList(), "24 of 310 peers · 5.2 MB/s · 40%", hasNext = true, loadingNext = false, actions = noop)
                    }
                    val place = Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = 116.dp)
                    if (marked) SkipPrompt(SkipSegment(SkipType.OPENING, 90_000, 180_000), { chrome.positionMs }, {}, {}, place) else UsualOpeningPrompt(true, {}, place)
                }
            }
        }
        for (label in listOf("Back 30 seconds", "Back 10 seconds", "Back 5 seconds", "Pause", "Forward 5 seconds", "Forward 10 seconds", "Forward 30 seconds", "Back")) {
            compose.onNodeWithContentDescription(label).assertIsDisplayed()
        }
        compose.onNodeWithText("Skip opening").assertIsDisplayed()
        save(name)
    }

    private fun save(name: String) {
        System.getProperty("nagare.screenshotDir")?.let { dir ->
            compose.waitForIdle()
            File(dir).mkdirs()
            File(dir, "$name.png").outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    @Config(qualifiers = "w891dp-h800dp-xhdpi")
    fun `the tracks panel looks for a faithful translation and lists the others`() {
        val chrome = PlayerChrome()
        var asked = 0
        var picked: Translation? = null
        val fans = Translation("Fans", "", SubtitleText.Format.ASS, timed = true)
        compose.setContent {
            NagareTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF203040))) {
                    SidePanel(visible = true, title = "Audio & subtitles", onDismiss = {}, onBack = null) {
                        tracksPanel(chrome, {}, {}, {}, {}, {}, {}, {}, onFindTranslation = { asked++ }, onPickTranslation = { picked = it })
                    }
                }
            }
        }
        compose.onNodeWithText("Find a more faithful translation").performClick()
        chrome.findingTranslation = true
        compose.onNodeWithText("Looking for a translation…").performClick()
        assertEquals(1, asked)
        chrome.findingTranslation = false
        chrome.translations = listOf(fans, fans.copy(name = "Others · Full Subtitles", timed = false))
        chrome.noTranslation = "None is closer"
        compose.onNodeWithText("None is closer. Other fan", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Fan translation · timing not checked").assertIsDisplayed()
        save("15-player-translations")
        compose.onNodeWithText("Fans").performClick()
        assertEquals(fans, picked)
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-xxhdpi")
    fun `phone in landscape`() {
        show("10-player-phone")
        compose.onNodeWithContentDescription("Audio & subtitles").assertIsDisplayed()
        compose.onNodeWithContentDescription("Save frame").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h560dp-xhdpi")
    fun `narrow window keeps every seek step and folds actions into a menu`() {
        show("11-player-narrow")
        compose.onNodeWithContentDescription("More").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `tablet`() {
        show("12-player-tablet")
        compose.onNodeWithContentDescription("Lock the screen").assertIsDisplayed()
        compose.onNodeWithContentDescription("More").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-xxhdpi")
    fun `seek buttons ring the play button, forward clockwise from the top`() {
        show("13-player-ring")
        fun center(label: String) = compose.onNodeWithContentDescription(label).getUnclippedBoundsInRoot().let {
            Pair((it.left + it.right).value / 2, (it.top + it.bottom).value / 2)
        }
        val (px, py) = center("Pause")
        val back = listOf(5, 10, 30).map { center("Back $it seconds") }
        val forward = listOf(5, 10, 30).map { center("Forward $it seconds") }
        back.forEach { (x, _) -> assertTrue("back steps sit left of play", x < px) }
        forward.forEach { (x, _) -> assertTrue("forward steps sit right of play", x > px) }
        for (side in listOf(back, forward)) {
            assertTrue("5 s above play", side[0].second < py - 1)
            assertTrue("10 s level with play", kotlin.math.abs(side[1].second - py) < 1)
            assertTrue("30 s below play", side[2].second > py + 1)
        }
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-xxhdpi")
    fun `a completed episode turns the seek bar and says so`() {
        val chrome = PlayerChrome().apply {
            positionMs = 1_230_000
            bufferedMs = 1_350_000
            durationMs = 1_420_000
        }
        var completed by mutableStateOf(false)
        var accent = Color.Unspecified
        compose.setContent {
            NagareTheme {
                accent = MaterialTheme.colorScheme.primary
                Box(Modifier.fillMaxSize().background(Color(0xFF203040))) {
                    Box(Modifier.fillMaxSize().background(ControlsDim))
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().bottomScrim()) {
                        BottomBar(chrome, chapters, emptyList(), null, hasNext = true, loadingNext = false, actions = noop, completed = completed)
                    }
                    CompletedPopup("Episode 6 completed".takeIf { completed }, Modifier.align(Alignment.TopCenter).padding(top = 24.dp))
                }
            }
        }
        fun played(bar: String): Color = compose.onNodeWithContentDescription(bar).captureToImage().run { toPixelMap()[width / 2, height / 2] }
        assertEquals(accent, played("Seek bar, 20:30 of 23:40"))
        compose.onNodeWithText("Episode 6 completed").assertDoesNotExist()

        completed = true
        compose.waitForIdle()
        assertEquals(completedColor(accent), played("Seek bar, 20:30 of 23:40, completed"))
        compose.onNodeWithText("Episode 6 completed").assertIsDisplayed()
        save("14-player-completed")
    }

    @Test
    fun `the completed colour differs from every accent`() {
        for (theme in PALETTES.values) for (tones in listOf(theme.light, theme.dark)) {
            val accent = tones.accent
            val completed = completedColor(accent)
            val apart = listOf(accent.red - completed.red, accent.green - completed.green, accent.blue - completed.blue).sumOf { kotlin.math.abs(it).toDouble() }
            assertTrue("$accent looks like $completed", apart > 0.3)
        }
    }

    @Test
    fun `locked player ignores touches until its unlock button is tapped`() {
        val chrome = PlayerChrome().apply { locked = true }
        val calls = mutableListOf<String>()
        val actions = object : PlayerActions by noop {
            override fun togglePlay() { calls += "togglePlay" }
            override fun showUnlock() { calls += "showUnlock"; chrome.unlockShown = true }
            override fun unlock() { calls += "unlock"; chrome.locked = false }
        }
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                CenterControls(chrome, actions, Modifier.align(Alignment.Center))
                LockedOverlay(chrome, actions)
            }
        }
        compose.onNodeWithContentDescription("Play").performClick()
        compose.waitForIdle()
        assertEquals(listOf("showUnlock"), calls)
        compose.onNodeWithContentDescription("Unlock").performClick()
        assertEquals("unlock", calls.last())
        assertTrue("nothing under the lock reacted", "togglePlay" !in calls)
    }

    @Test
    fun `a skip prompt swiped sideways goes, a short drag leaves it, a tap still skips`() {
        val segment = SkipSegment(SkipType.ENDING, 90_000, 180_000)
        val chrome = PlayerChrome().apply { positionMs = 100_000 }
        val skipped = mutableListOf<SkipSegment>()
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                SkipPrompt(
                    pendingSkip(listOf(segment), chrome.positionMs, chrome.handledSkips),
                    { chrome.positionMs },
                    onSkip = { skipped += it },
                    onDismiss = chrome::dismissSkip,
                    Modifier.align(Alignment.Center).padding(16.dp),
                )
            }
        }
        val prompt = compose.onNodeWithText("Skip ending")
        prompt.performTouchInput {
            down(center)
            // Slowly, and held before letting go, so it isn't a fling.
            repeat(4) { moveBy(Offset(width / 20f, 0f), delayMillis = 100) }
            advanceEventTime(500)
            up()
        }
        compose.waitForIdle()
        prompt.assertIsDisplayed()
        assertTrue("a short drag dismissed it", chrome.handledSkips.isEmpty())
        prompt.performClick()
        assertEquals(listOf(segment), skipped)

        prompt.performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithText("Skip ending").assertDoesNotExist()
        assertEquals(setOf(segment), chrome.handledSkips)
        assertEquals("a swipe isn't a tap", listOf(segment), skipped)
    }

    @Test
    fun `the position ticking by composes the prompts again only when it changes what they show`() {
        val opening = SkipSegment(SkipType.OPENING, 90_000, 180_000)
        val chrome = PlayerChrome().apply { positionMs = 60_000; durationMs = 1_420_000 }
        var composed = 0
        compose.setContent {
            val cues by remember { derivedStateOf { chrome.promptCues(listOf(opening)) } }
            SkipPrompt(cues.skip, { chrome.positionMs }, {}, {})
            SideEffect { composed++ }
        }
        fun tickTo(ms: Long) {
            while (chrome.positionMs < ms) {
                chrome.positionMs += 10_000
                compose.waitForIdle()
            }
        }
        tickTo(80_000)
        assertEquals(1, composed)
        compose.onNodeWithText("Skip opening").assertDoesNotExist()
        tickTo(170_000)
        assertEquals("once, as the opening starts", 2, composed)
        compose.onNodeWithText("Skip opening").assertIsDisplayed()
        tickTo(1_320_000)
        assertEquals("once, as the opening ends", 3, composed)
        tickTo(1_400_000)
        assertEquals("once, near the end", 4, composed)
        assertTrue(chrome.promptCues(listOf(opening)).nearEnd)
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-xxhdpi")
    fun `the refresher is offered, swiped away or taken, and leads on to the episode`() {
        val chrome = PlayerChrome().apply { positionMs = 5_000; durationMs = 1_420_000 }
        var offer by mutableStateOf<Int?>(6)
        var run by mutableStateOf<RefresherState?>(null)
        val calls = mutableListOf<String>()
        compose.setContent {
            NagareTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF203040))) {
                    val place = Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = 32.dp)
                    RefresherPrompt(offer, onStart = { calls += "start" }, onDismiss = { calls += "dismiss"; offer = null }, place)
                    run?.let { RefresherPill(it, { chrome.positionMs }, onLeave = { calls += "leave" }, place) }
                }
            }
        }
        val prompt = compose.onNodeWithText("Refresher of episode 6")
        prompt.assertIsDisplayed()
        save("15-refresher-offer")
        prompt.performClick()
        prompt.performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithText("Refresher of episode 6").assertDoesNotExist()

        run = RefresherState(6, 7, listOf(Scene(0, 10_000), Scene(100_000, 110_000)))
        chrome.positionMs = 105_000
        compose.waitForIdle()
        save("16-refresher-playing")
        compose.onNodeWithText("Refresher · Go to episode 7").performClick()
        assertEquals(listOf("start", "dismiss", "leave"), calls)
    }

    @Test
    fun `only an ending swiped away counts as being watched, not a skipped one`() {
        val ending = SkipSegment(SkipType.ENDING, 90_000, 180_000)
        // Skipped, in a video as long as the ending: playback lands half a second before its end.
        val chrome = PlayerChrome().apply { handledSkips = setOf(ending); positionMs = 179_500 }
        assertTrue("a skipped ending holds back the next episode", !chrome.inDismissedSkip)
        chrome.dismissSkip(ending)
        assertTrue(chrome.inDismissedSkip)
        chrome.positionMs = 180_000
        assertTrue(!chrome.inDismissedSkip)
    }

    @Test
    fun `double tapping a side seeks 5 s, or 10 s when set so`() {
        val seeks = mutableListOf<Long>()
        val actions = object : PlayerActions by noop {
            override fun doubleTapSeek(deltaMs: Long) { seeks += deltaMs }
        }
        var gestures by mutableStateOf(PlayerGestures())
        compose.setContent { Box(Modifier.fillMaxSize().testTag("video").playerGestures(actions, gestures)) }
        fun tapSides() = compose.onNodeWithTag("video").run {
            performTouchInput { doubleClick(Offset(width * 0.1f, centerY)) }
            performTouchInput { doubleClick(Offset(width * 0.9f, centerY)) }
        }
        tapSides()
        gestures = PlayerGestures(sideDoubleTap = SideDoubleTap.SEEK_10)
        compose.waitForIdle()
        tapSides()
        assertEquals(listOf(-5_000L, 5_000L, -10_000L, 10_000L), seeks)
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-xxhdpi")
    fun `an unmarked opening's button fits beside the seek buttons`() = show("17-player-usual-opening", marked = false).also {
        val button = compose.onNodeWithText("Skip opening").getUnclippedBoundsInRoot()
        val ring = compose.onNodeWithContentDescription("Forward 10 seconds").getUnclippedBoundsInRoot()
        assertTrue("over the seek buttons", button.left > ring.right)
    }

    /** What a tap does, by when: hiding at once, showing once no second tap came, and a double tap never both. */
    @Test
    fun `a tap hides the controls at once, shows them after a short wait, and a double tap only seeks`() {
        val chrome = PlayerChrome()
        val seeks = mutableListOf<Long>()
        val actions = object : PlayerActions by noop {
            override fun toggleControls() { chrome.controlsVisible = !chrome.controlsVisible }
            override fun hideControls() = chrome.controlsVisible.also { chrome.controlsVisible = false }
            override fun doubleTapSeek(deltaMs: Long) { seeks += deltaMs }
        }
        compose.setContent { PlayerTouchArea(actions, PlayerGestures(), Modifier.fillMaxSize().testTag("video")) }
        compose.mainClock.autoAdvance = false
        val video = compose.onNodeWithTag("video")
        fun wait(ms: Long) = compose.mainClock.advanceTimeBy(ms)
        fun tap() = video.performTouchInput { down(Offset(width * 0.9f, centerY)); advanceEventTime(40); up() }

        tap()
        wait(32)
        assertTrue("still up just after the tap", !chrome.controlsVisible)
        wait(600)
        assertTrue("the same tap brought them back", !chrome.controlsVisible)

        tap()
        wait(100)
        assertTrue("shown before a second tap could come", !chrome.controlsVisible)
        wait(DOUBLE_TAP_MS)
        assertTrue("not shown in time", chrome.controlsVisible)

        // Up: the first tap hides them, the second seeks, and they stay away.
        tap()
        wait(100)
        tap()
        wait(600)
        assertEquals(listOf(5_000L), seeks)
        assertTrue(!chrome.controlsVisible)

        // Hidden: a double tap doesn't show them.
        tap()
        wait(100)
        tap()
        wait(600)
        assertEquals(listOf(5_000L, 5_000L), seeks)
        assertTrue(!chrome.controlsVisible)
    }

    @Test
    fun `touch and hold plays faster and leaves the controls as they are`() {
        val chrome = PlayerChrome()
        val calls = mutableListOf<String>()
        val actions = object : PlayerActions by noop {
            override fun hideControls() = chrome.controlsVisible.also { chrome.controlsVisible = false }
            override fun holdStart(): Boolean { calls += "start"; return true }
            override fun holdEnd() { calls += "end" }
        }
        compose.setContent { PlayerTouchArea(actions, PlayerGestures(holdSpeed = 2f), Modifier.fillMaxSize().testTag("video")) }
        compose.onNodeWithTag("video").performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(listOf("start", "end"), calls)
        assertTrue(chrome.controlsVisible)
    }

    @Test
    fun `a cut-out on one side keeps both sides clear, so the middle stays the middle`() {
        val density = Density(2f)
        val cutout = WindowInsets(left = 40.dp, top = 10.dp)
        val bars = EvenInsets(cutout, vertical = false)
        for (direction in LayoutDirection.entries) {
            assertEquals(80, bars.getLeft(density, direction))
            assertEquals(80, bars.getRight(density, direction))
        }
        assertEquals(20 to 0, bars.getTop(density) to bars.getBottom(density))
        val middle = EvenInsets(cutout, vertical = true)
        assertEquals(20 to 20, middle.getTop(density) to middle.getBottom(density))
    }

    private fun assertCentred(node: SemanticsNodeInteraction) {
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        val at = node.getUnclippedBoundsInRoot()
        assertEquals(screen.right.value / 2, (at.left + at.right).value / 2, 0.5f)
        assertEquals(screen.bottom.value / 2, (at.top + at.bottom).value / 2, 0.5f)
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-xxhdpi")
    fun `the unlock button is in the very middle`() {
        val chrome = PlayerChrome().apply { locked = true; unlockShown = true }
        compose.setContent { NagareTheme { Box(Modifier.fillMaxSize().background(Color(0xFF203040))) { LockedOverlay(chrome, noop) } } }
        assertCentred(compose.onNode(hasClickAction()))
        save("18-player-locked")
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-xxhdpi")
    fun `the spinner is in the very middle, with the controls and without`() {
        var bar by mutableStateOf(false)
        // The spinner turns for ever: the clock only moves when told.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NagareTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF203040))) {
                    if (bar) CenterControls(PlayerChrome().apply { buffering = true }, noop, Modifier.align(Alignment.Center))
                    BufferingStatus("Buffering · 12 MB ready\n24 of 310 peers (120 seeders, 190 leechers) · 5.2 MB/s", underBar = bar, slow = false)
                }
            }
        }
        compose.mainClock.advanceTimeBy(300)
        val spinner = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
        assertCentred(compose.onNode(spinner, useUnmergedTree = true))
        save("19-player-buffering")
        bar = true
        Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeBy(300)
        assertCentred(compose.onNode(spinner, useUnmergedTree = true))
        val note = compose.onNodeWithText("Buffering", substring = true).getUnclippedBoundsInRoot()
        assertTrue("over the seek buttons", note.bottom <= compose.onNodeWithContentDescription("Forward 5 seconds").getUnclippedBoundsInRoot().top)
        save("20-player-buffering-controls")
    }
}
