package io.github.cyberowl7.nagare.player

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.text.TextRenderer
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration

/** A real player with an episode and an added subtitle file, whose loads fail or not. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ExternalSubtitleLoadsTest {
    private val episode = Uri.parse("test://episode.wav")
    private val subtitles = Uri.parse("test://subtitles.srt")
    private val files = mutableMapOf(episode to silence())
    /** Hosts that don't answer, and every file asked for. */
    private val down = mutableSetOf<Uri>()
    private val opened = java.util.concurrent.CopyOnWriteArrayList<Uri>()
    private val told = mutableListOf<String>()
    private val loads = ExternalSubtitleLoads(onLoaded = { told += "loaded" }, onBroken = { told += "broken" })
    private val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext<Context>())
        .setRenderersFactory { _, _, _, text, _ -> arrayOf<Renderer>(TextRenderer(text, Looper.getMainLooper())) }
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(DataSource.Factory { Files() })
                .setLoadErrorHandlingPolicy(StreamLoadErrorPolicy({ true }, loads)),
        )
        .build()

    @After fun tearDown() = player.release()

    private fun play() {
        val subtitle = MediaItem.SubtitleConfiguration.Builder(subtitles)
            .setMimeType(MimeTypes.APPLICATION_SUBRIP)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        loads.added(subtitles)
        player.addAnalyticsListener(loads)
        player.setMediaItem(MediaItem.Builder().setUri(episode).setSubtitleConfigurations(listOf(subtitle)).build())
        player.prepare()
        player.play()
    }

    /** Runs the player to the episode's end, or an error. */
    private fun playToEnd(): PlaybackException? {
        play()
        val end = System.nanoTime() + 20_000_000_000
        while (player.playbackState != Player.STATE_ENDED && player.playerError == null) {
            check(System.nanoTime() < end) { "Nothing happened; state ${player.playbackState}" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10)) // the clock only moves here
            Thread.sleep(2)
        }
        return player.playerError
    }

    @Test
    fun `a file that isn't there is told about once, and the episode plays on`() {
        assertThat(playToEnd()).isNull()
        assertThat(told).containsExactly("broken")
    }

    @Test
    fun `a host that's down is given up on soon`() {
        down += subtitles
        assertThat(playToEnd()).isNull()
        assertThat(told).containsExactly("broken")
        assertThat(opened.count { it == subtitles }).isEqualTo(3)
    }

    @Test
    fun `a file that loaded is told about once`() {
        files[subtitles] = "1\n00:00:00,100 --> 00:00:00,200\nHello\n".toByteArray()
        assertThat(playToEnd()).isNull()
        assertThat(told).containsExactly("loaded")
    }

    @Test
    fun `the episode's own error isn't the subtitles'`() {
        files[subtitles] = "1\n00:00:00,100 --> 00:00:00,200\nHello\n".toByteArray()
        files.remove(episode)
        assertThat(playToEnd()).isNotNull()
        assertThat(told).doesNotContain("broken")
    }

    /** Serves [files]; anything else can't be opened. */
    private inner class Files : BaseDataSource(false) {
        private var source: Uri? = null
        private var left = ByteBuffer.allocate(0)

        override fun open(dataSpec: DataSpec): Long {
            opened += dataSpec.uri
            if (dataSpec.uri in down) throw IOException("Connection refused")
            val bytes = files[dataSpec.uri] ?: throw FileNotFoundException("${dataSpec.uri}")
            source = dataSpec.uri
            left = ByteBuffer.wrap(bytes).position(dataSpec.position.toInt()) as ByteBuffer
            return left.remaining().toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (!left.hasRemaining()) return C.RESULT_END_OF_INPUT
            val n = minOf(length, left.remaining())
            left.get(buffer, offset, n)
            return n
        }

        override fun getUri() = source
        override fun close() { source = null }
    }

    private companion object {
        /** A WAV file of ten silent seconds. */
        fun silence(): ByteArray {
            val rate = 8_000
            val data = rate * 2 * 10
            return ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".toByteArray()).putInt(36 + data).put("WAVEfmt ".toByteArray()).putInt(16)
                .putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
                .put("data".toByteArray()).putInt(data).array()
        }
    }
}
