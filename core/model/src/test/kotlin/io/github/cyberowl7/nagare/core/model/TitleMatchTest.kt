package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TitleMatchTest {
    private val aot = AnimeTitle("Shingeki no Kyojin", "Attack on Titan", "進撃の巨人")
    private val aotFinal = AnimeTitle("Shingeki no Kyojin: The Final Season", "Attack on Titan Final Season", "進撃の巨人 The Final Season")
    private val demonSlayer = AnimeTitle("Kimetsu no Yaiba", "Demon Slayer: Kimetsu no Yaiba", "鬼滅の刃")
    private val naruto = AnimeTitle("NARUTO", "Naruto", "ナルト")
    private val shippuden = AnimeTitle("NARUTO: Shippuuden", "Naruto Shippuden", "ナルト 疾風伝")
    private val reZero = AnimeTitle("Re:Zero kara Hajimeru Isekai Seikatsu", "Re:ZERO -Starting Life in Another World-", null)
    private val steinsGate = AnimeTitle("Steins;Gate", "Steins;Gate", "シュタインズ・ゲート")
    private val haikyuu = AnimeTitle("Haikyuu!!", "Haikyu!!", "ハイキュー!!")
    private val shoujo = AnimeTitle("Shōjo Shūmatsu Ryokō", "Girls' Last Tour", null)

    private fun score(query: String, title: AnimeTitle) = TitleQuery(query).score(title)

    @Test
    fun `normalizing drops case, accents and punctuation`() {
        assertThat(TitleQuery.normalize("Re:ZERO -Starting Life-")).isEqualTo("re zero starting life")
        assertThat(TitleQuery.normalize("Shōjo Shūmatsu")).isEqualTo("shojo shumatsu")
        // Kana keep their marks: が is not か.
        assertThat(TitleQuery.normalize("ガ")).isNotEqualTo(TitleQuery.normalize("カ"))
        // A kanji outside the Basic Multilingual Plane is one letter, not a break.
        assertThat(TitleQuery.normalize("𠮟る")).isEqualTo("𠮟る")
    }

    @Test
    fun `romaji, English and native titles all match`() {
        assertThat(TitleQuery("shingeki").matches(aot)).isTrue()
        assertThat(TitleQuery("attack on titan").matches(aot)).isTrue()
        assertThat(TitleQuery("進撃").matches(aot)).isTrue()
        assertThat(TitleQuery("demon slayer").matches(demonSlayer)).isTrue()
        assertThat(TitleQuery("kimetsu").matches(demonSlayer)).isTrue()
    }

    @Test
    fun `any part of a title matches, words in any order`() {
        assertThat(TitleQuery("titan").matches(aot)).isTrue()
        assertThat(TitleQuery("final season titan").matches(aotFinal)).isTrue()
        assertThat(TitleQuery("starting life").matches(reZero)).isTrue()
        assertThat(TitleQuery("isekai").matches(reZero)).isTrue()
    }

    @Test
    fun `small typos, missing spaces and long vowels still match`() {
        assertThat(TitleQuery("shingeki no kyojn").matches(aot)).isTrue()
        assertThat(TitleQuery("atack on titan").matches(aot)).isTrue()
        assertThat(TitleQuery("steinsgate").matches(steinsGate)).isTrue()
        assertThat(TitleQuery("haikyu").matches(haikyuu)).isTrue()
        assertThat(TitleQuery("shoujo shuumatsu").matches(shoujo)).isTrue()
        assertThat(TitleQuery("kny").matches(demonSlayer)).isTrue()
    }

    @Test
    fun `unrelated titles don't match`() {
        assertThat(TitleQuery("naruto").matches(aot)).isFalse()
        assertThat(TitleQuery("one piece").matches(steinsGate)).isFalse()
        assertThat(TitleQuery("xyz").matches(reZero)).isFalse()
        assertThat(TitleQuery("  !! ").isEmpty).isTrue()
    }

    @Test
    fun `closer matches rank first`() {
        assertThat(score("naruto", naruto)).isGreaterThan(score("naruto", shippuden))
        assertThat(score("attack on titan", aot)).isGreaterThan(score("attack on titan", aotFinal))
        assertThat(score("titan", aot)).isGreaterThan(score("titn", aot))
        val ranked = TitleQuery.rank("naruto", listOf(aot, shippuden, steinsGate, naruto)) { it }
        assertThat(ranked).containsExactly(naruto, shippuden).inOrder()
    }

    @Test
    fun `edit distance counts swaps as one edit`() {
        assertThat(TitleQuery.editDistance("kyoijn", "kyojin")).isEqualTo(1)
        assertThat(TitleQuery.editDistance("titan", "titan")).isEqualTo(0)
        assertThat(TitleQuery.editDistance("abc", "")).isEqualTo(3)
    }

    @Test
    fun `a search needs two characters once punctuation is dropped`() {
        assertThat(TitleQuery.isSearchable("ab")).isTrue()
        assertThat(TitleQuery.isSearchable("進撃")).isTrue()
        assertThat(TitleQuery.isSearchable(" a ")).isFalse()
        assertThat(TitleQuery.isSearchable("!!")).isFalse()
        assertThat(TitleQuery.isSearchable("!a!")).isFalse()
        assertThat(TitleQuery.isSearchable("𠮟")).isFalse()
    }
}
