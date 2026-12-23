package io.github.cyberowl7.nagare.player

import android.app.Application
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DirectStreamsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val link = "https://addon.test/resolve/1"
    private val content = ByteArray(1_000) { it.toByte() }

    /** What was asked for, in order: the address and the position. */
    private val asked = mutableListOf<Pair<String, Long>>()

    /** Where the addon's link redirects to now; other files have expired. Null: no connection. */
    private var file: String? = "https://cdn.test/a"
    private var now = 0L
    private val redirects = StreamRedirects { now }

    /** An addon's link that redirects to [file], as DefaultHttpDataSource reports it. */
    private val http = DataSource.Factory {
        object : DataSource {
            private var bytes = ByteArrayDataSource(content)
            private var at: Uri? = null

            override fun open(dataSpec: DataSpec): Long {
                val url = dataSpec.uri.toString()
                asked += url to dataSpec.position
                val target = file ?: throw HttpDataSource.HttpDataSourceException(IOException("offline"), dataSpec, 0, HttpDataSource.HttpDataSourceException.TYPE_OPEN)
                if (url != link && url != target) throw HttpDataSource.InvalidResponseCodeException(403, null, null, emptyMap(), dataSpec, ByteArray(0))
                at = Uri.parse(target)
                bytes = ByteArrayDataSource(content)
                return bytes.open(dataSpec)
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int) = bytes.read(buffer, offset, length)
            override fun getUri() = at
            override fun close() = bytes.close()
            override fun addTransferListener(transferListener: TransferListener) = Unit
        }
    }

    private fun open(position: Long = 0) = redirects.following(http).createDataSource().run { open(DataSpec(Uri.parse(link), position, C.LENGTH_UNSET.toLong())).also { close() } }

    @Test
    fun `a seek goes straight to the file, and by the link again once that has expired`() {
        open()
        open(position = 500)
        assertThat(asked).containsExactly(link to 0L, "https://cdn.test/a" to 500L).inOrder()

        asked.clear()
        file = "https://cdn.test/b"
        assertThat(open(position = 600)).isEqualTo(400)
        assertThat(asked).containsExactly("https://cdn.test/a" to 600L, link to 600L).inOrder()
        assertThat(redirects[link]).isEqualTo("https://cdn.test/b")

        now = 30 * 60_000L
        assertThat(redirects[link]).isNull()
    }

    @Test
    fun `without a connection the link isn't tried as well`() {
        open()
        asked.clear()
        file = null
        val failure = runCatching { open() }.exceptionOrNull()
        assertThat(failure).isInstanceOf(HttpDataSource.HttpDataSourceException::class.java)
        assertThat(asked).hasSize(1)
        assertThat(redirects[link]).isNull()
    }

    @Test
    fun `the next episode's start and end are kept, and asked for once`() {
        val cache = SimpleCache(tmp.root, NoOpCacheEvictor(), StandaloneDatabaseProvider(ApplicationProvider.getApplicationContext()))
        try {
            repeat(2) {
                val length = DirectPreload.fetchEnds(cache, redirects.following(http), link, head = 300, tail = 100) { true }
                assertThat(length).isEqualTo(1_000)
            }
            assertThat(cache.getCachedSpans(link).map { it.position to it.length }).containsExactly(0L to 300L, 900L to 100L)
            assertThat(asked).containsExactly(link to 0L, "https://cdn.test/a" to 900L).inOrder()

            // A file shorter than its start alone has no end to fetch.
            cache.removeResource(link)
            assertThat(DirectPreload.fetchEnds(cache, http, link, head = 5_000, tail = 100) { true }).isEqualTo(1_000)
            assertThat(cache.getCachedSpans(link).sumOf { it.length }).isEqualTo(1_000)
        } finally {
            cache.release()
        }
    }
}
