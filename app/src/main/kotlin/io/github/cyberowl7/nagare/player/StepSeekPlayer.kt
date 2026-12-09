package io.github.cyberowl7.nagare.player

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

/**
 * The player as the media session (notification, headset, watch) sees it: its seeks go through [seekBy] by the step
 * [stepMs] gives now, where the player's own increments are fixed when it's built. [stepChanged] tells the session's
 * controllers a new step, which the wrapped player never reports.
 */
@OptIn(UnstableApi::class)
class StepSeekPlayer(
    player: Player,
    private val stepMs: () -> Long,
    private val seekBy: (Long) -> Unit,
) : ForwardingPlayer(player) {
    private val listeners = mutableSetOf<Player.Listener>()

    override fun addListener(listener: Player.Listener) {
        super.addListener(listener)
        listeners += listener
    }

    override fun removeListener(listener: Player.Listener) {
        super.removeListener(listener)
        listeners -= listener
    }

    override fun getSeekBackIncrement(): Long = stepMs()
    override fun getSeekForwardIncrement(): Long = stepMs()
    override fun seekBack() = seekBy(-stepMs())
    override fun seekForward() = seekBy(stepMs())

    fun stepChanged() {
        val step = stepMs()
        listeners.toList().forEach {
            it.onSeekBackIncrementChanged(step)
            it.onSeekForwardIncrementChanged(step)
        }
    }
}
