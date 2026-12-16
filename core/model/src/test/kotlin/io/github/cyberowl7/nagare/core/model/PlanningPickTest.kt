package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.random.Random

class PlanningPickTest {
    private fun show(id: Int, score: Int?, vararg genres: String) = Anime(id, AnimeTitle("Show $id"), averageScore = score, genres = genres.toList())

    @Test
    fun `better rated shows and favourite genres weigh more`() {
        val favourites = listOf("Comedy", "Romance")
        assertThat(PlanningPick.weight(show(1, 80), favourites)).isGreaterThan(PlanningPick.weight(show(2, 60), favourites))
        assertThat(PlanningPick.weight(show(1, 60, "Comedy", "Romance"), favourites))
            .isEqualTo(2 * PlanningPick.weight(show(2, 60, "Action"), favourites))
        // No score counts as 60.
        assertThat(PlanningPick.weight(show(1, null), favourites)).isEqualTo(PlanningPick.weight(show(2, 60), favourites))
    }

    @Test
    fun `picks follow the weights over many draws`() {
        val shows = listOf(show(1, 90, "Comedy"), show(2, 30))
        val random = Random(42)
        val firsts = (1..2_000).count { PlanningPick.pick(shows, listOf("Comedy"), random)!!.id == 1 }
        // Weights 0.81 × 1.5 against 0.09: about 93 % for the first.
        assertThat(firsts).isGreaterThan(1_750)
        assertThat(firsts).isLessThan(2_000)
    }

    @Test
    fun `another pick avoids the one just offered, unless it's the only one`() {
        val shows = listOf(show(1, 90), show(2, 10))
        repeat(50) { assertThat(PlanningPick.pick(shows, emptyList(), Random(it), avoid = 1)!!.id).isEqualTo(2) }
        assertThat(PlanningPick.pick(listOf(show(1, 50)), emptyList(), avoid = 1)!!.id).isEqualTo(1)
        assertThat(PlanningPick.pick(emptyList(), emptyList())).isNull()
    }
}
