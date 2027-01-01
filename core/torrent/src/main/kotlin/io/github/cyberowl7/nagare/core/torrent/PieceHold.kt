package io.github.cyberowl7.nagare.core.torrent

import io.github.cyberowl7.nagare.core.model.DebugLog
import org.libtorrent4j.Priority
import org.libtorrent4j.TorrentHandle

/**
 * Puts the swarm on the pieces the player is waiting for: until they're in, nothing else of the file downloads.
 *
 * With nothing else to ask for, every peer asks for their missing blocks, also blocks already asked of a slower peer
 * (`strict_end_game_mode` is off), so a piece doesn't hang on its last blocks. Stremio's engine (torrent-stream) gets
 * the same from its "critical" pieces, whose blocks a peer twice as fast takes over. Otherwise 80+ peers each fetch
 * another piece of the sequential download: the first piece took 26 s at 2 MB/s, a seek's target 12 s and a piece
 * 10 s on its last two blocks (owner's debug logs).
 *
 * Held: the start-up pieces ([Swarm.startupPieces]) until they're in, a jump's target, and a piece the reader has
 * waited on for a while. In turns ([queue]), for the same reason: 90 start-up pieces of 128 KiB held at once kept the
 * first one waiting for 9 s while 70 others came in (phone test, 2027-01-01). Pieces the reader asks for with
 * deadlines stay wanted (a deadline raises a piece to top priority). [releaseIfDone] moves on to the next turn, or
 * opens the rest of the file again.
 */
internal class PieceHold(
    private val handle: TorrentHandle,
    /** The file's pieces. */
    private val filePieces: IntRange,
    private val have: (Int) -> Boolean,
) {
    private val held = HashSet<Int>()
    /** Held one after the other once [held] is in, before the rest of the file. */
    private val turns = ArrayDeque<List<Int>>()
    /** The reader's read-ahead asked for during the hold, raised above the rest of the file once it's over. */
    private val later = HashSet<Int>()
    private var since = 0L

    val isHolding: Boolean @Synchronized get() = held.isNotEmpty()

    @Synchronized fun isHeld(piece: Int): Boolean = piece in held

    /** Whether the held pieces are all in, so that [releaseIfDone] has something to do. Doesn't ask libtorrent. */
    @Synchronized fun isDone(): Boolean = held.isNotEmpty() && held.all(have)

    /** Holds [pieces] once the ones held now are in; at once if there are none. */
    @Synchronized
    fun queue(pieces: Collection<Int>, reason: String) {
        if (held.isEmpty()) return hold(pieces, reason)
        turns += pieces.filter { it !in held }
    }

    /**
     * Holds [pieces] before the ones held now, which wait for their turn again, after [then]: what the player reads
     * right after [pieces]. With nothing else waiting, [then] needs no turn: the whole file opens up after [pieces].
     */
    @Synchronized
    fun holdFirst(pieces: Collection<Int>, then: List<Int>, reason: String) {
        val first = pieces.filter { it in filePieces && !have(it) }.toSet()
        if (first.isEmpty() || !handle.isValid) return
        val waiting = held.filterNot { it in first || have(it) }
        if (waiting.isNotEmpty()) {
            val priorities = handle.piecePriorities()
            for (p in waiting) priorities[p] = Priority.IGNORE
            handle.prioritizePieces(priorities)
            held -= waiting.toSet()
            turns.addFirst(waiting)
        }
        if (turns.isNotEmpty()) turns.addFirst(then)
        hold(first, reason)
    }

    /**
     * Adds [pieces] (those not in yet) to the hold, starting one if there's none. Held pieces keep a priority they
     * have (a deadline's top priority) or get the normal one: sequential download fetches top priority pieces first,
     * then the rest in file order.
     */
    @Synchronized
    fun hold(pieces: Collection<Int>, reason: String) {
        val add = pieces.filter { it in filePieces && it !in held && !have(it) }.toSet()
        if (add.isEmpty() || !handle.isValid) return
        val priorities = handle.piecePriorities()
        if (held.isEmpty()) {
            for (p in add) if (priorities[p] == Priority.IGNORE) priorities[p] = Priority.DEFAULT
            for (p in filePieces) if (p !in add) priorities[p] = Priority.IGNORE
            handle.prioritizePieces(priorities)
            since = System.nanoTime()
        } else {
            for (p in add) if (priorities[p] == Priority.IGNORE) handle.piecePriority(p, Priority.DEFAULT)
        }
        held += add
        DebugLog.log("torrent") { "hold: only pieces ${held.sorted()} ($reason)" }
    }

    /** During a hold, remembers [pieces] to raise once it's over and returns true; false when there's no hold. */
    @Synchronized
    fun raiseLater(pieces: Collection<Int>): Boolean {
        if (held.isEmpty()) return false
        later += pieces
        return true
    }

    /** Ends the hold once its pieces are in, or after [MAX_HOLD_MS] whatever happens. */
    @Synchronized
    fun releaseIfDone() {
        if (held.isEmpty()) return
        when {
            held.all(have) -> if (!nextTurn()) release("its pieces are in")
            System.nanoTime() - since > MAX_HOLD_MS * 1_000_000 -> release("pieces still missing after ${MAX_HOLD_MS / 1000} s")
        }
    }

    /** Moves on to the next of [turns] with a piece missing; false when there's none. The rest of the file stays closed. */
    private fun nextTurn(): Boolean {
        var turn = emptyList<Int>()
        while (turn.isEmpty()) turn = (turns.removeFirstOrNull() ?: return false).filter { it in filePieces && !have(it) }
        if (!handle.isValid) return false
        val priorities = handle.piecePriorities()
        for (p in turn) if (priorities[p] == Priority.IGNORE) priorities[p] = Priority.DEFAULT
        handle.prioritizePieces(priorities)
        held.clear()
        held += turn
        DebugLog.log("torrent") { "hold: next pieces ${turn.sorted()}, ${(System.nanoTime() - since) / 1_000_000} ms in" }
        return true
    }

    @Synchronized
    fun release(reason: String) {
        if (held.isEmpty()) return
        val pieces = held.sorted()
        held.clear()
        turns.clear()
        if (!handle.isValid) return
        val priorities = handle.piecePriorities()
        for (p in filePieces) if (priorities[p] == Priority.IGNORE) priorities[p] = Priority.DEFAULT
        for (p in later) if (p in filePieces && !have(p)) priorities[p] = Priority.TOP_PRIORITY
        later.clear()
        handle.prioritizePieces(priorities)
        DebugLog.log("torrent") { "hold on $pieces over after ${(System.nanoTime() - since) / 1_000_000} ms: $reason" }
    }

    companion object {
        /** A swarm that can't deliver the held pieces gets the whole file asked for again. */
        const val MAX_HOLD_MS = 45_000L
    }
}
