package io.github.cyberowl7.nagare.downloads

/**
 * What a queued download is, kept in its WorkManager tags: WorkInfo doesn't carry a work's input, and the Downloads
 * screen lists the queue from WorkInfos alone.
 */
object DownloadTags {
    private const val ANIME = "dl-anime:"
    private const val EPISODE = "dl-episode:"
    private const val TITLE = "dl-title:"

    fun of(anilistId: Int, episode: Int, title: String): List<String> = listOf("$ANIME$anilistId", "$EPISODE$episode", "$TITLE$title")

    /** The download [tags] describe; null for one queued before downloads were tagged. */
    fun read(tags: Set<String>): Tagged? {
        val anime = tags.firstNotNullOfOrNull { it.removePrefixOrNull(ANIME)?.toIntOrNull() } ?: return null
        val episode = tags.firstNotNullOfOrNull { it.removePrefixOrNull(EPISODE)?.toIntOrNull() } ?: return null
        val title = tags.firstNotNullOfOrNull { it.removePrefixOrNull(TITLE) } ?: "Episode $episode"
        return Tagged(anime, episode, title)
    }

    data class Tagged(val anilistId: Int, val episode: Int, val title: String)

    private fun String.removePrefixOrNull(prefix: String): String? = if (startsWith(prefix)) substring(prefix.length) else null
}
