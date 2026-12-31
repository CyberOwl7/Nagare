package io.github.cyberowl7.nagare.ui.home

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A page pulled down by the top of its list: far enough goes back, less springs back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PullToDismissTest {
    @get:Rule val compose = createComposeRule()

    private var dismissals = 0

    private fun show(goesBack: Boolean) = compose.setContent {
        PullToDismiss(onDismiss = { dismissals++; goesBack }) {
            LazyColumn(Modifier.fillMaxSize().testTag("list")) { items(50) { Text("Row $it", Modifier.height(48.dp)) } }
        }
    }

    /** Slowly, and held still before letting go, so that only the distance counts. */
    private fun pull(share: Float) {
        compose.onNodeWithTag("list").performTouchInput {
            down(Offset(centerX, 10f))
            repeat(10) { moveBy(Offset(0f, height * share / 10), delayMillis = 50) }
            repeat(5) { moveBy(Offset.Zero, delayMillis = 100) }
            up()
        }
        compose.waitForIdle()
    }

    private fun top() = compose.onNodeWithText("Row 0").getUnclippedBoundsInRoot().top.value

    @Test
    fun `a long pull goes back once and leaves the page where the finger left it`() {
        show(goesBack = true)
        pull(0.5f)
        assertThat(dismissals).isEqualTo(1)
        assertThat(top()).isGreaterThan(0f)
    }

    @Test
    fun `a short pull springs back`() {
        show(goesBack = true)
        pull(0.1f)
        assertThat(dismissals).isEqualTo(0)
        assertThat(top()).isWithin(0.5f).of(0f)
    }

    @Test
    fun `the page springs back when nothing went back`() {
        show(goesBack = false)
        pull(0.5f)
        assertThat(dismissals).isEqualTo(1)
        assertThat(top()).isWithin(0.5f).of(0f)
    }

    @Test
    fun `scrolling the list down leaves the page in place`() {
        show(goesBack = true)
        compose.onNodeWithTag("list").performTouchInput {
            down(Offset(centerX, height * 0.9f))
            repeat(10) { moveBy(Offset(0f, -height * 0.05f), delayMillis = 50) }
            up()
        }
        compose.waitForIdle()
        assertThat(dismissals).isEqualTo(0)
        assertThat(compose.onRoot().getUnclippedBoundsInRoot().top.value).isEqualTo(0f)
    }
}
