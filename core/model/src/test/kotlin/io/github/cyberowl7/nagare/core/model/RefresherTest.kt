package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RefresherTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    private val length = 24 * minute
    private val opening = SkipSegment(SkipType.OPENING, 2 * minute, 210_000)
    private val ending = SkipSegment(SkipType.ENDING, 22 * minute, 1_410_000)

    private fun List<Scene>.playTime() = sumOf { it.endMs - it.startMs }
    private fun watched(at: Long, watched: Boolean = true) = EpisodeProgress(1, 6, length, length, watched, at)

    @Test
    fun `due once enough time has passed since the previous episode was watched`() {
        val now = 1_000 * hour
        assertThat(Refresher.due(watched(now - 12 * hour), 12, now)).isEqualTo(12 * hour)
        assertThat(Refresher.due(watched(now - 12 * hour + 1), 12, now)).isNull()
        assertThat(Refresher.due(watched(now + hour), 12, now)).isNull() // the clock was ahead
        assertThat(Refresher.due(watched(now - 99 * hour), 0, now)).isNull() // off
        assertThat(Refresher.due(watched(now - 99 * hour, watched = false), 12, now)).isNull()
        assertThat(Refresher.due(watched(0), 12, now)).isNull()
        assertThat(Refresher.due(null, 12, now)).isNull()
    }

    @Test
    fun `scenes come from all through the story, leave out opening and ending, and close with its end`() {
        val scenes = Refresher.scenes(length, listOf(opening, ending))
        assertThat(scenes.playTime()).isEqualTo(2 * minute)
        assertThat(scenes).hasSize(11)
        assertThat(scenes.first().startMs).isEqualTo(0)
        assertThat(scenes.last()).isEqualTo(Scene(ending.startMs - 20_000, ending.startMs))
        for (s in scenes) for (skip in listOf(opening, ending)) assertThat(s.endMs <= skip.startMs || s.startMs >= skip.endMs).isTrue()
        assertThat(scenes.zipWithNext().all { (a, b) -> a.endMs < b.startMs }).isTrue()
    }

    @Test
    fun `without markers the last tenth is taken for the credits`() {
        assertThat(Refresher.scenes(length, emptyList()).last().endMs).isEqualTo((length * 0.9).toLong())
    }

    @Test
    fun `a long part after the ending belongs to the story, a preview doesn't`() {
        val early = ending.copy(startMs = 20 * minute, endMs = 21 * minute)
        assertThat(Refresher.scenes(length, listOf(early)).last().endMs).isEqualTo(length)
        assertThat(Refresher.scenes(length, listOf(ending)).last().endMs).isEqualTo(ending.startMs)
    }

    @Test
    fun `short and odd files still make sense`() {
        for (d in listOf(1L, 5_000L, 30_000L, 3 * minute, 5 * minute, 2 * hour)) {
            for (skips in listOf(emptyList(), listOf(SkipSegment(SkipType.OPENING, 0, d)), listOf(SkipSegment(SkipType.ENDING, d / 2, d * 2)))) {
                val scenes = Refresher.scenes(d, skips)
                assertThat(scenes).isNotEmpty()
                assertThat(scenes.playTime()).isAtMost(2 * minute)
                assertThat(scenes.all { it.startMs in 0 until it.endMs && it.endMs <= d }).isTrue()
                assertThat(scenes.zipWithNext().all { (a, b) -> a.endMs < b.startMs }).isTrue()
            }
        }
        assertThat(Refresher.scenes(0, emptyList())).isEmpty()
    }

    @Test
    fun `plays each scene, jumps the gaps and ends after the last`() {
        val scenes = listOf(Scene(0, 10), Scene(50, 60))
        assertThat(Refresher.step(scenes, 5)).isEqualTo(Refresher.Step.Play)
        assertThat(Refresher.step(scenes, 10)).isEqualTo(Refresher.Step.Jump(50))
        assertThat(Refresher.step(scenes, 50)).isEqualTo(Refresher.Step.Play)
        assertThat(Refresher.step(scenes, 60)).isEqualTo(Refresher.Step.Done)
        assertThat(Refresher.step(emptyList(), 60)).isEqualTo(Refresher.Step.Play) // not known yet
        assertThat(Refresher.progress(scenes, 55)).isEqualTo(0.75f)
    }
}
