package io.github.cyberowl7.nagare.downloads

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DownloadTagsTest {
    @Test
    fun `a download's tags give back its show, episode and title`() {
        val tags = DownloadTags.of(21, 7, "One Piece · Episode 7: A: B").toSet() + "episode-download-manual"
        assertThat(DownloadTags.read(tags)).isEqualTo(DownloadTags.Tagged(21, 7, "One Piece · Episode 7: A: B"))
    }

    @Test
    fun `downloads queued before tagging are unnamed`() {
        assertThat(DownloadTags.read(setOf("episode-download", "io.github.cyberowl7.nagare.notify.DownloadWorker"))).isNull()
    }
}
