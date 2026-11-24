package io.github.cyberowl7.nagare.core.model

/**
 * Merges a tracker's list entry with the local one.
 *
 * - Local edits that haven't been pushed yet win: they're the newest and get pushed.
 * - Entries that were never synced (made before logging in) are combined with the tracker's by keeping the one
 *   with more progress, so logging in never loses what was watched offline.
 * - Otherwise the tracker wins, because it carries changes from other devices or the website, including
 *   removals.
 */
object SyncMerge {
    sealed interface Result {
        /** Store this entry locally; nothing to push. */
        data class UseRemote(val entry: LibraryEntry) : Result

        /** Keep the local entry and push it to the tracker. */
        data class KeepLocalAndPush(val entry: LibraryEntry) : Result

        /** Already identical. */
        data object Unchanged : Result

        /** Removed on the tracker and not edited locally since the last sync: remove it locally too. */
        data object DeleteLocal : Result
    }

    fun merge(
        local: LibraryEntry?,
        remote: LibraryEntry?,
        localHasPendingChange: Boolean,
        localWasEverSynced: Boolean,
    ): Result {
        if (local == null) return if (remote == null) Result.Unchanged else Result.UseRemote(remote)
        if (localHasPendingChange) return Result.KeepLocalAndPush(local)
        if (remote == null) return if (localWasEverSynced) Result.DeleteLocal else Result.KeepLocalAndPush(local)
        if (sameContent(local, remote)) return Result.Unchanged
        if (!localWasEverSynced && local.progress > remote.progress) return Result.KeepLocalAndPush(local)
        return Result.UseRemote(remote)
    }

    private fun sameContent(a: LibraryEntry, b: LibraryEntry) =
        a.status == b.status && a.progress == b.progress && a.score == b.score
}
