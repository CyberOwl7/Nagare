package io.github.cyberowl7.nagare.core.model

/**
 * Merges a tracker's list entry with the local one.
 *
 * - Local edits that haven't been pushed yet win: they're the newest and get pushed.
 * - Entries that were never synced (made before logging in) are combined with the tracker's by keeping the one
 *   with more progress, even with a local edit pending, so logging in never loses what was watched on either side.
 *   With the same progress, the one changed last is kept: a score or status set while waiting to sync, say.
 * - An entry removed locally, with the removal not pushed yet, stays removed.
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
        // Removed here with the removal not pushed yet: don't bring it back.
        if (local == null) return if (remote == null || localHasPendingChange) Result.Unchanged else Result.UseRemote(remote)
        // Made before logging in: the tracker's entry may be further along (a rewatch of episode 1 offline mustn't
        // turn a completed show back to episode 1), so the one with more progress wins, pending edit or not.
        if (!localWasEverSynced && remote != null) {
            return when {
                sameContent(local, remote) -> Result.Unchanged
                local.progress > remote.progress -> Result.KeepLocalAndPush(local)
                local.progress == remote.progress && local.updatedAt > remote.updatedAt -> Result.KeepLocalAndPush(local)
                else -> Result.UseRemote(remote)
            }
        }
        if (localHasPendingChange) return Result.KeepLocalAndPush(local)
        if (remote == null) return if (localWasEverSynced) Result.DeleteLocal else Result.KeepLocalAndPush(local)
        if (sameContent(local, remote)) return Result.Unchanged
        return Result.UseRemote(remote)
    }

    /**
     * Whether [removed] of the [synced] entries gone from the tracker at once look like something went wrong there (an
     * account emptied, a broken answer) rather than like shows removed on the website: a third of them, or all of a list
     * that came back empty. Then they're better kept until the user has had a say.
     */
    fun looksLikeLoss(removed: Int, synced: Int, trackerEmpty: Boolean): Boolean =
        removed >= 3 && trackerEmpty || removed >= 10 && removed * 3 >= synced

    /** Whether the two agree on everything a sync carries. */
    fun sameContent(a: LibraryEntry, b: LibraryEntry) =
        a.status == b.status && a.progress == b.progress && a.score == b.score
}
