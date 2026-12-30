package io.github.cyberowl7.nagare.core.model

import kotlin.math.abs

/**
 * Tells how close an English translation stays to the Japanese, and whether another file's subtitles fit an episode.
 *
 * No subtitle source says how faithful its translation is, so it's read from the words: a translation that keeps
 * "Tanaka-san" and "senpai" follows what's said, one that turns them into "Mr. Tanaka" and "dude" was rewritten for a
 * Western audience. That's a sign, not proof, and says nothing about a show whose characters use no honorifics: there
 * nothing counts as better, and the episode's own subtitles stay.
 */
object FaithfulSubtitles {
    /** What an episode's subtitles are measured by. */
    data class Score(val honorificsPer100: Double, val slangPer100: Double, val honorificLines: Int) {
        val value: Double get() = honorificsPer100.coerceAtMost(MAX_RATE) - 2 * slangPer100.coerceAtMost(MAX_RATE / 2)
    }

    /**
     * Whether a file names a track as the one with honorifics: by its label, or by the language "enm" (Middle English),
     * which releases use for it so that players can tell it from the plain English track.
     */
    fun isHonorificsTrack(language: String?, label: String?): Boolean =
        label?.contains("honorific", ignoreCase = true) == true && !NO_HONORIFICS.containsMatchIn(label) ||
            TrackMemory.normalizeLanguage(language) == HONORIFICS_LANGUAGE

    /** Whether [language] is English, the honorifics variant included. */
    fun isEnglish(language: String?): Boolean = TrackMemory.normalizeLanguage(language).let { it == "en" || it == HONORIFICS_LANGUAGE }

    /** Whether a track can be in English: many small groups' files don't say. Then its text tells ([isEnglishText]). */
    fun mayBeEnglish(language: String?): Boolean = isEnglish(language) || saysNoLanguage(language)

    /**
     * Whether a file's own track is the English dialogue with honorifics. Other languages have such tracks too
     * ("German (Honorifics)", language "ger").
     */
    fun isEnglishHonorifics(language: String?, label: String?, forced: Boolean = false): Boolean =
        mayBeEnglish(language) && promise(language, label, null, forced) == PROMISE_HONORIFICS

    /**
     * Whether "Prefer faithful translations" may replace the track showing, in [showing], without being asked: it's for
     * English subtitles only. With no [preferred] language set, the player picks the track, so that one's language tells.
     */
    fun mayReplace(preferred: String, isShowing: Boolean, showing: String?): Boolean =
        if (preferred.isBlank()) isShowing && mayBeEnglish(showing) else isEnglish(preferred)

    fun saysNoLanguage(language: String?): Boolean = TrackMemory.normalizeLanguage(language) == null

    fun isEnglishText(lines: List<SubtitleLine>): Boolean = lines.count { ENGLISH.containsMatchIn(it.text) } >= lines.size * ENGLISH_SHARE

    /**
     * How promising a track is before its text was read, to read the likeliest first: honorifics tracks, then those
     * that don't come from a streaming service, then the services' own. Null for one that isn't whole dialogue, or is
     * the text of the dub.
     */
    fun promise(language: String?, label: String?, release: String?, forced: Boolean = false): Int? = when {
        TrackMemory.kindOf(label, forced) != TrackKind.MAIN || label != null && DUB_TEXT.containsMatchIn(label) -> null
        isHonorificsTrack(language, label) -> PROMISE_HONORIFICS
        OFFICIAL.containsMatchIn(label.orEmpty()) || OFFICIAL.containsMatchIn(release.orEmpty()) -> 0
        else -> 1
    }

    /**
     * The order to look into releases by their [title]s in: groups known to translate, or to collect fansubs' tracks in
     * one file, then the others, then the services'. Only a hint to find something sooner; what counts is the text.
     */
    fun releaseOrder(title: String): Int = when {
        FANSUBS.containsMatchIn(title) -> 0
        !OFFICIAL.containsMatchIn(title) -> 1
        else -> 2
    }

