package io.github.cyberowl7.nagare.player

import io.github.cyberowl7.nagare.core.data.repo.Translation
import io.github.cyberowl7.nagare.core.data.repo.TranslationSearch
import java.io.File

/** Why a search found no translation closer to the Japanese: there may be none, or it couldn't tell. */
internal fun TranslationSearch.whyNone(): String = when {
    unfitting != null -> "$unfitting is closer to the Japanese, but its timing doesn't fit this video"
    failed > 0 -> "Nothing better found, but ${count(failed, "release")} couldn't be read. Try again in a while"
    releases == 0 && read == 0 -> "No other release of this episode is known yet"
    read == 0 -> "${count(releases, "release")} found, but no other English subtitles in them yet"
    currentKeepsHonorifics -> "These subtitles keep honorifics already, and none of the $read others read is clearly closer to the Japanese"
    else -> "Read ${count(read, "other English subtitle file")}: none is clearly closer to the Japanese"
}

private fun count(n: Int, what: String) = if (n == 1) "1 $what" else "$n ${what}s"

/** The translations loaded in the player, as files it can open: it reads subtitles from an address only. */
internal object TranslationFiles {
    private const val KEEP = 5

    /** Writes [translation] under [cacheDir]; the latest [KEEP] stay, as the player may read one again after an error. */
    fun write(cacheDir: File, translation: Translation): File {
        val dir = File(cacheDir, "translations").apply { mkdirs() }
        // Named by what's in it: the player's cache tells files apart by their address.
        val file = File(dir, "%08x-%d.%s".format(translation.content.hashCode(), translation.content.length, translation.format.extension))
        file.writeText(translation.content)
        file.setLastModified(System.currentTimeMillis())
        dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.filter { it != file }.drop(KEEP - 1).forEach { it.delete() }
        return file
    }
}
