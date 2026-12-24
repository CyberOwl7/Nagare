package io.github.cyberowl7.nagare.ui.settings

import io.github.cyberowl7.nagare.core.data.repo.SourceImport
import io.github.cyberowl7.nagare.core.model.Addon
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** What came of adding, importing or saving stream sources; [problem] when something is still to be done. */
data class SourceNotice(val text: String, val problem: Boolean = false) {
    companion object {
        /** [addon] answered and was added: whether episodes can come from it. */
        fun added(addon: Addon): SourceNotice = when {
            addon.providesAnime -> SourceNotice("${addon.name} works and is added. Nagare asks it for streams when you play an episode.")
            addon.providesStreams -> SourceNotice(
                "${addon.name} is added, but it isn't compatible with anime in Nagare: it doesn't take Kitsu or IMDb ids for series or movies. You need another source to watch.",
                problem = true,
            )
            else -> SourceNotice("${addon.name} is added, but it only has subtitles. You also need a source that gives streams.", problem = true)
        }

        fun imported(result: SourceImport): SourceNotice {
            val lines = buildList {
                add(
                    when {
                        result.added.isNotEmpty() -> "${sources(result.added.size)} imported."
                        result.alreadyThere > 0 -> "Nothing new: these sources were here already."
                        else -> "Nothing was imported."
                    },
                )
                if (result.silent.isNotEmpty()) {
                    add("${result.silent.joinToString { it.name }} didn't answer. Check the link if nothing comes from there later.")
                }
                if (result.invalid > 0) add("${sources(result.invalid)} left out: the link isn't valid.")
                if (result.added.isNotEmpty() && result.added.none { it.providesAnime }) add("None of them gives anime streams.")
            }
            return SourceNotice(lines.joinToString(" "), problem = lines.size > 1 || (result.added.isEmpty() && result.alreadyThere == 0))
        }

        private fun sources(n: Int) = if (n == 1) "1 source" else "$n sources"
    }
}

/** The stream's bytes, at most [max] of them. */
internal fun InputStream.readUpTo(max: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (out.size() < max) {
        val n = read(buffer, 0, minOf(buffer.size, max - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}
