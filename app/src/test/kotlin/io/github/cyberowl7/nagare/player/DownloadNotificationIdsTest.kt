package io.github.cyberowl7.nagare.player

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.notify.DownloadWorker
import org.junit.Test

class DownloadNotificationIdsTest {
    private fun r(anilistId: Int, episode: Int) = PlaybackRequest(anilistId, episode, "t")

    @Test
    fun `episodes get their own notifications`() {
        // These used to share one: ids 100,000 apart, episodes 1,000 apart (long shows).
        val requests = listOf(r(5, 1), r(100_005, 1), r(21, 100), r(21, 1100), r(21, 101), r(200_000, 9999))
        assertThat(requests.map(DownloadWorker::notificationId).toSet()).hasSize(requests.size)
        assertThat(requests.map(DownloadWorker::doneTag).toSet()).hasSize(requests.size)
        // Clear of the release alerts (positive ids) and the streaming service (1).
        assertThat(requests.all { DownloadWorker.notificationId(it) < 0 }).isTrue()
    }
}
