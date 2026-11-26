package io.github.cyberowl7.nagare.core.model

/**
 * Brings an AniList list into the local library: someone's public list read by user name, or the logged-in
 * account's list when the user asks to download it.
 */
object ListImport {
    enum class Mode {
        /**
         * Adds what's missing and moves entries forward: an entry changes only when AniList has more episodes
         * watched, or the same number and a newer change. Nothing local is removed or rolled back.
         */
        MERGE,

        /** Makes the library a copy of the AniList list: entries not on it are removed, local edits are dropped. */
        REPLACE,
    }

    data class Plan(
        /** Entries to write, as they should be stored. */
        val upserts: List<LibraryEntry>,
        /** Local entries to remove (only with [Mode.REPLACE]). */
        val deletes: Set<Int>,
        val added: Int,
        val updated: Int,
    ) {
        val changed: Int get() = upserts.size + deletes.size
    }

    fun plan(local: Collection<LibraryEntry>, remote: Collection<LibraryEntry>, mode: Mode): Plan {
        val locals = local.associateBy { it.anilistId }
        val upserts = mutableListOf<LibraryEntry>()
        var added = 0
        var updated = 0
        for (r in remote.distinctBy { it.anilistId }) {
            val l = locals[r.anilistId]
            when {
                l == null -> {
                    upserts += r
                    added++
                }
                same(l, r) -> Unit
                mode == Mode.REPLACE || takesRemote(l, r) -> {
                    upserts += r.copy(score = r.score ?: l.score.takeIf { mode == Mode.MERGE })
                    updated++
                }
            }
        }
        val deletes = if (mode == Mode.REPLACE) locals.keys - remote.map { it.anilistId }.toSet() else emptySet()
        return Plan(upserts, deletes, added, updated)
    }

    private fun takesRemote(local: LibraryEntry, remote: LibraryEntry): Boolean = when {
        remote.progress != local.progress -> remote.progress > local.progress
        else -> remote.updatedAt > local.updatedAt
    }

    private fun same(a: LibraryEntry, b: LibraryEntry) = a.status == b.status && a.progress == b.progress && a.score == b.score
}
