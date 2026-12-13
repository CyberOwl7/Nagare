package io.github.cyberowl7.nagare.core.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * `current()` right after a setter must read what the setter wrote: callers such as the Settings screen's torrent
 * apply (before/after) and Discover's feed edits rely on it. A cached or shared `settings` flow would break this.
 */
class SettingsRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After fun tearDown() = scope.cancel()

    private fun repo() = SettingsRepository(
        PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("settings.preferences_pb").also { it.delete() } },
    )

    @Test
    fun `current reads a setting back right after it is set`() = runBlocking {
        val settings = repo()
        assertThat(settings.current().torrent.maxConnections).isEqualTo(AppSettings().torrent.maxConnections)
        repeat(20) { i ->
            settings.setMaxConnections(100 + i)
            assertThat(settings.current().torrent.maxConnections).isEqualTo(100 + i)
            settings.setSeekStepSeconds(1 + i)
            assertThat(settings.current().seekStepSeconds).isEqualTo(1 + i)
        }
    }
}
