package io.github.cyberowl7.nagare.player

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.backup.AutoBackups
import io.github.cyberowl7.nagare.core.model.ShowPlayback
import io.github.cyberowl7.nagare.core.model.TrackPick
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ShowPlaybackStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val file = File(context.filesDir, "show-playback.json")

    @Test
    fun `a show's choices are kept across restarts, and other shows start blank`() = runTest {
        val store = ShowPlaybackStore(AutoBackups(context))
        assertThat(store.get(7)).isEqualTo(ShowPlayback())
        val audio = TrackPick(language = "ja")
        store.update(7) { it.copy(audio = audio) }
        store.update(7) { it.withDelay("group:subsplease", 300) }

        val again = ShowPlaybackStore(AutoBackups(context)).get(7)
        assertThat(again.audio).isEqualTo(audio)
        assertThat(again.delayFor("group:subsplease")).isEqualTo(300)
        assertThat(again.delayFor("group:other")).isEqualTo(0)
        assertThat(again.updatedAt).isGreaterThan(0)
        assertThat(ShowPlaybackStore(AutoBackups(context)).get(8)).isEqualTo(ShowPlayback())
    }

    @Test
    fun `a change that changes nothing doesn't write the file`() = runTest {
        val store = ShowPlaybackStore(AutoBackups(context))
        store.update(7) { it.copy(subtitlesOff = true) }
        val written = file.readText()
        file.writeText(written.replace("subtitlesOff", "subtitlesOffX"))
        // The same choice again: nothing to save, so the (edited) file stays as it is.
        store.update(7) { it.copy(subtitlesOff = true) }
        assertThat(file.readText()).contains("subtitlesOffX")
    }

    @Test
    fun `an unreadable file is treated as empty`() = runTest {
        file.writeText("not json")
        assertThat(ShowPlaybackStore(AutoBackups(context)).get(7)).isEqualTo(ShowPlayback())
    }
}
