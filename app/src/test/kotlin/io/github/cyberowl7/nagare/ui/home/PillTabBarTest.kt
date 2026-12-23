package io.github.cyberowl7.nagare.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The bar's highlight sits behind the entry that's selected, not the first one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PillTabBarTest {
    @get:Rule val compose = createComposeRule()

    private val items = listOf(PillItem(Icons.Filled.Explore, "Discover"), PillItem(Icons.Filled.Home, "Activity"), PillItem(Icons.Filled.VideoLibrary, "Library"))

    /** Whether the highlight is drawn just inside the entry [label]'s side padding (its node is the whole tab: the clickable merges the icon in). */
    private fun highlighted(label: String): Boolean {
        val bounds = compose.onNodeWithContentDescription(label).getUnclippedBoundsInRoot()
        val image = compose.onRoot().captureToImage()
        val density = compose.density.density
        val x = ((bounds.left + 6.dp).value * density).toInt()
        val y = (((bounds.top + bounds.bottom) / 2).value * density).toInt()
        return image.toPixelMap()[x, y].toArgb() == Color.Red.toArgb()
    }

    @Test
    fun `the highlight follows the selected entry`() {
        var selected by mutableIntStateOf(0)
        compose.setContent {
            MaterialTheme(colorScheme = lightColorScheme(primaryContainer = Color.Red)) {
                PillTabBar(items, selected, { selected = it }, position = { selected.toFloat() }, showLabels = false)
            }
        }
        compose.waitForIdle()
        assertThat(highlighted("Discover")).isTrue()
        assertThat(highlighted("Library")).isFalse()
        selected = 2
        compose.waitForIdle()
        assertThat(highlighted("Library")).isTrue()
        assertThat(highlighted("Discover")).isFalse()
    }

    @Test
    fun `a strip too long for the screen brings the selected list into view`() {
        val lists = listOf("Watching", "Planning", "Completed", "Paused", "Dropped", "Rewatching").map { StripItem(it, count = 12) }
        var selected by mutableIntStateOf(0)
        compose.setContent {
            Box(Modifier.width(236.dp)) { TabStrip(lists, selected, { selected = it }, position = { selected.toFloat() }) }
        }
        assertThat(compose.onNodeWithText("Rewatching").getUnclippedBoundsInRoot().left.value).isAtLeast(236f)
        selected = lists.lastIndex
        compose.waitForIdle()
        val last = compose.onNodeWithText("Rewatching").getUnclippedBoundsInRoot()
        assertThat(last.left.value).isAtLeast(0f)
        assertThat(last.right.value).isAtMost(236.5f)
    }
}
