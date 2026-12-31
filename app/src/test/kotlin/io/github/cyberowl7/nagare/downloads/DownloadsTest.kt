package io.github.cyberowl7.nagare.downloads

import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.cyberowl7.nagare.core.data.di.ApplicationScope
import io.github.cyberowl7.nagare.core.data.repo.LibraryRepository
import io.github.cyberowl7.nagare.core.torrent.TorrentEngine
import io.github.cyberowl7.nagare.player.PlaybackRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import javax.inject.Inject

/** Which episodes play from disk, and as which stream. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HiltTestApplication::class)
class DownloadsTest {
    @get:Rule val hilt = HiltAndroidRule(this)

    @Inject lateinit var index: DownloadIndex
    @Inject lateinit var engine: TorrentEngine
    @Inject lateinit var library: LibraryRepository
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    private val a = "a".repeat(40)
    private val b = "b".repeat(40)
    private var onDisk = true
    private val downloads by lazy { Downloads(index, engine, library, isOnDisk = { _, _ -> onDisk }) }

    @Before fun setUp() = hilt.inject()

    @After fun tearDown() = appScope.cancel()

    private fun entry(hash: String, episode: Int, request: PlaybackRequest? = null) =
        DownloadedEpisode(hash, 987_002, episode, "Show · Episode $episode", 1, 1, request)

    private fun request(hash: String, episode: Int) =
        PlaybackRequest(987_002, episode, "Show · Episode $episode", "bt:$hash:4", infoHash = hash, fileIdx = 4)

    @Test
    fun `a downloaded episode plays as it was downloaded, unless its files are gone`() = runBlocking {
        downloads.record(entry(a, 1, request(a, 1)))
        assertThat(downloads.find(987_002, 1, "New title")).isEqualTo(Downloads.Found(request(a, 1).copy(title = "New title"), preferred = true))
        assertThat(downloads.find(987_002, 2, "Show")).isNull()
        onDisk = false
        assertThat(downloads.find(987_002, 1, "Show")).isNull()
    }

    @Test
    fun `another stream played since comes first`() = runBlocking {
        downloads.record(entry(a, 1, request(a, 1)))
        library.rememberStream(987_002, 1, "bt:$b:0")
        assertThat(downloads.find(987_002, 1, "Show")!!.preferred).isFalse()
    }

    @Test
    fun `an older download is found by the stream it was remembered as, and not guessed at`() = runBlocking {
        downloads.record(entry(a, 3))
        assertThat(downloads.find(987_002, 3, "Show")).isNull()
        library.rememberStream(987_002, 3, "bt:$a:7")
        val found = downloads.find(987_002, 3, "Show")!!
        assertThat(found.request.infoHash).isEqualTo(a)
        assertThat(found.request.fileIdx).isEqualTo(7)
        assertThat(found.preferred).isTrue()
    }

    @Test
    fun `an episode downloaded from another torrent leaves the old one to the cache limit`() = runBlocking {
        val dir = io.github.cyberowl7.nagare.core.data.di.DataModule.torrentDir(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        for (h in listOf(a, b)) File(dir, h).mkdirs()
        engine.keepDownload(a)
        engine.keepDownload(b)
        downloads.record(entry(a, 5, request(a, 5)))
        downloads.record(entry(b, 5, request(b, 5)))
        assertThat(File(dir, a).list()).isEmpty()
        assertThat(File(dir, b).list()).isNotEmpty()
    }
}
