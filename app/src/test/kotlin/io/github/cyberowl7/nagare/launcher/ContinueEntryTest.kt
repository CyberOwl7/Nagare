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
    }

    @Test
    fun `the widget's entries are stored for when the app isn't running`() {
        val entries = listOf(ContinueEntry(1, "One", 2, 1), ContinueEntry(3, "Three", 4, 5))
        assertThat(ContinueStore.read(context)).isEmpty()
        ContinueStore.write(context, entries)
        assertThat(ContinueStore.read(context)).isEqualTo(entries)
    }
}
