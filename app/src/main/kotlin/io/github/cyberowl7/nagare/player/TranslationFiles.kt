package io.github.cyberowl7.nagare.player

import io.github.cyberowl7.nagare.core.data.repo.Translation
import java.io.File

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
