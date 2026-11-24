package io.github.cyberowl7.nagare.player

import io.github.cyberowl7.nagare.core.model.Stream
import io.github.cyberowl7.nagare.core.model.StreamSource
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Everything the player needs to start one episode; passed between screens as JSON. */
@Serializable
data class PlaybackRequest(
    val anilistId: Int,
    val episode: Int,
    val title: String,
    val streamKey: String,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val trackers: List<String> = emptyList(),
    val fileNameHint: String? = null,
    val url: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val bingeGroup: String? = null,
) {
    val source: StreamSource
        get() = if (infoHash != null) {
            StreamSource.Torrent(infoHash, fileIdx, trackers, fileNameHint)
        } else {
            StreamSource.Http(url!!, headers)
        }

    fun encode(): String = Json.encodeToString(serializer(), this)

    companion object {
        fun decode(json: String): PlaybackRequest = Json.decodeFromString(serializer(), json)

        fun from(anilistId: Int, episode: Int, title: String, stream: Stream): PlaybackRequest = when (val s = stream.source) {
            is StreamSource.Torrent -> PlaybackRequest(
                anilistId, episode, title, stream.key,
                infoHash = s.infoHash, fileIdx = s.fileIdx, trackers = s.trackers, fileNameHint = s.fileNameHint,
                bingeGroup = stream.bingeGroup,
            )
            is StreamSource.Http -> PlaybackRequest(
                anilistId, episode, title, stream.key, url = s.url, headers = s.headers, bingeGroup = stream.bingeGroup,
            )
        }
    }
}
