package io.github.cyberowl7.nagare.core.model

import kotlinx.serialization.Serializable
import java.util.Locale

/** A track the user picked, by what names it in any release: its language, its label and what kind of track it is. */
@Serializable
data class TrackPick(val language: String? = null, val label: String? = null, val kind: TrackKind = TrackKind.MAIN)

/** What separates tracks of one language: full subtitles or only signs and songs, a dub or a commentary. */
@Serializable
enum class TrackKind { MAIN, SIGNS, COMMENTARY }

/**
 * What the player remembers for one show: the audio and subtitle tracks picked, whether subtitles are off, and the
 * subtitle delay of each release it was set for (a delay only fits the release whose timing it corrects).
 */
@Serializable
data class ShowPlayback(
    val audio: TrackPick? = null,
    val subtitle: TrackPick? = null,
    val subtitlesOff: Boolean = false,
    /** Subtitle delay (ms) by release ([TrackMemory.releaseId]); only the most recent few are kept. */
    val delays: Map<String, Long> = emptyMap(),
    val updatedAt: Long = 0,
) {
    /** The delay set for [release]; 0 for any other release, or when the release isn't known. */
    fun delayFor(release: String?): Long = release?.let { delays[it] } ?: 0L

    /** With [ms] as [release]'s delay (0 forgets it); without a known release nothing is kept. */
    fun withDelay(release: String?, ms: Long): ShowPlayback {
        if (release == null) return this
        val others = delays - release
        val kept = if (ms == 0L) others else (others.entries.toList().takeLast(TrackMemory.MAX_DELAYS - 1).associate { it.key to it.value } + (release to ms))
        return copy(delays = kept)
    }
}

/**
 * Finds a remembered track among another file's tracks. Releases number and order their tracks differently, so a
 * track is matched by language and kind, then by label, and never by position. When that doesn't single one out,
 * there's no match and the player keeps its automatic pick (the preferred language), rather than guessing.
 */
object TrackMemory {
    const val MAX_DELAYS = 8

    /** One of the file's tracks, as [match] compares them. */
    data class Candidate(val language: String?, val label: String?, val forced: Boolean = false)

    /** The index in [candidates] of the track that [pick] remembers, or null when none matches unambiguously. */
    fun match(pick: TrackPick, candidates: List<Candidate>): Int? {
        val language = normalizeLanguage(pick.language)
        val label = normalizeLabel(pick.label)
        if (language == null && label == null) return null
        val indexed = candidates.withIndex()
        val sameLanguage = indexed.filter { normalizeLanguage(it.value.language) == language }
        if (language == null) {
            // Nothing names a language: only an identical label is the same track.
            return sameLanguage.singleOrNull { normalizeLabel(it.value.label) == label }?.index
        }
        val sameKind = sameLanguage.filter { kindOf(it.value.label, it.value.forced) == pick.kind }
        sameKind.singleOrNull()?.let { return it.index }
        if (label == null) return null
        return sameKind.singleOrNull { normalizeLabel(it.value.label) == label }?.index
    }

    /** What kind of track a label and the forced flag describe. */
    fun kindOf(label: String?, forced: Boolean): TrackKind {
        val l = label?.lowercase().orEmpty()
        return when {
            "comment" in l -> TrackKind.COMMENTARY
            forced || "sign" in l || "song" in l || "forced" in l -> TrackKind.SIGNS
            else -> TrackKind.MAIN
        }
    }

    /** The pick to remember for a track. */
    fun pickOf(language: String?, label: String?, forced: Boolean) =
        TrackPick(normalizeLanguage(language), label?.trim()?.takeIf { it.isNotEmpty() }, kindOf(label, forced))

    /**
     * Which release a stream is, for its subtitle delay: the release group when known (its episodes share their
     * timing), else the torrent (a batch's episodes do too). Null when neither is known: then no delay is kept.
     */
    fun releaseId(releaseGroup: String?, infoHash: String?): String? =
        releaseGroup?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { "group:$it" }
            ?: infoHash?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { "torrent:$it" }

    /** "ja", "jpn", "ja-JP" and "JPN" are all "ja"; undetermined is null. */
    fun normalizeLanguage(code: String?): String? {
        val primary = code?.trim()?.lowercase()?.split('-', '_')?.firstOrNull()?.takeIf { it.isNotEmpty() && it != "und" } ?: return null
        if (primary.length != 3) return primary
        BIBLIOGRAPHIC[primary]?.let { return it }
        return twoLetter[primary] ?: primary
    }

    private fun normalizeLabel(label: String?): String? =
        label?.lowercase()?.filter { it.isLetterOrDigit() }?.takeIf { it.isNotEmpty() }

    private val twoLetter: Map<String, String> by lazy {
        Locale.getISOLanguages().mapNotNull { two -> runCatching { Locale.forLanguageTag(two).isO3Language }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { it to two } }.toMap()
    }

    /** ISO 639-2/B codes, which Java's three-letter codes (639-2/T) don't cover. */
    private val BIBLIOGRAPHIC = mapOf(
        "alb" to "sq", "arm" to "hy", "baq" to "eu", "bur" to "my", "chi" to "zh", "cze" to "cs", "dut" to "nl",
        "fre" to "fr", "geo" to "ka", "ger" to "de", "gre" to "el", "ice" to "is", "mac" to "mk", "mao" to "mi",
        "may" to "ms", "per" to "fa", "rum" to "ro", "slo" to "sk", "tib" to "bo", "wel" to "cy",
    )
}
