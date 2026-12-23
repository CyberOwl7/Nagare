package io.github.cyberowl7.nagare.core.model

/**
 * A Stremio-protocol addon the user installed by URL. [transportUrl] is the manifest URL without the trailing
 * "/manifest.json"; resources are fetched relative to it.
 */
data class Addon(
    val transportUrl: String,
    val id: String,
    val name: String,
    val version: String,
    val description: String?,
    val logoUrl: String?,
    val streamTypes: List<String>,
    /** Id prefixes the addon accepts for streams, e.g. "kitsu", "tt". Empty means it didn't say. */
    val streamIdPrefixes: List<String>,
    val enabled: Boolean = true,
    val position: Int = 0,
    /**
     * The manifest lists the "subtitles" resource. Read when installing only (not stored): the player asks every
     * enabled addon for subtitles, and the ones without them answer 404.
     */
    val providesSubtitles: Boolean = false,
) {
    val providesStreams: Boolean get() = streamTypes.isNotEmpty()

    /** Whether Nagare can get episodes from it: it gives streams, for ids [StreamQueryPlanner] asks with. */
    val providesAnime: Boolean
        get() = streamTypes.any { it in QUERY_TYPES } &&
            (streamIdPrefixes.isEmpty() || streamIdPrefixes.any { prefix -> QUERY_IDS.any { it.startsWith(prefix) || prefix.startsWith(it) } })

    companion object {
        /** The types and the starts of the ids in [StreamQueryPlanner]'s queries ("anime" stands for both types). */
        private val QUERY_TYPES = setOf("series", "movie", "anime")
        private val QUERY_IDS = listOf("kitsu:", "tt")

        /** Normalizes what users paste: stremio:// links, trailing slashes, with or without /manifest.json. */
        fun normalizeTransportUrl(input: String): String {
            var url = input.trim()
            if (url.startsWith("stremio://", ignoreCase = true)) url = "https://" + url.substring("stremio://".length)
            if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
                url = "https://$url"
            }
            url = url.trimEnd('/')
            if (url.endsWith("/manifest.json", ignoreCase = true)) url = url.dropLast("/manifest.json".length)
            return url.trimEnd('/')
        }
    }
}

/** A stream request for one addon: `{transportUrl}/stream/{type}/{id}.json`. */
data class StreamQuery(val type: String, val id: String)

/** Builds the ids an addon is queried with for an episode, preferring Kitsu ids (what anime addons index). */
object StreamQueryPlanner {
    fun plan(addon: Addon, mapping: IdMapping, episode: Episode?, episodeNumber: Int, isMovie: Boolean): List<StreamQuery> {
        val type = if (isMovie) "movie" else "series"
        val queries = mutableListOf<StreamQuery>()
        if (mapping.kitsuId != null) {
            val id = if (isMovie) "kitsu:${mapping.kitsuId}" else "kitsu:${mapping.kitsuId}:$episodeNumber"
            queries += StreamQuery(type, id)
        }
        if (mapping.imdbId != null) {
            when {
                isMovie -> queries += StreamQuery("movie", mapping.imdbId)
                episode?.seasonNumber != null && episode.seasonEpisode != null ->
                    queries += StreamQuery("series", "${mapping.imdbId}:${episode.seasonNumber}:${episode.seasonEpisode}")
            }
        }
        val supportedTypes = addon.streamTypes
        // As in the Stremio protocol, an addon is asked for the ids that start with one of its prefixes
        // ("kitsu" and "kitsu:" both match "kitsu:123:4").
        val prefixes = addon.streamIdPrefixes
        return queries
            .filter { q -> prefixes.isEmpty() || prefixes.any { q.id.startsWith(it) } }
            .filter { supportedTypes.isEmpty() || it.type in supportedTypes || "anime" in supportedTypes }
    }
}
