package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.random.Random

class FaithfulSubtitlesTest {
    /** An episode's worth of line starts, unevenly spaced as speech is. */
    private fun episode(lines: Int = 300, seed: Int = 1): List<Long> {
        val r = Random(seed)
        var t = 5_000L
        return List(lines) { t += r.nextLong(1_200, 7_500); t }
    }

    private fun List<Long>.lines(text: (Int) -> String = { "Line $it" }) = mapIndexed { i, t -> SubtitleLine(t, text(i)) }

    @Test fun `a translation that keeps honorifics is better than one that rewrites them`() {
        val times = episode()
        val faithful = FaithfulSubtitles.score(times.lines { if (it % 10 == 0) "Good morning, Tanaka-san." else "I see." })
        val localized = FaithfulSubtitles.score(times.lines { if (it % 10 == 0) "'Sup, dude." else "I see." })
        assertThat(faithful.honorificsPer100).isWithin(0.1).of(10.0)
        assertThat(FaithfulSubtitles.isBetter(faithful, localized)).isTrue()
        assertThat(FaithfulSubtitles.isBetter(localized, faithful)).isFalse()
        assertThat(FaithfulSubtitles.isBetter(faithful, faithful)).isFalse()
        assertThat(FaithfulSubtitles.isBetter(faithful, null)).isTrue()
    }

    @Test fun `without honorifics nothing counts as better, also than slang`() {
        val plain = FaithfulSubtitles.score(episode().lines())
        val slang = FaithfulSubtitles.score(episode().lines { "Dude." })
        assertThat(FaithfulSubtitles.isBetter(plain, slang)).isFalse()
        assertThat(FaithfulSubtitles.isBetter(plain, null)).isFalse()
    }

    @Test fun `a few lines are enough against a translation that has none at all`() {
        fun with(n: Int) = FaithfulSubtitles.score(episode().lines { if (it < n) "Where's Takitsubo-san?" else "I see." })
        assertThat(FaithfulSubtitles.isBetter(with(3), with(0))).isTrue()
        assertThat(FaithfulSubtitles.isBetter(with(2), with(0))).isFalse()
        assertThat(FaithfulSubtitles.isBetter(with(4), with(1))).isFalse()
        assertThat(FaithfulSubtitles.isBetter(with(3), null)).isFalse()
    }

    @Test fun `tells English from other languages by the words`() {
        val english = listOf("What are you doing?", "It's over.", "Right...").mapIndexed { i, t -> SubtitleLine(i * 1000L, t) }
        val german = listOf("Was machst du da?", "Es ist vorbei.", "Stimmt...").mapIndexed { i, t -> SubtitleLine(i * 1000L, t) }
        assertThat(FaithfulSubtitles.isEnglishText(english)).isTrue()
        assertThat(FaithfulSubtitles.isEnglishText(german)).isFalse()
        assertThat(FaithfulSubtitles.mayBeEnglish("und")).isTrue()
        assertThat(FaithfulSubtitles.mayBeEnglish("ger")).isFalse()
    }

    @Test fun `ordinary hyphenated words aren't honorifics`() {
        val s = FaithfulSubtitles.score(listOf("A well-known san-serif", "Mid-sentence", "Twenty-one", "The Senate").mapIndexed { i, t -> SubtitleLine(i * 1000L, t) })
        assertThat(s.honorificsPer100).isEqualTo(0.0)
    }

    @Test fun `honorifics tracks are told by label or language`() {
        assertThat(FaithfulSubtitles.isHonorificsTrack("eng", "Honorifics [Group]")).isTrue()
        assertThat(FaithfulSubtitles.isHonorificsTrack("enm", null)).isTrue()
        assertThat(FaithfulSubtitles.isHonorificsTrack("eng", "Full Subtitles (no honorifics)")).isFalse()
        assertThat(FaithfulSubtitles.isHonorificsTrack("eng", "Full Subtitles")).isFalse()
    }

    @Test fun `tracks are read in order of promise, never signs or the dub's text`() {
        assertThat(FaithfulSubtitles.promise("enm", null, "[SubsPlease] Show - 01")).isEqualTo(2)
        assertThat(FaithfulSubtitles.promise("eng", "Full Subtitles", "[Fans] Show - 01")).isEqualTo(1)
        assertThat(FaithfulSubtitles.promise("eng", "CR", "[Fans] Show - 01")).isEqualTo(0)
        assertThat(FaithfulSubtitles.promise("eng", null, "[SubsPlease] Show - 01")).isEqualTo(0)
        assertThat(FaithfulSubtitles.promise("eng", "Signs & Songs", null)).isNull()
        assertThat(FaithfulSubtitles.promise("eng", "English SDH", null)).isNull()
        assertThat(FaithfulSubtitles.promise("eng", null, null, forced = true)).isNull()
    }

    @Test fun `finds the shift between two releases though lines are split differently`() {
        val reference = episode()
        val r = Random(7)
        // Another release 1.35 s earlier: a third of its lines start elsewhere, the rest within a frame or two.
        val other = reference.map { if (r.nextInt(3) == 0) it + r.nextLong(-2_000, 2_000) else it + r.nextLong(-40, 41) }.map { it - 1_350 }
        val shift = FaithfulSubtitles.shiftToFit(other.lines(), reference.lines())
        assertThat(shift!!.toDouble()).isWithin(60.0).of(1_350.0)
    }

    @Test fun `no shift fits another episode, or a longer break in the middle`() {
        val reference = episode()
        assertThat(FaithfulSubtitles.shiftToFit(episode(seed = 2).lines(), reference.lines())).isNull()
        val broken = reference.mapIndexed { i, t -> if (i > 140) t + 5_000 else t }
        assertThat(FaithfulSubtitles.shiftToFit(broken.lines(), reference.lines())).isNull()
    }

    @Test fun `half an episode isn't whole`() {
        val lines = episode().lines()
        assertThat(FaithfulSubtitles.isWhole(lines.take(150), lines)).isFalse()
        assertThat(FaithfulSubtitles.isWhole(lines, lines)).isTrue()
        assertThat(FaithfulSubtitles.isWhole(lines.take(10), null)).isFalse()
    }

    @Test fun `only an English track with honorifics is the file's own faithful one`() {
        assertThat(FaithfulSubtitles.isEnglishHonorifics("enm", null)).isTrue()
        assertThat(FaithfulSubtitles.isEnglishHonorifics("eng", "Honorifics")).isTrue()
        assertThat(FaithfulSubtitles.isEnglishHonorifics(null, "Honorifics")).isTrue()
        assertThat(FaithfulSubtitles.isEnglishHonorifics("ger", "German (Honorifics)")).isFalse()
        assertThat(FaithfulSubtitles.isEnglishHonorifics("eng", "English")).isFalse()
    }

    @Test fun `only English subtitles are replaced unasked`() {
        assertThat(FaithfulSubtitles.mayReplace("en", isShowing = true, showing = "eng")).isTrue()
        assertThat(FaithfulSubtitles.mayReplace("de", isShowing = true, showing = "eng")).isFalse()
        // No language set: what the player picked tells.
        assertThat(FaithfulSubtitles.mayReplace("", isShowing = true, showing = "eng")).isTrue()
        assertThat(FaithfulSubtitles.mayReplace("", isShowing = true, showing = null)).isTrue()
        assertThat(FaithfulSubtitles.mayReplace("", isShowing = true, showing = "ger")).isFalse()
        assertThat(FaithfulSubtitles.mayReplace("", isShowing = false, showing = null)).isFalse()
    }
}
