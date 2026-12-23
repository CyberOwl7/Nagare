package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class StreamRankerTest {
    private fun torrent(hash: String, quality: Quality, seeders: Int?, group: String? = null, tags: Set<StreamTag> = emptySet()) =
        Stream(
            addonId = "a", addonName = "A", source = StreamSource.Torrent(hash), name = "", title = "",
            quality = quality, seeders = seeders, releaseGroup = group, tags = tags,
        )

    @Test
    fun `prefers max quality then seeders, pushes above-max and dead streams down`() {
        val s4k = torrent("1", Quality.P2160, 500)
        val s1080low = torrent("2", Quality.P1080, 5)
        val s1080high = torrent("3", Quality.P1080, 80)
        val s720 = torrent("4", Quality.P720, 900)
        val dead = torrent("5", Quality.P1080, 0)
        val ranked = StreamRanker.rank(listOf(s4k, dead, s720, s1080low, s1080high))
        assertThat(ranked).containsExactly(s1080high, s1080low, s720, s4k, dead).inOrder()
    }

    @Test
    fun `direct and cached links come first`() {
        val http = Stream("a", "A", StreamSource.Http("https://x/y.mkv"), "", "", quality = Quality.P720)
        val best = torrent("1", Quality.P1080, 999)
        assertThat(StreamRanker.rank(listOf(best, http)).first()).isEqualTo(http)
    }

    @Test
    fun `preferred groups and dedupe`() {
        val a = torrent("1", Quality.P1080, 10, group = "Other")
        val b = torrent("2", Quality.P1080, 1, group = "SubsPlease")
        val dup = a.copy(addonId = "b")
        val ranked = StreamRanker.rank(listOf(a, b, dup), StreamPreferences(preferredGroups = listOf("subsplease")))
        assertThat(ranked).containsExactly(b, a).inOrder()
    }

    @Test
    fun `avoid hevc and prefer dual audio`() {
        val hevc = torrent("1", Quality.P1080, 50, tags = setOf(StreamTag.HEVC))
        val avc = torrent("2", Quality.P1080, 10)
        assertThat(StreamRanker.rank(listOf(hevc, avc), StreamPreferences(avoidHevc = true)).first()).isEqualTo(avc)
        val dual = torrent("3", Quality.P1080, 1, tags = setOf(StreamTag.DUAL_AUDIO))
        assertThat(StreamRanker.rank(listOf(avc, dual), StreamPreferences(preferDualAudio = true)).first()).isEqualTo(dual)
    }

    @Test
    fun `auto pick prefers the last used stream, then the best live one`() {
        fun t(hash: String, seeders: Int) = Stream("a", "A", StreamSource.Torrent(hash), "", "", quality = Quality.P1080, seeders = seeders)
        val dead = t("dead", 0)
        val good = t("good", 50)
        val ok = t("ok", 5)
        val ranked = listOf(dead, good, ok)
        assertThat(StreamRanker.pickBest(ranked)).isEqualTo(good)
        assertThat(StreamRanker.pickBest(ranked, lastKey = ok.key)).isEqualTo(ok)
        assertThat(StreamRanker.pickBest(ranked, lastKey = "gone")).isEqualTo(good)
        assertThat(StreamRanker.pickBest(ranked, exclude = setOf(good.key))).isEqualTo(ok)
        assertThat(StreamRanker.pickBest(listOf(dead))).isEqualTo(dead)
        assertThat(StreamRanker.pickBest(emptyList())).isNull()
    }

    @Test
    fun `the release of the episode before goes first, unless nobody seeds it any more`() {
        fun t(hash: String, seeders: Int, group: String?) =
            Stream("a", "A", StreamSource.Torrent(hash), "", "", quality = Quality.P1080, seeders = seeders, bingeGroup = group)
        val best = t("best", 50, null)
        val same = t("same", 5, "batch")
        val deadSame = t("gone", 0, "batch")
        assertThat(StreamRanker.pickBest(listOf(best, same), lastKey = best.key, bingeGroup = "batch")).isEqualTo(same)
        assertThat(StreamRanker.pickBest(listOf(best, deadSame), bingeGroup = "batch")).isEqualTo(best)
        assertThat(StreamRanker.pickBest(listOf(best, deadSame), bingeGroup = "other")).isEqualTo(best)
    }

    @Test
    fun `every quality within the maximum ranks before any above it, and unknown last`() {
        for (max in Quality.entries.filter { it != Quality.UNKNOWN }) {
            val within = Quality.entries.filter { it != Quality.UNKNOWN && it.height <= max.height }
            val above = Quality.entries.filter { it.height > max.height }
            for (w in within) for (a in above) {
                assertThat(StreamRanker.qualityRank(w, max)).isLessThan(StreamRanker.qualityRank(a, max))
            }
            for (q in within + above) {
                assertThat(StreamRanker.qualityRank(q, max)).isLessThan(StreamRanker.qualityRank(Quality.UNKNOWN, max))
            }
        }
    }

    @Test
    fun `there's no need to wait for more streams once the preferred one is listed`() {
        fun t(hash: String, seeders: Int, group: String?) =
            Stream("a", "A", StreamSource.Torrent(hash), "", "", quality = Quality.P1080, seeders = seeders, bingeGroup = group)
        val last = t("last", 5, null)
        val same = t("same", 5, "batch")
        assertThat(StreamRanker.hasFavourite(listOf(last), last.key, null)).isTrue()
        assertThat(StreamRanker.hasFavourite(listOf(last, same), last.key, "batch")).isTrue()
        // The release of the episode before goes first: a slower addon may still have it.
        assertThat(StreamRanker.hasFavourite(listOf(last), last.key, "batch")).isFalse()
        assertThat(StreamRanker.hasFavourite(listOf(t("gone", 0, "batch")), null, "batch")).isFalse()
        assertThat(StreamRanker.hasFavourite(listOf(last), null, null)).isFalse()
    }
}
