package io.github.cyberowl7.nagare.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Test

/**
 * `current()` right after a setter must read what the setter wrote: callers such as the Settings screen's torrent
 * apply (before/after) and Discover's feed edits rely on it. A cached or shared `settings` flow would break this.
 */
class SettingsRepositoryTest {
    /**
     * In memory, like DataStore's own contract (an update is visible to `data` once `updateData` returns). A file-backed
     * one fails on Windows: its write renames a temp file over one a read may still hold open.
     */
    private class MemoryDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val lock = Mutex()
        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            lock.withLock { transform(state.value).also { state.value = it } }
    }

    private fun repo() = SettingsRepository(MemoryDataStore())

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

    @Test
    fun `reminding unmutes a show, and muting ends its reminder`() = runBlocking {
        val settings = repo()
        settings.setAlertsMuted(1, true)
        settings.setShowFlag(ShowFlag.REMIND, listOf(1, 2), on = true)
        assertThat(settings.showFlags.first()).isEqualTo(ShowFlags(remind = setOf(1, 2)))
        settings.setAlertsMuted(1, true)
        assertThat(settings.showFlags.first()).isEqualTo(ShowFlags(remind = setOf(2), muted = setOf(1)))
    }

    @Test
    fun `recent searches keep the latest first, each once, and only a few`() = runBlocking {
        val settings = repo()
        settings.addRecentSearch("  garden ")
        settings.addRecentSearch("iron tide")
        settings.addRecentSearch("Garden")
        settings.addRecentSearch(" ")
        assertThat(settings.recentSearches.first()).containsExactly("Garden", "iron tide").inOrder()
        repeat(20) { settings.addRecentSearch("show $it") }
        assertThat(settings.recentSearches.first()).hasSize(8)
        assertThat(settings.recentSearches.first().first()).isEqualTo("show 19")
        settings.clearRecentSearches()
        assertThat(settings.recentSearches.first()).isEmpty()
    }

    @Test
    fun `the library's order is remembered`() = runBlocking {
        val settings = repo()
        settings.setLibrarySort(LibrarySort.SCORE)
        assertThat(settings.current().librarySort).isEqualTo(LibrarySort.SCORE)
    }
}