    fun score(lines: List<SubtitleLine>): Score {
        if (lines.isEmpty()) return Score(0.0, 0.0, 0)
        fun count(r: Regex) = lines.count { r.containsMatchIn(it.text) }
        val honorifics = count(HONORIFIC)
        return Score(honorifics * 100.0 / lines.size, count(SLANG) * 100.0 / lines.size, honorifics)
    }

    /**
     * Whether [candidate] is clearly closer to the Japanese than [current] (null: its text isn't known), not just by a
     * line or two. One its makers [marked] as the honorifics version only has to live up to that. In an episode where
     * hardly anyone is addressed that way, a few lines tell the two apart if [current] has none at all.
     */
    fun isBetter(candidate: Score, current: Score?, marked: Boolean = false): Boolean {
        if (current?.honorificLines == 0 && candidate.honorificLines >= MIN_LINES_OVER_NONE && candidate.value > current.value) return true
        val lead = if (marked) MIN_RATE_MARKED else MIN_RATE
        return candidate.honorificsPer100 >= lead && candidate.value >= (current?.value ?: 0.0) + lead
    }

    /**
     * Whether two files hold the same translation, possibly retimed or with a few lines changed: most of the shorter
     * one's lines are in the other word for word.
     */
    fun isSameTranslation(a: List<SubtitleLine>, b: List<SubtitleLine>): Boolean {
        fun words(l: List<SubtitleLine>) = l.mapNotNullTo(HashSet()) { line ->
            line.text.lowercase().filter { it.isLetterOrDigit() }.takeIf { it.length >= MIN_COMPARED }
        }
        val x = words(a)
        val y = words(b)
        val smaller = minOf(x.size, y.size)
        return smaller > 0 && x.count { it in y } >= smaller * SAME_SHARE
    }

    /**
     * How far [candidate]'s times must move to fit those of [reference], the subtitles made for the file playing. Null
     * when no single shift fits: another cut of the episode, or breaks of another length in the middle.
     */
    fun shiftToFit(candidate: List<SubtitleLine>, reference: List<SubtitleLine>): Long? {
        val from = candidate.map { it.startMs }.distinct().sorted()
        val to = reference.map { it.startMs }.distinct().sorted()
        if (from.size < MIN_LINES || to.size < MIN_LINES) return null
        // Translators split lines differently, but most start with the same speech: the right shift is the one that
        // the most pairs agree on.
        val votes = IntArray((2 * MAX_SHIFT_MS / BIN_MS).toInt() + 1)
        forPairs(from, to, -MAX_SHIFT_MS..MAX_SHIFT_MS) { votes[((it + MAX_SHIFT_MS) / BIN_MS).toInt()]++ }
        val bin = votes.indices.maxByOrNull { b -> (b - 1..b + 1).sumOf { votes.getOrElse(it) { 0 } } } ?: return null
        val at = bin * BIN_MS - MAX_SHIFT_MS
        val near = mutableListOf<Long>()
        forPairs(from, to, at - BIN_MS until at + 2 * BIN_MS) { near += it }
        if (near.isEmpty()) return null
        val shift = near.sorted()[near.size / 2]
        // It has to hold all through the episode, not only up to the first break.
        val fits = from.chunked((from.size + PARTS - 1) / PARTS).all { part ->
            part.count { f -> hasNear(to, f + shift) } >= part.size * MIN_MATCHED
        }
        return shift.takeIf { fits }
    }

    /** Whether [candidate] covers the dialogue [reference] does; without one, whether it has enough lines to be an episode's. */
    fun isWhole(candidate: List<SubtitleLine>, reference: List<SubtitleLine>?): Boolean =
        candidate.size >= MIN_LINES && (reference == null || candidate.size >= reference.size * 0.6)

