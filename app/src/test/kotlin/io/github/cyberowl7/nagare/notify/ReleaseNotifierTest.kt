package io.github.cyberowl7.nagare.notify

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import io.github.cyberowl7.nagare.core.model.ReleaseAlert
import io.github.cyberowl7.nagare.core.model.Stream
import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.ui.components.AppFormats
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Which release notifications replace each other, and what they offer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ReleaseNotifierTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val shown = shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
    private val settings = AppSettings()

    private fun show(id: Int) = Anime(id, AnimeTitle("Show $id"))
    private fun post(alert: ReleaseAlert) = ReleaseNotifier.post(context, alert, settings, AppFormats.from(settings, context))
    private fun headings() = shown.allNotifications.map { it.extras.getString(Notification.EXTRA_TITLE) }

    @Before fun allow() = shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    @Test
    fun `ready replaces out for the same episode only`() {
        post(ReleaseAlert.Aired(show(1), 3))
        post(ReleaseAlert.Aired(show(1), 4))
        post(ReleaseAlert.Aired(show(2), 3))
        post(ReleaseAlert.Reminder(show(1), 3, airingAtSec = 1_800_000_000))
        assertThat(shown.size()).isEqualTo(4)

        post(ReleaseAlert.Streamable(show(1), 3, STREAM))
        assertThat(shown.size()).isEqualTo(4)
        assertThat(headings()).containsAtLeast("Episode 3 is ready to watch", "Episode 4 is out", "Episode 3 is out")
    }

    @Test
    fun `only an episode that's out can be played`() {
        post(ReleaseAlert.Reminder(show(1), 3, airingAtSec = 1_800_000_000))
        assertThat(shown.allNotifications.single().actions.orEmpty()).isEmpty()
        post(ReleaseAlert.Aired(show(2), 3))
        assertThat(shown.allNotifications.mapNotNull { it.actions }.single()).hasLength(1)
    }

    @Test
    fun `without the permission nothing is posted, and nothing fails`() {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        post(ReleaseAlert.Aired(show(1), 3))
        assertThat(shown.size()).isEqualTo(0)
    }

    private companion object {
        val STREAM = Stream(addonId = "a", addonName = "Addon", source = StreamSource.Torrent("a".repeat(40)), name = "Addon", title = "1080p")
    }
}
