package io.github.cyberowl7.nagare.player

import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.lang.reflect.Proxy

class StepSeekPlayerTest {
    /** A player that does nothing and answers every question with its type's default. */
    private val inner = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.returnType) {
            java.lang.Boolean.TYPE -> false
            java.lang.Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Float.TYPE -> 0f
            else -> null
        }
    } as Player

    @Test
    fun `seeks and the session's controllers follow the step as set now`() {
        var step = 10_000L
        val seeks = mutableListOf<Long>()
        val player = StepSeekPlayer(inner, { step }, { seeks += it })
        val heard = mutableListOf<Pair<String, Long>>()
        val listener = object : Player.Listener {
            override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) {
                heard += "back" to seekBackIncrementMs
            }

            override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) {
                heard += "forward" to seekForwardIncrementMs
            }
        }
        player.addListener(listener)

        step = 30_000L
        assertThat(player.seekBackIncrement).isEqualTo(30_000L)
        assertThat(player.seekForwardIncrement).isEqualTo(30_000L)
        player.seekBack()
        player.seekForward()
        assertThat(seeks).containsExactly(-30_000L, 30_000L).inOrder()

        player.stepChanged()
        assertThat(heard).containsExactly("back" to 30_000L, "forward" to 30_000L).inOrder()
        player.removeListener(listener)
        player.stepChanged()
        assertThat(heard).hasSize(2)
    }
}