    /** Calls [use] with how far each of [to] is from each of [from] (both sorted), where that's in [range]. */
    private inline fun forPairs(from: List<Long>, to: List<Long>, range: LongRange, use: (Long) -> Unit) {
        var first = 0
        for (f in from) {
            while (first < to.size && to[first] - f < range.first) first++
            var i = first
            while (i < to.size && to[i] - f <= range.last) use(to[i++] - f)
        }
    }

    private fun hasNear(sorted: List<Long>, t: Long): Boolean {
        val i = sorted.binarySearch(t).let { if (it < 0) -it - 1 else it }
        return listOfNotNull(sorted.getOrNull(i), sorted.getOrNull(i - 1)).any { abs(it - t) <= TOLERANCE_MS }
    }

    const val HONORIFICS_LANGUAGE = "enm"

    /** [promise] of a whole track with honorifics. */
    const val PROMISE_HONORIFICS = 2

    /** Lines with honorifics per hundred that count as keeping them, and by how much a better translation must lead. */
    private const val MIN_RATE = 2.0
    private const val MIN_RATE_MARKED = 0.5
    private const val MAX_RATE = 20.0
    private const val MIN_LINES_OVER_NONE = 3

    /** Shorter lines ("Yes!") are the same in any translation. */
    private const val MIN_COMPARED = 10
    private const val SAME_SHARE = 0.6

    private const val MIN_LINES = 40
    private const val MAX_SHIFT_MS = 120_000L
    private const val BIN_MS = 100L
    private const val TOLERANCE_MS = 250L
    private const val PARTS = 4
    private const val MIN_MATCHED = 0.4

    private val HONORIFIC = Regex("""\p{L}-(san|sama|kun|chan|tan|dono|senpai|sempai|sensei|nii|nee|niisan|neesan|niichan|neechan)\b|\b([Ss]enpai|[Ss]empai|[Ss]ensei|[Oo]nii|[Oo]nee|[Oo]jou-?sama)\b""")

    /** Words that aren't in any anime's Japanese; only ones that mean nothing else. */
    private val SLANG = Regex("""\b(y'all|ain't|bruh|dude|dudes|simp|simping|cringe|sus|yeet|lowkey|no cap|vibes?|rizz|homies?|bestie|girlboss|mansplain\w*)\b""", RegexOption.IGNORE_CASE)

    private val FANSUBS = Regex(
        """\b(gjm|kaleido|mtbb|minimtbb|motsugen|sneedsugen|lostyears|arg0|9volt|commie|chihiro|fff|underwater|doki|vivid|utw|coalgirls|asenshi|nyanpasu|tenrai-sensei|""" +
            """honorifics?)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** Words few lines of English go without for long, and that other languages' subtitles don't have. */
    private val ENGLISH = Regex("""\b(the|you|you're|is|it's|that|what|this|and|to|of|i'm)\b""", RegexOption.IGNORE_CASE)
    private const val ENGLISH_SHARE = 0.3

    private val NO_HONORIFICS = Regex("""\b(no|non|without|w/o)[ -]*honorific""", RegexOption.IGNORE_CASE)
    private val DUB_TEXT = Regex("""\b(sdh|cc|dub|dubtitles?|closed captions?)\b""", RegexOption.IGNORE_CASE)

    /**
     * Streaming services, and groups that release those services' subtitles as they are (or other groups' work in a
     * smaller file): what they have is seldom a translation of their own.
     */
    private val OFFICIAL = Regex(
        """\b(cr|crunchyroll|funi|funimation|nf|netflix|hidi|hidive|amzn|amazon|dsnp|disney\+?|hulu|bili|bilibili|adn|b-global|muse|official|""" +
            """subsplease|erai-raws|horriblesubs|nc-raws|toonshub|varyg|judas|asw|ember|dkb|yuisubs|anime time|hr|raze|valenciano|amzero|yameii)\b""",
        RegexOption.IGNORE_CASE,
    )
}
