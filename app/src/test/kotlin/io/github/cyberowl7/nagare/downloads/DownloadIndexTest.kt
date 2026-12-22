package io.github.cyberowl7.nagare.downloads

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.backup.AutoBackups
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DownloadIndexTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    private fun entry(hash: Char, episode: Int) =
        DownloadedEpisode(hash.toString().repeat(40), 7, episode, "Show · Episode $episode", 1_000L * episode, 100L + episode)

    @Test
    fun `episodes are recorded once each, kept in a file, and forgotten with their torrent`() = runTest {
        val index = DownloadIndex(AutoBackups(context))
        assertThat(index.entries.first()).isEmpty()
        index.record(entry('a', 1))
        index.record(entry('a', 2))
        // The same episode downloaded again (another release) replaces the older entry.
        index.record(entry('b', 2))
        assertThat(index.entries.first()).containsExactly(entry('a', 1), entry('b', 2)).inOrder()

        // Read back from the file by a new instance (the app started again).
        assertThat(DownloadIndex(AutoBackups(context)).entries.first()).containsExactly(entry('a', 1), entry('b', 2)).inOrder()

        index.remove("a".repeat(40), 7, 1)
        assertThat(index.entries.first()).containsExactly(entry('b', 2))
        index.prune { it != "b".repeat(40) }
        assertThat(index.entries.first()).isEmpty()
        assertThat(DownloadIndex(AutoBackups(context)).entries.first()).isEmpty()
    }
}
