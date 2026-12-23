package io.github.cyberowl7.nagare.player

import io.github.cyberowl7.nagare.core.model.Stream
import io.github.cyberowl7.nagare.core.model.StreamSource
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Everything the player needs to start one episode; passed between screens as JSON. Without a stream (see [auto])
 * the player finds the streams itself and starts the best one.
 */
@Serializable
data class PlaybackRequest(
    val anilistId: Int,
    val episode: Int,
    val title: String,
    val streamKey: String = "",
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val trackers: List<String> = emptyList(),
    val fileNameHint: String? = null,
    val url: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val bingeGroup: String? = null,
    /** The release group, when the stream names one: what the player remembers a subtitle delay by. */
    val releaseGroup: String? = null,
) {
    /** True when no stream was picked yet: the player picks the best one. */
    val isAuto: Boolean get() = infoHash == null && url == null

    fun sameEpisode(other: PlaybackRequest): Boolean = anilistId == other.anilistId && episode == other.episode

    /** Whether [other] plays from the same download: the same torrent (maybe another file of it), or the same link. */
    fun sameDownload(other: PlaybackRequest): Boolean = infoHash == other.infoHash && (infoHash != null || url == other.url)

    val source: StreamSource
        get() = when {
            infoHash != null -> StreamSource.Torrent(infoHash, fileIdx, trackers, fileNameHint)
            url != null -> StreamSource.Http(url, headers)
            else -> throw IllegalStateException("No stream picked yet")
        }

    fun encode(): String = Json.encodeToString(serializer(), this)

    companion object {
        fun decode(json: String): PlaybackRequest = Json.decodeFromString(serializer(), json)

        /** A request the player resolves itself, starting the best stream for [episode]. */
        fun auto(anilistId: Int, episode: Int, title: String) = PlaybackRequest(anilistId, episode, title)

        /** "Show · Episode 3", or "Show · Movie". */
        fun title(show: String, episode: Int, isMovie: Boolean) = "$show · " + if (isMovie) "Movie" else "Episode $episode"

        /** A [title] in two: the show, and "Episode 3" or "Movie"; null when it names neither. */
        fun split(title: String): Pair<String, String?> {
            val at = title.lastIndexOf(" · ")
            val what = if (at < 0) "" else title.substring(at + 3)
            return if (what == "Movie" || what.startsWith("Episode ")) title.take(at) to what else title to null
        }

        /** [title] for another [episode] of the show that [current], an earlier [title], names. */
        fun retitle(current: String, episode: Int, isMovie: Boolean) = title(split(current).first, episode, isMovie)

        fun from(anilistId: Int, episode: Int, title: String, stream: Stream): PlaybackRequest = when (val s = stream.source) {
            is StreamSource.Torrent -> PlaybackRequest(
                anilistId, episode, title, stream.key,
                infoHash = s.infoHash, fileIdx = s.fileIdx, trackers = s.trackers, fileNameHint = s.fileNameHint,
                bingeGroup = stream.bingeGroup, releaseGroup = stream.releaseGroup,
            )
            is StreamSource.Http -> PlaybackRequest(
                anilistId, episode, title, stream.key, url = s.url, headers = s.headers, bingeGroup = stream.bingeGroup,
                releaseGroup = stream.releaseGroup,
            )
        }
    }
}
