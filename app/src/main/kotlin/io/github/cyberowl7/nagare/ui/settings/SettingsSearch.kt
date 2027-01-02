package io.github.cyberowl7.nagare.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.ui.graphics.vector.ImageVector
import java.text.Normalizer

/** A section of one of Settings' pages: its list key, its heading, and what it holds (for the search). */
internal data class SettingsSection(val key: String, val title: String, val labels: List<String>)

/**
 * The pages behind Settings' rows, and their sections top to bottom. Each section's labels are what the search finds;
 * add a new setting's label here when adding it to its page. [ANILIST] and [DOWNLOADS] are screens of their own.
 */
internal enum class SettingsPage(val title: String, val icon: ImageVector, val sections: List<SettingsSection>) {
    APPEARANCE(
        "Appearance", Icons.Outlined.Palette,
        listOf(
            SettingsSection(
                "Theme", "Theme",
                listOf(
                    "Light or dark", "Dark", "Light", "Follow system", "Colours", "Material You", "Wallpaper colours", "Seasonal",
                    "Hemisphere", "Black background", "AMOLED",
                ),
            ),
            SettingsSection(
                "Text", "Text and size",
                listOf(
                    "Font", "Text size", "Size", "Compact", "Comfy", "Titles", "Romaji", "English", "Native",
                    "Blur unwatched episodes", "Spoilers",
                ),
            ),
            SettingsSection(
                "Region", "Date and time",
                listOf("Clock", "24-hour", "12-hour", "Dates", "Date format"),
            ),
        ),
    ),
    HOME(
        "Home and schedule", Icons.Outlined.Home,
        listOf(
            SettingsSection(
                "Home", "Home screen",
                listOf(
                    "Tab bar", "Open on", "Swap swipe areas", "Floating \"Continue watching\" bar",
                    "\"Continue watching\" episodes shown", "Fast-scroll bar", "Scroll Discover's rows sideways",
                    "Discover feed", "Hidden and ignored shows",
                ),
            ),
            SettingsSection(
                "Schedule", "Schedule",
                listOf("Closest airing at the bottom", "Show \"In 3 hours\"", "Relative time", "Past releases"),
            ),
        ),
    ),
    ANILIST(
        "AniList", Icons.Outlined.Sync,
        listOf(
            SettingsSection(
                "AniList", "AniList",
                listOf("Connect AniList", "Log in", "Sync", "Import a public list"),
            ),
        ),
    ),
    NOTIFICATIONS(
        "Notifications", Icons.Outlined.Notifications,
        listOf(
            SettingsSection(
                "Alerts", "Alerts",
                listOf("When an episode airs", "Remind me before it airs", "When a good stream is up", "Release alerts"),
            ),
            SettingsSection(
                "Background downloads", "Background downloads",
                listOf("Download new episodes in the background", "Only while charging"),
            ),
            SettingsSection(
                "Good stream", "What counts as a good stream",
                listOf("Lowest quality", "Fewest seeders", "Only my preferred release groups"),
            ),
            SettingsSection(
                "Checking", "Checking",
                listOf("Shows to watch", "Check every", "Check now"),
            ),
        ),
    ),
    STREAMS(
        "Streams", Icons.Outlined.Layers,
        listOf(
            SettingsSection(
                "Stream sources", "Stream sources",
                listOf("Stremio addons"),
            ),
            SettingsSection(
                "Streams", "Which streams come first",
                listOf(
                    "Preferred maximum quality", "Prefer dual audio releases", "Avoid HEVC (for older devices)",
                    "Preferred release groups",
                ),
            ),
        ),
    ),
    PLAYBACK(
        "Playback", Icons.Outlined.PlayCircle,
        listOf(
            SettingsSection(
                "Playback", "Episodes",
                listOf(
                    "Start the best stream right away", "Suggest another source when a stream is slow",
                    "Play next episode automatically", "Offer a refresher of the previous episode", "Fill black bars", "Count as watched after",
                ),
            ),
            SettingsSection(
                "Languages", "Sound and subtitles",
                listOf("Audio language", "Subtitle language", "Prefer faithful translations", "Subtitle renderer (ASS/SSA)"),
            ),
        ),
    ),
    CONTROLS(
        "Player controls", Icons.Outlined.TouchApp,
        listOf(
            SettingsSection(
                "Player gestures", "Gestures",
                listOf("Swipes", "Double tap", "Pinch to zoom", "Brightness", "Volume", "Seek"),
            ),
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
    NETWORK(
        "Network and torrents", Icons.Outlined.Wifi,
        listOf(
            SettingsSection(
                "Torrents", "Torrents",
                listOf("Wi-Fi only", "Networks & speed", "Preload the next episode", "Keep downloaded episodes", "Upload limit"),
            ),
            SettingsSection(
                "Advanced torrents", "Advanced",
                listOf("Max connections", "Announce to public trackers too", "Fast disk engine"),
            ),
            SettingsSection(
                "Requests", "Request limits",
                listOf("AniList requests per minute", "Other requests per second, per site", "Artwork downloads at once", "Rate limit"),
            ),
        ),
    ),
    DOWNLOADS(
        "Downloads", Icons.Outlined.Download,
        listOf(
            SettingsSection(
                "Downloads", "Downloads",
                listOf("Downloaded episodes", "Offline"),
            ),
        ),
    ),
    STORAGE(
        "Storage", Icons.Outlined.Storage,
        listOf(
            SettingsSection(
                "Storage", "Space",
                listOf("Episode cache limit", "Episodes on disk", "Artwork cache limit", "Artwork on disk", "Clear cache"),
            ),
            SettingsSection(
                "Artwork", "Artwork",
                listOf("TMDB API key or read access token", "Backdrops"),
            ),
        ),
    ),
    BACKUP(
        "Backup and history", Icons.Outlined.Backup,
        listOf(
            SettingsSection(
                "Backup", "Backup",
                listOf("Back up", "Automatic copies", "Restore", "Undo last restore"),
            ),
            SettingsSection(
                "History", "Watch history",
                listOf("Clear watch history"),
            ),
        ),
    ),
    ABOUT(
        "About", Icons.Outlined.Info,
        listOf(
            SettingsSection(
                "About", "Nagare",
                listOf("Version", "Build", "Licences", "Check for updates"),
            ),
            SettingsSection(
                "Debug", "Debug",
                listOf("Debug mode", "Debug log", "Share debug log"),
            ),
        ),
    );

    val hasOwnScreen get() = this == ANILIST || this == DOWNLOADS
}

/** Pages under one heading in Settings. */
internal data class SettingsGroup(val title: String, val pages: List<SettingsPage>)

/** Settings, top to bottom: how Nagare looks, your list and alerts, watching, the network and storage, the app itself. */
internal val SETTINGS_LAYOUT: List<SettingsGroup> = listOf(
    SettingsGroup("Look & feel", listOf(SettingsPage.APPEARANCE, SettingsPage.HOME)),
    SettingsGroup("Your list", listOf(SettingsPage.ANILIST, SettingsPage.NOTIFICATIONS)),
    SettingsGroup("Watching", listOf(SettingsPage.STREAMS, SettingsPage.PLAYBACK, SettingsPage.CONTROLS)),
    SettingsGroup("Network & storage", listOf(SettingsPage.NETWORK, SettingsPage.DOWNLOADS, SettingsPage.STORAGE)),
    SettingsGroup("App", listOf(SettingsPage.BACKUP, SettingsPage.ABOUT)),
)

/** The search in Settings: which settings match, found by any part of their label (case and accents ignored). */
internal object SettingsSearch {
    data class Hit(val page: SettingsPage, val section: SettingsSection, val label: String)

    /** Labels containing [query], page and section headings first, then labels starting with it, shorter first; at most [limit]. */
    fun find(query: String, limit: Int = 40): List<Hit> {
        val q = fold(query.trim())
        if (q.isEmpty()) return emptyList()
        return SettingsPage.entries
            .flatMap { p ->
                // A page of one section by the same name is one hit, not two.
                val own = if (p.sections.first().title == p.title) emptyList() else listOf(Candidate(p, p.sections.first(), p.title, fold(p.title), true))
                own + p.sections.flatMap { s -> (listOf(s.title) + s.labels).mapIndexed { i, label -> Candidate(p, s, label, fold(label), i == 0) } }
            }
            .filter { it.folded.contains(q) }
            .sortedWith(compareBy({ !it.heading }, { !it.folded.startsWith(q) }, { it.label.length }))
            .map { Hit(it.page, it.section, it.label) }
            .distinct()
            .take(limit)
    }

    private class Candidate(val page: SettingsPage, val section: SettingsSection, val label: String, val folded: String, val heading: Boolean)

    private val MARKS = Regex("""\p{Mn}+""")

    private fun fold(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(MARKS, "")
}
