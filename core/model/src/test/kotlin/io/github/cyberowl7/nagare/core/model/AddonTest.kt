package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AddonTest {
    @Test
    fun `normalizes pasted addon urls`() {
        val expected = "https://addon.example/cfg=1"
        listOf(
            "https://addon.example/cfg=1/manifest.json",
            "stremio://addon.example/cfg=1/manifest.json",
            "addon.example/cfg=1/",
            "  https://addon.example/cfg=1  ",
        ).forEach { assertThat(Addon.normalizeTransportUrl(it)).isEqualTo(expected) }
    }

    private fun addon(prefixes: List<String>, types: List<String> = listOf("movie", "series")) =
        Addon("https://a", "id", "A", "1", null, null, types, prefixes)

    private val mapping = IdMapping(anilistId = 1, kitsuId = 42, imdbId = "tt123")
    private val ep = Episode(number = 14, seasonNumber = 2, seasonEpisode = 2)

    @Test
    fun `plans kitsu then imdb queries`() {
        assertThat(StreamQueryPlanner.plan(addon(listOf("tt", "kitsu")), mapping, ep, 14, isMovie = false)).containsExactly(
            StreamQuery("series", "kitsu:42:14"),
            StreamQuery("series", "tt123:2:2"),
        ).inOrder()
    }

    @Test
    fun `respects id prefixes and movies`() {
        assertThat(StreamQueryPlanner.plan(addon(listOf("tt")), mapping, ep, 14, false))
            .containsExactly(StreamQuery("series", "tt123:2:2"))
        assertThat(StreamQueryPlanner.plan(addon(emptyList()), mapping, null, 1, true))
            .containsExactly(StreamQuery("movie", "kitsu:42"), StreamQuery("movie", "tt123")).inOrder()
        assertThat(StreamQueryPlanner.plan(addon(listOf("tt"), types = listOf("movie")), mapping, ep, 14, false)).isEmpty()
    }

    @Test
    fun `an addon gives anime when it takes a type and an id Nagare asks with`() {
        assertThat(addon(emptyList()).providesAnime).isTrue()
        assertThat(addon(listOf("kitsu")).providesAnime).isTrue()
        assertThat(addon(listOf("other:", "kitsu:")).providesAnime).isTrue()
        assertThat(addon(listOf("tt"), types = listOf("anime")).providesAnime).isTrue()
        assertThat(addon(listOf("yt_id:")).providesAnime).isFalse()
        assertThat(addon(emptyList(), types = listOf("channel", "tv")).providesAnime).isFalse()
        assertThat(addon(emptyList(), types = emptyList()).providesAnime).isFalse() // subtitles only
    }

    @Test
    fun `id prefixes match the start of the id, as in the stremio protocol`() {
        assertThat(StreamQueryPlanner.plan(addon(listOf("kitsu:")), mapping, ep, 14, false))
            .containsExactly(StreamQuery("series", "kitsu:42:14"))
        assertThat(StreamQueryPlanner.plan(addon(listOf("imdb")), mapping, ep, 14, false)).isEmpty()
    }
}

