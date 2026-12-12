package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class SeasonChainTest {
    private fun show(id: Int, format: AnimeFormat = AnimeFormat.TV) = Anime(id, AnimeTitle(romaji = "S$id"), format = format)

    /** S1 → S2 → movie → S3, plus an OVA side story off S2 and a prequel recap of S2 that isn't a season. */
    private val graph: Map<Int, AnimeDetails> = run {
        val s1 = show(1); val s2 = show(2); val movie = show(3, AnimeFormat.MOVIE); val s3 = show(4)
        val ova = show(5, AnimeFormat.OVA); val recap = show(6, AnimeFormat.SPECIAL)
        mapOf(
            1 to AnimeDetails(s1, listOf(AnimeRelation(RelationType.SEQUEL, s2))),
            2 to AnimeDetails(s2, listOf(
                AnimeRelation(RelationType.PREQUEL, recap), AnimeRelation(RelationType.PREQUEL, s1),
                AnimeRelation(RelationType.SEQUEL, movie), AnimeRelation(RelationType.SIDE_STORY, ova),
            )),
            3 to AnimeDetails(movie, listOf(AnimeRelation(RelationType.PREQUEL, s2), AnimeRelation(RelationType.SEQUEL, s3))),
            4 to AnimeDetails(s3, listOf(AnimeRelation(RelationType.PREQUEL, movie))),
            5 to AnimeDetails(ova), 6 to AnimeDetails(recap),
        )
    }

    private fun <T> runSync(block: suspend () -> T): T = runBlocking { block() }

    private fun chainFrom(id: Int) = runSync { SeasonChain.build(graph.getValue(id)) { graph[it] } }

    @Test
    fun `seasons in order from any season, movies and OVAs as extras`() {
        for (start in listOf(1, 2, 4)) {
            val chain = chainFrom(start)
            assertThat(chain.seasons.map { it.id }).containsExactly(1, 2, 4).inOrder()
            assertThat(chain.extras.map { it.id }).containsExactly(3, 5, 6)
        }
        assertThat(chainFrom(2).seasonNumber(4)).isEqualTo(3)
        assertThat(chainFrom(2).seasonNumber(3)).isNull()
    }

    @Test
    fun `starting from a movie in the middle still finds every season`() {
        assertThat(chainFrom(3).seasons.map { it.id }).containsExactly(1, 2, 4).inOrder()
    }

    @Test
    fun `a standalone movie is its own single season`() {
        val film = show(9, AnimeFormat.MOVIE)
        val chain = runSync { SeasonChain.build(AnimeDetails(film)) { null } }
        assertThat(chain.seasons).containsExactly(film)
        assertThat(chain.extras).isEmpty()
    }

    @Test
    fun `prequels and sequels are fetched at the same time`() = runBlocking<Unit> {
        // The first lookup waits until another is asked: walked one direction after the other, this would time out.
        val asked = CompletableDeferred<Unit>()
        val first = AtomicBoolean(true)
        val chain = withTimeout(5_000) {
            SeasonChain.build(graph.getValue(2)) { id ->
                if (first.getAndSet(false)) asked.await() else asked.complete(Unit)
                graph[id]
            }
        }
        assertThat(chain.seasons.map { it.id }).containsExactly(1, 2, 4).inOrder()
    }
}
