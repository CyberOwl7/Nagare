package io.github.cyberowl7.nagare.core.model

/** How a related AniList entry relates to another (only the kinds the app treats differently are named). */
enum class RelationType {
    PREQUEL, SEQUEL, PARENT, SIDE_STORY, SPIN_OFF, ALTERNATIVE, SUMMARY, CHARACTER, OTHER;

    companion object {
        fun parse(value: String?): RelationType = entries.firstOrNull { it.name == value } ?: OTHER
    }
}

data class AnimeRelation(val type: RelationType, val anime: Anime)

/** A recommended anime and how strongly AniList users recommend it. */
data class Recommendation(val anime: Anime, val rating: Int)

/** Everything the show page shows beyond [anime] itself. Relations only include anime, never manga. */
data class AnimeDetails(
    val anime: Anime,
    val relations: List<AnimeRelation> = emptyList(),
    val recommendations: List<Recommendation> = emptyList(),
    val studios: List<String> = emptyList(),
)
