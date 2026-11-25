package io.github.cyberowl7.nagare.core.model

/** The built-in rows of the Discover feed. */
enum class FeedSection(val title: String) {
    HERO("Trending spotlight"),
    FOR_YOU("For you"),
    TRENDING("Trending now"),
    SEASON("This season"),
    NEXT_SEASON("Coming next season"),
    TOP_RATED("Top rated"),
    POPULAR("All-time popular"),
    GENRES("Genres"),
}

/** One row of the feed: a built-in [section], or a row of one [genre] the user pinned. */
data class FeedRow(val section: FeedSection? = null, val genre: String? = null, val visible: Boolean = true) {
    init {
        require((section == null) != (genre == null)) { "A feed row is either a section or a genre" }
    }

    val key: String get() = section?.name ?: "$GENRE_PREFIX$genre"
    val title: String get() = section?.title ?: genre.orEmpty()

    companion object {
        const val GENRE_PREFIX = "genre:"
    }
}

/**
 * The user's Discover feed: which rows show, in what order, plus pinned genre rows. Stored as one string, e.g.
 * `HERO,-FOR_YOU,TRENDING,genre:Mecha,...` (a leading `-` hides a row).
 */
data class FeedLayout(val rows: List<FeedRow> = DEFAULT_ROWS, val hideInLibrary: Boolean = true) {
    val visibleRows: List<FeedRow> get() = rows.filter { it.visible }

    fun isVisible(section: FeedSection): Boolean = rows.any { it.section == section && it.visible }

    fun serialize(): String = rows.joinToString(",") { (if (it.visible) "" else "-") + it.key.replace(",", " ") }

    fun toggle(key: String): FeedLayout = copy(rows = rows.map { if (it.key == key) it.copy(visible = !it.visible) else it })

    /** Moves the row [key] by [delta] places (negative = up). */
    fun move(key: String, delta: Int): FeedLayout {
        val i = rows.indexOfFirst { it.key == key }
        if (i < 0) return this
        val j = (i + delta).coerceIn(0, rows.lastIndex)
        if (i == j) return this
        val list = rows.toMutableList()
        list.add(j, list.removeAt(i))
        return copy(rows = list)
    }

    /** Pins a row of [genre] (after the built-in rows); no-op when it's already there. */
    fun addGenre(genre: String): FeedLayout {
        val name = genre.trim().replace(",", " ")
        if (name.isEmpty() || rows.any { it.genre.equals(name, ignoreCase = true) }) return this
        val beforeGenres = rows.indexOfFirst { it.section == FeedSection.GENRES }.takeIf { it >= 0 } ?: rows.size
        return copy(rows = rows.toMutableList().apply { add(beforeGenres, FeedRow(genre = name)) })
    }

    /** Removes a pinned genre row; built-in rows can only be hidden. */
    fun removeGenre(genre: String): FeedLayout = copy(rows = rows.filterNot { it.genre == genre })

    companion object {
        val DEFAULT_ROWS: List<FeedRow> = FeedSection.entries.map { FeedRow(section = it) }

        /** Parses [stored]; sections it doesn't mention (added in a later version) are appended, visible. */
        fun parse(stored: String?, hideInLibrary: Boolean = true): FeedLayout {
            if (stored.isNullOrBlank()) return FeedLayout(hideInLibrary = hideInLibrary)
            val rows = stored.split(',').mapNotNull { raw ->
                val token = raw.trim()
                val visible = !token.startsWith("-")
                val key = token.removePrefix("-")
                when {
                    key.startsWith(FeedRow.GENRE_PREFIX) ->
                        key.removePrefix(FeedRow.GENRE_PREFIX).takeIf { it.isNotBlank() }?.let { FeedRow(genre = it, visible = visible) }
                    else -> FeedSection.entries.firstOrNull { it.name == key }?.let { FeedRow(section = it, visible = visible) }
                }
            }.distinctBy { it.key }
            val missing = FeedSection.entries.filter { s -> rows.none { it.section == s } }.map { FeedRow(section = it) }
            return FeedLayout(rows + missing, hideInLibrary)
        }
    }
}
