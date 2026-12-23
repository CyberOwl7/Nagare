package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SyncMergeTest {
    private val local = LibraryEntry(1, ListStatus.CURRENT, 5, updatedAt = 10)
    private val remote = LibraryEntry(1, ListStatus.CURRENT, 3, updatedAt = 5)

    @Test
    fun `pending local change wins`() {
        assertThat(SyncMerge.merge(local, remote, localHasPendingChange = true, localWasEverSynced = true))
            .isEqualTo(SyncMerge.Result.KeepLocalAndPush(local))
    }

    @Test
    fun `remote wins for synced entries`() {
        assertThat(SyncMerge.merge(local, remote, false, true)).isEqualTo(SyncMerge.Result.UseRemote(remote))
        assertThat(SyncMerge.merge(null, remote, false, false)).isEqualTo(SyncMerge.Result.UseRemote(remote))
        assertThat(SyncMerge.merge(local, null, false, true)).isEqualTo(SyncMerge.Result.DeleteLocal)
    }

    @Test
    fun `never synced entries keep the larger progress`() {
        assertThat(SyncMerge.merge(local, remote, false, false)).isEqualTo(SyncMerge.Result.KeepLocalAndPush(local))
        val ahead = remote.copy(progress = 9)
        assertThat(SyncMerge.merge(local, ahead, false, false)).isEqualTo(SyncMerge.Result.UseRemote(ahead))
        assertThat(SyncMerge.merge(local, null, false, false)).isEqualTo(SyncMerge.Result.KeepLocalAndPush(local))
    }

    @Test
    fun `never synced entries with the same progress keep the last change`() {
        val rated = LibraryEntry(1, ListStatus.CURRENT, 3, score = 9.0, updatedAt = 10)
        assertThat(SyncMerge.merge(rated, remote, localHasPendingChange = true, localWasEverSynced = false))
            .isEqualTo(SyncMerge.Result.KeepLocalAndPush(rated))
        val paused = remote.copy(status = ListStatus.PAUSED, updatedAt = 20)
        assertThat(SyncMerge.merge(rated, paused, localHasPendingChange = true, localWasEverSynced = false))
            .isEqualTo(SyncMerge.Result.UseRemote(paused))
    }

    @Test
    fun `an edit made before logging in doesn't roll back a show the tracker has further along`() {
        val completed = LibraryEntry(1, ListStatus.COMPLETED, 12, updatedAt = 5)
        val rewatchedOffline = LibraryEntry(1, ListStatus.CURRENT, 1, updatedAt = 10)
        assertThat(SyncMerge.merge(rewatchedOffline, completed, localHasPendingChange = true, localWasEverSynced = false))
            .isEqualTo(SyncMerge.Result.UseRemote(completed))
        assertThat(SyncMerge.merge(local, remote, localHasPendingChange = true, localWasEverSynced = false))
            .isEqualTo(SyncMerge.Result.KeepLocalAndPush(local))
    }

    @Test
    fun `a removal waiting to be pushed isn't undone by the pull`() {
        assertThat(SyncMerge.merge(null, remote, localHasPendingChange = true, localWasEverSynced = true))
            .isEqualTo(SyncMerge.Result.Unchanged)
    }

    @Test
    fun `identical content is unchanged`() {
        assertThat(SyncMerge.merge(local, local.copy(updatedAt = 99), false, true)).isEqualTo(SyncMerge.Result.Unchanged)
        assertThat(SyncMerge.merge(null, null, false, false)).isEqualTo(SyncMerge.Result.Unchanged)
    }
}
