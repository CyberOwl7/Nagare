package io.github.cyberowl7.nagare.ui.settings

import java.text.Normalizer

/** A section of the Settings page: its list key, its heading, and what it holds (for the search). */
internal data class SettingsSection(val key: String, val title: String, val labels: List<String>)

/** Sections under one heading on the Settings page. */
internal data class SettingsGroup(val title: String, val sections: List<SettingsSection>) {
    val key get() = "group-$title"
}

/**
 * The Settings page, top to bottom: from how Nagare looks, through your list and alerts, watching, the network and
 * storage, to the app itself. Each section's labels are what the search finds; add a new setting's label here when
 * adding it to the page.
 */
internal val SETTINGS_LAYOUT: List<SettingsGroup> = listOf(
    SettingsGroup(
        "Look & feel",
        listOf(
            SettingsSection(
                "Theme", "Theme",
                listOf(
                    "Light or dark", "Dark", "Light", "Follow system", "Colours", "Material You", "Wallpaper colours",
                    "Seasonal", "Hemisphere", "Black background", "AMOLED", "Font", "Text size", "Size", "Compact", "Comfy",
                    "Titles", "Romaji", "English", "Native", "Blur unwatched episodes", "Spoilers",
                ),
            ),
            SettingsSection(
                "Home", "Home screen",
                listOf(
                    "Tab bar", "Open on", "Swap swipe areas", "Floating \"Continue watching\" bar",
                    "\"Continue watching\" episodes shown", "Fast-scroll bar", "Scroll Discover's rows sideways", "Discover feed",
                ),
            ),
            SettingsSection(
                "Schedule", "Schedule",
                listOf("Closest airing at the bottom", "Show \"In 3 hours\"", "Relative time", "Past releases"),
            ),
            SettingsSection("Region", "Region", listOf("Clock", "24-hour", "12-hour", "Dates", "Date format")),
        ),
    ),
    SettingsGroup(
        "Your list",
        listOf(
            SettingsSection("AniList", "AniList", listOf("Connect AniList", "Log in", "Sync", "Import a public list")),
            SettingsSection(
                "Notifications", "Notifications",
                listOf(
                    "When an episode airs", "Remind me before it airs", "When a good stream is up",
                    "Download new episodes in the background", "Only while charging", "Lowest quality", "Fewest seeders",
                    "Only my preferred release groups", "Shows to watch", "Check every", "Check now", "Release alerts",
                ),
            ),
        ),
    ),
    SettingsGroup(
        "Watching",
        listOf(
            SettingsSection("Stream sources", "Stream sources", listOf("Addons", "Stremio")),
            SettingsSection(
                "Streams", "Streams",
                listOf("Preferred maximum quality", "Prefer dual audio releases", "Avoid HEVC (for older devices)", "Preferred release groups"),
            ),
            SettingsSection(
                "Playback", "Playback",
                listOf(
                    "Start the best stream right away", "Suggest another source when a stream is slow",
                    "Play next episode automatically", "Preferred audio language", "Preferred subtitle language",
                    "Subtitle renderer (ASS/SSA)", "Subtitles", "Fill black bars", "Count as watched after",
                ),
            ),
            SettingsSection("Player gestures", "Player gestures", listOf("Swipes", "Double tap", "Pinch to zoom", "Brightness", "Volume", "Seek")),
            SettingsSection(
                "Leaving the player", "Leaving the player",
                listOf(
                    "When Nagare leaves the screen while playing", "Picture-in-picture", "Background audio",
                    "Back goes to picture-in-picture", "Seek buttons in picture-in-picture", "Seek buttons jump",
                ),
            ),
            SettingsSection(
                "Player notification", "Player notification",
                listOf("Media notification", "Seek buttons", "Next episode button", "Close button", "Show artwork"),
            ),
        ),
    ),
    SettingsGroup(
        "Network & storage",
        listOf(
            SettingsSection(
                "Torrents", "Torrents",
                listOf(
                    "Wi-Fi only", "Networks & speed", "Max connections", "Announce to public trackers too",
                    "Preload the next episode", "Fast disk engine", "Upload limit", "Keep downloaded episodes",
                ),
            ),
            SettingsSection(
                "Requests", "Request limits",
                listOf("AniList requests per minute", "Other requests per second, per site", "Artwork downloads at once", "Rate limit"),
            ),
            SettingsSection("Artwork", "Artwork", listOf("TMDB API key or read access token", "Backdrops")),
            SettingsSection(
                "Storage", "Storage",
                listOf("Downloads", "Episode cache limit", "Episodes on disk", "Artwork cache limit", "Artwork on disk", "Clear cache"),
            ),
        ),
    ),
    SettingsGroup(
        "App",
        listOf(
            SettingsSection("Data", "Data", listOf("Back up", "Automatic copies", "Restore", "Undo last restore", "Clear watch history")),
            SettingsSection("Debug", "Debug", listOf("Debug mode", "Debug log", "Share debug log")),
            SettingsSection("About", "About", listOf("Version", "Build", "License", "Check for updates")),
        ),
    ),
)

/** The page's list items in order: each group's heading, then its sections. */
internal val SETTINGS_ITEM_KEYS: List<String> = SETTINGS_LAYOUT.flatMap { g -> listOf(g.key) + g.sections.map { it.key } }

/** The search on the Settings page: which settings match, found by any part of their label (case and accents ignored). */
internal object SettingsSearch {
    data class Hit(val section: SettingsSection, val label: String)

    /** Labels containing [query], section headings first, then labels starting with it, shorter first; at most [limit]. */
    fun find(query: String, layout: List<SettingsGroup> = SETTINGS_LAYOUT, limit: Int = 40): List<Hit> {
        val q = fold(query.trim())
        if (q.isEmpty()) return emptyList()
        return layout.flatMap { it.sections }
            .flatMap { s -> (listOf(s.title) + s.labels).mapIndexed { i, label -> Candidate(s, label, fold(label), i == 0) } }
            .filter { it.folded.contains(q) }
            .sortedWith(compareBy({ !it.heading }, { !it.folded.startsWith(q) }, { it.label.length }))
            .map { Hit(it.section, it.label) }
            .distinct()
            .take(limit)
    }

    private class Candidate(val section: SettingsSection, val label: String, val folded: String, val heading: Boolean)

    private val MARKS = Regex("""\p{Mn}+""")

    private fun fold(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(MARKS, "")
}
