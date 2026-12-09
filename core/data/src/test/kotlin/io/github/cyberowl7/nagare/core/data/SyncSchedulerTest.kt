package io.github.cyberowl7.nagare.core.data

import androidx.work.ExistingWorkPolicy
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.db.EpisodeProgressEntity
import io.github.cyberowl7.nagare.core.data.repo.ActivityRepository
import io.github.cyberowl7.nagare.core.data.sync.SyncScheduler
import kotlinx.coroutines.runBlocking
import org.junit.Test

class SyncSchedulerTest {
    private val enqueued = mutableListOf<ExistingWorkPolicy>()
    private val scheduler = SyncScheduler { error("no WorkManager in this test") }.also { it.enqueue = { p -> enqueued += p } }

    @Test
    fun `requests while idle replace the pending sync, so bursts coalesce`() {
        scheduler.requestSync()
        scheduler.requestSync()
        assertThat(enqueued).containsExactly(ExistingWorkPolicy.REPLACE, ExistingWorkPolicy.REPLACE)
    }

    @Test
    fun `requests during a sync don't cancel it and queue one more after it`() = runBlocking {
        scheduler.whileSyncing {
            scheduler.requestSync()
            scheduler.requestSync()
            assertThat(enqueued).isEmpty()
        }
        assertThat(enqueued).containsExactly(ExistingWorkPolicy.APPEND_OR_REPLACE)
        scheduler.whileSyncing { }
        assertThat(enqueued).hasSize(1) // nothing new asked: no extra sync
    }

    @Test
    fun `overlapping syncs keep requests from replacing the one still running`() = runBlocking<Unit> {
        scheduler.whileSyncing { // the one-time sync
            scheduler.whileSyncing { } // the periodic one, finishing first
            scheduler.requestSync()
            assertThat(enqueued).isEmpty()
        }
        assertThat(enqueued).containsExactly(ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    @Test
    fun `the activity feed ignores playback progress finer than a minute`() {
        val a = listOf(EpisodeProgressEntity(1, 2, positionMs = 61_000, durationMs = 1_400_000, watched = false, updatedAt = 120_000))
        assertThat(ActivityRepository.sameForFeed(a, listOf(a[0].copy(positionMs = 66_000, updatedAt = 125_000)))).isTrue()
        assertThat(ActivityRepository.sameForFeed(a, listOf(a[0].copy(positionMs = 121_000, updatedAt = 185_000)))).isFalse()
        assertThat(ActivityRepository.sameForFeed(a, listOf(a[0].copy(watched = true)))).isFalse()
        // What decides in progress or finished counts within the minute too.
        assertThat(ActivityRepository.sameForFeed(a, listOf(a[0].copy(durationMs = 1_420_000)))).isFalse()
        val start = listOf(a[0].copy(positionMs = 0))
        assertThat(ActivityRepository.sameForFeed(start, listOf(a[0].copy(positionMs = 4_000)))).isFalse()
        val nearEnd = listOf(a[0].copy(positionMs = 1_150_000, durationMs = 1_380_000))
        assertThat(ActivityRepository.sameForFeed(nearEnd, listOf(nearEnd[0].copy(positionMs = 1_190_000)))).isFalse()
        // By the user's threshold: 941 s and 959 s of 1000 s lie on either side of 95 %, not of 85 %.
        val late = listOf(a[0].copy(positionMs = 941_000, durationMs = 1_000_000))
        val later = listOf(late[0].copy(positionMs = 959_000))
        assertThat(ActivityRepository.sameForFeed(late, later)).isTrue()
        assertThat(ActivityRepository.sameForFeed(late, later, threshold = 0.95f)).isFalse()
    }
}
