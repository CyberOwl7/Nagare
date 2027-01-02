package io.github.cyberowl7.nagare.core.model

/** An anime as described by AniList, the app's catalog and tracking backbone. */
data class Anime(
    val id: Int,
    val title: AnimeTitle,
    val coverUrl: String? = null,
    val bannerUrl: String? = null,
    val color: String? = null,
    val description: String? = null,
    val format: AnimeFormat = AnimeFormat.UNKNOWN,
    val status: AiringStatus = AiringStatus.UNKNOWN,
    val episodes: Int? = null,
    val durationMinutes: Int? = null,
    val season: String? = null,
    val seasonYear: Int? = null,
    val genres: List<String> = emptyList(),
    val averageScore: Int? = null,
    val malId: Int? = null,
    val nextAiringEpisode: Int? = null,
    val nextAiringAtEpochSec: Long? = null,
) {
    val isMovie: Boolean get() = format == AnimeFormat.MOVIE

    /**
     * Episodes that can be watched now: aired ones for airing shows, else the announced count.
     * Movies always have one.
     */
    val availableEpisodes: Int?
        get() = when {
            isMovie -> 1
            nextAiringEpisode != null -> nextAiringEpisode - 1
            else -> episodes
        }

    /** Episodes to list: as [known] (the metadata) has them, else by number only, up to the last one that's out. */
    fun listed(known: List<Episode>): List<Episode> {
        val count = availableEpisodes ?: maxOf(known.maxOfOrNull { it.number } ?: 0, known.size)
        val byNumber = known.associateBy { it.number }
        return (1..count).map { byNumber[it] ?: Episode(it) }
    }
}

data class AnimeTitle(
    val romaji: String? = null,
    val english: String? = null,
    val native: String? = null,
) {
    fun preferred(language: TitleLanguage = TitleLanguage.ROMAJI): String {
        val ordered = when (language) {
            TitleLanguage.ROMAJI -> listOf(romaji, english, native)
            TitleLanguage.ENGLISH -> listOf(english, romaji, native)
            TitleLanguage.NATIVE -> listOf(native, romaji, english)
        }
        return ordered.firstOrNull { !it.isNullOrBlank() } ?: "?"
    }
}

enum class TitleLanguage { ROMAJI, ENGLISH, NATIVE }

enum class AnimeFormat {
    TV, TV_SHORT, MOVIE, SPECIAL, OVA, ONA, MUSIC, UNKNOWN;

    companion object {
        fun parse(value: String?): AnimeFormat = entries.firstOrNull { it.name == value } ?: UNKNOWN
    }
}

enum class AiringStatus {
    FINISHED, RELEASING, NOT_YET_RELEASED, CANCELLED, HIATUS, UNKNOWN;

    companion object {
        fun parse(value: String?): AiringStatus = entries.firstOrNull { it.name == value } ?: UNKNOWN
    }
}

/** Per-episode metadata (titles, thumbnails, TVDB numbering) from the ani.zip mapping service. */
data class Episode(
    val number: Int,
    val title: String? = null,
    val overview: String? = null,
    val thumbnailUrl: String? = null,
    val airDate: String? = null,
    val runtimeMinutes: Int? = null,
    /** Season/episode numbering used by TVDB/IMDb-based addons (Cinemeta ids). */
    val seasonNumber: Int? = null,
    val seasonEpisode: Int? = null,
)

/** Cross-database ids for one AniList entry; addons are queried by Kitsu or IMDb id. */
data class IdMapping(
    val anilistId: Int,
    val kitsuId: Int? = null,
    val malId: Int? = null,
    val imdbId: String? = null,
    val tvdbId: Int? = null,
)

/** A page of catalog results. */
data class AnimePage(val items: List<Anime>, val hasNextPage: Boolean)
