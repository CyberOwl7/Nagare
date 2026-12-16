package io.github.cyberowl7.nagare.launcher

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.MainActivity
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ContinueEntryTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `the detail line says how many episodes are left only when there are more`() {
        assertThat(ContinueEntry(1, "Show", 5, behind = 1).detail).isEqualTo("Episode 5")
        assertThat(ContinueEntry(1, "Show", 5, behind = 3).detail).isEqualTo("Episode 5 · 3 left")
    }

    @Test
    fun `tapping one opens the show and plays its next episode`() {
        val intent = ContinueEntry(42, "Show", 5, behind = 1).playIntent(context)
        assertThat(intent.action).isEqualTo(Intent.ACTION_VIEW)
        assertThat(intent.getIntExtra(MainActivity.EXTRA_OPEN_ANIME, -1)).isEqualTo(42)
        assertThat(intent.getIntExtra(MainActivity.EXTRA_PLAY_EPISODE, -1)).isEqualTo(5)
        assertThat(ShowIntents.mayPlay(context, intent)).isTrue()
    }

    @Test
    fun `the two widgets' rows for different shows never compare equal`() {
        // Same request codes are possible (the Continue widget uses the show id), so the intents must differ.
        val continueRow = ContinueEntry(100_021, "Show", 5, behind = 1).playIntent(context)
        val todayRow = ShowIntents.open(context, 21, null, ShowIntents.FROM_TODAY)
        val todaySame = ShowIntents.open(context, 100_021, null, ShowIntents.FROM_TODAY)
        assertThat(continueRow.filterEquals(todayRow)).isFalse()
        assertThat(continueRow.filterEquals(todaySame)).isFalse()
        assertThat(todayRow.filterEquals(todaySame)).isFalse()
    }

    @Test
    fun `another app's intent can open a show but not start an episode`() {
        val forged = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_ANIME, 42)
            .putExtra(MainActivity.EXTRA_PLAY_EPISODE, 5)
        assertThat(ShowIntents.mayPlay(context, forged)).isFalse()
        assertThat(ShowIntents.mayPlay(context, ShowIntents.open(context, 42, null, ShowIntents.FROM_TODAY))).isFalse()
    }

    @Test
    fun `the widget's entries are stored for when the app isn't running`() {
        val entries = listOf(ContinueEntry(1, "One", 2, 1), ContinueEntry(3, "Three", 4, 5))
        assertThat(ContinueStore.read(context)).isEmpty()
        ContinueStore.write(context, entries)
        assertThat(ContinueStore.read(context)).isEqualTo(entries)
    }
}
