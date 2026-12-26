package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.model.DebugLog
import io.github.cyberowl7.nagare.core.model.FaithfulSubtitles
import io.github.cyberowl7.nagare.core.model.StreamParser
import io.github.cyberowl7.nagare.core.model.StreamTag
import io.github.cyberowl7.nagare.core.model.SubtitleLine
import io.github.cyberowl7.nagare.core.model.SubtitleLink
import io.github.cyberowl7.nagare.core.model.SubtitleText
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.core.sources.AnimeMappingClient
import io.github.cyberowl7.nagare.core.sources.AnimeToshoClient
import io.github.cyberowl7.nagare.core.sources.SubtitleRelease
import io.github.cyberowl7.nagare.core.sources.SubtitleTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** What plays, to find its own subtitles among the releases' (their times are the ones to fit) and to know what to beat. */
data class PlayingSubtitles(
    val infoHash: String? = null,
    val fileName: String? = null,
    val releaseGroup: String? = null,
    /** The label of the subtitle track showing, if it has one. */
    val trackLabel: String? = null,
)

/** Another English translation of an episode, its times moved to fit the file playing. */
data class Translation(
    /** Who made it, as far as the release says: "Honorifics [Motsugen]", "GJM". */
    val name: String,
    val content: String,
    val format: SubtitleText.Format,
    /** False when the playing file's own subtitles weren't found: then the times are as they came, and may be off. */
    val timed: Boolean,
)

/** [best] is one shown to be closer to the Japanese; [others] are different translations by fans, to try by hand. */
data class TranslationResults(val best: Translation?, val others: List<Translation>)

/**
 * Looks for a translation of an episode that stays closer to the Japanese than the one playing: among the subtitles of
 * every release AnimeTosho took apart, and those the user's own addons have. See [FaithfulSubtitles] for how it tells.
 */
@Singleton
class FaithfulSubtitleRepository @Inject constructor(
    private val mapping: AnimeMappingClient,
    private val tosho: AnimeToshoClient,
) {
    /** One file read. It's kept as it was served, a tenth of its size: there are up to [MAX_READ] at once. */
    private class Read(val name: String, val promise: Int, val marked: Boolean, val packed: ByteArray, val lines: List<SubtitleLine>) {
        val score = FaithfulSubtitles.score(lines)
    }

    /** Files are unpacked one at a time, for the same reason. */
    private val unpacking = Mutex()

    private suspend fun dialogue(packed: ByteArray): List<SubtitleLine> =
        unpacking.withLock { SubtitleText.dialogue(AnimeToshoClient.unpack(packed)) }

    /** Throws when AnimeTosho couldn't be asked and the addons' [links] hold nothing either. */
    suspend fun find(anilistId: Int, episode: Int, playing: PlayingSubtitles, links: List<SubtitleLink> = emptyList()): TranslationResults =
        withContext(Dispatchers.Default) {
            val asked = attempt { tracks(anilistId, episode, playing) }
            val tracks = asked.getOrDefault(emptyList())
            val own = tracks.filter { it.release.isPlaying(playing) }.ifEmpty { tracks.filter { it.release.isTimedLike(playing) } }
            val ownTrack = own.filter { FaithfulSubtitles.promise(it.language, it.label, null, it.forced) != null }
                .let { l -> l.firstOrNull { it.label != null && it.label == playing.trackLabel } ?: l.firstOrNull { it.default } ?: l.firstOrNull() }
            val reference = ownTrack?.let { attempt { dialogue(tosho.download(it.url)) }.getOrNull() }?.takeIf { it.isNotEmpty() }

            val fromReleases = tracks.filter { it !== ownTrack }
                .mapNotNull { t -> FaithfulSubtitles.promise(t.language, t.label, t.release.title, t.forced)?.let { it to t } }
                .sortedWith(compareByDescending<Pair<Int, SubtitleTrack>> { it.first }.thenByDescending { it.second.release.recommended })
                .distinctBy { (_, t) -> Triple(t.release.group ?: t.release.title, t.language, t.label) }
                .take(MAX_READ)
            val read = inParallel(fromReleases) { (promise, t) ->
                val packed = tosho.download(t.url)
                Read(nameOf(t), promise, FaithfulSubtitles.isHonorificsTrack(t.language, t.label), packed, dialogue(packed))
            } + inParallel(links.filter { FaithfulSubtitles.isEnglish(it.lang) }.take(MAX_LINKS)) { link ->
                val url = link.url.toHttpUrlOrNull() ?: return@inParallel null
                val packed = tosho.download(url)
                Read(link.addonName, 0, FaithfulSubtitles.isHonorificsTrack(link.lang, null), packed, dialogue(packed))
            }
            if (read.isEmpty()) asked.exceptionOrNull()?.let { throw it }

            val current = reference?.let(FaithfulSubtitles::score)
            val whole = read.filter { FaithfulSubtitles.isWhole(it.lines, reference) }
            val best = whole.filter { FaithfulSubtitles.isBetter(it.score, current, it.marked) }
                .sortedWith(compareByDescending<Read> { it.marked }.thenByDescending { it.score.value })
                .firstNotNullOfOrNull { r -> fitted(r, reference)?.let { r to it } }
            // By fans, and not a copy of what a streaming service (or what's playing) has.
            val seen = (whole.filter { it.promise == 0 }.map { it.lines } + listOfNotNull(reference, best?.first?.lines)).toMutableList()
            val others = mutableListOf<Translation>()
            for (r in whole.filter { it.promise > 0 }) {
                if (others.size >= MAX_OTHERS || seen.any { FaithfulSubtitles.isSameTranslation(it, r.lines) }) continue
                others += fitted(r, reference) ?: continue
                seen += r.lines
            }
            DebugLog.log("subtitles") {
                "episode $episode: ${tracks.size} English tracks, read ${read.size}, reference ${reference?.size ?: "none"}, " +
                    "current ${current?.value}, best ${best?.second?.name} (${best?.first?.score?.value}), ${others.size} others"
            }
            TranslationResults(best?.second, others)
        }

    /** Which tracks an episode has, asked once per sitting: each release takes AnimeTosho a second or two. */
    private val known = ConcurrentHashMap<Triple<Int, Int, PlayingSubtitles>, List<SubtitleTrack>>()

    /**
     * The English tracks of the releases worth looking into: what's playing, then one of each group, until there's an
     * honorifics track. One release at a time: AnimeTosho answers no faster than that.
     */
    private suspend fun tracks(anilistId: Int, episode: Int, playing: PlayingSubtitles): List<SubtitleTrack> {
        val key = Triple(anilistId, episode, playing.copy(trackLabel = null))
        known[key]?.let { return it }
        val eid = mapping.anidbEpisodeId(anilistId, episode) ?: return emptyList()
        val releases = tosho.releases(eid).filter { it.fileCount <= MAX_BATCH_FILES }
        val own = releases.filter { it.isPlaying(playing) }.take(1).ifEmpty { releases.filter { it.isTimedLike(playing) }.take(2) }
        // Each group's subtitles are the same in every resolution; single episodes before batches, whose files must be told apart.
        val rest = releases
            .sortedWith(compareBy<SubtitleRelease> { FaithfulSubtitles.releaseOrder(it.title) }.thenByDescending { it.recommended }.thenBy { it.fileCount > 1 })
            .distinctBy { it.group?.lowercase() ?: it.title }
        val found = mutableListOf<SubtitleTrack>()
        var failed = 0
        for (release in (own + rest).distinct().take(MAX_RELEASES)) {
            val tracks = attempt { tosho.tracks(release, episode) }.onFailure { failed++ }.getOrNull() ?: continue
            found += tracks.filter { FaithfulSubtitles.isEnglish(it.language) }
            if (release !in own && found.any { FaithfulSubtitles.promise(it.language, it.label, null, it.forced) == FaithfulSubtitles.PROMISE_HONORIFICS }) break
        }
        if (failed == 0) known[key] = found
        return found
    }

    private fun fitted(r: Read, reference: List<SubtitleLine>?): Translation? {
        val shift = if (reference == null) 0 else FaithfulSubtitles.shiftToFit(r.lines, reference) ?: return null
        val content = AnimeToshoClient.unpack(r.packed)
        return Translation(r.name, SubtitleText.shift(content, shift), SubtitleText.formatOf(content) ?: return null, timed = reference != null)
    }

    private fun nameOf(t: SubtitleTrack): String {
        val label = t.label?.takeUnless { it.equals("English", ignoreCase = true) || it.equals("English subs", ignoreCase = true) }
        val kind = if (label == null && FaithfulSubtitles.isHonorificsTrack(t.language, null)) "Honorifics" else label
        val group = t.release.group?.takeUnless { kind?.contains(it, ignoreCase = true) == true }
        return listOfNotNull(group, kind).joinToString(" · ").ifEmpty { t.release.title.take(40) }
    }

    private fun SubtitleRelease.isPlaying(p: PlayingSubtitles): Boolean =
        infoHash != null && infoHash == p.infoHash?.lowercase() || p.fileName != null && bare(title) == bare(p.fileName)

    private fun bare(name: String): String {
        val extension = name.substringAfterLast('.', "").lowercase()
        return (if (extension in VIDEO) name.dropLast(extension.length + 1) else name).lowercase().filter { it.isLetterOrDigit() }
    }

    private val SubtitleRelease.group: String? get() = StreamParser.parseReleaseGroup(title)

    /** Another file of the playing one's group, from the same kind of source: a Blu-ray is timed differently from the broadcast. */
    private fun SubtitleRelease.isTimedLike(p: PlayingSubtitles): Boolean =
        group != null && group.equals(p.releaseGroup, ignoreCase = true) && isBluray(title) == isBluray(p.fileName.orEmpty())

    private fun isBluray(name: String) = StreamTag.BLURAY in StreamParser.parseTags(name)

    /** What [read] gives for each item, a few at a time and in order; those that fail are left out. */
    private suspend fun <T, R : Any> inParallel(items: List<T>, read: suspend (T) -> R?): List<R> = coroutineScope {
        val gate = Semaphore(PARALLEL)
        items.map { item -> async { gate.withPermit { attempt { read(item) }.getOrNull() } } }.awaitAll().filterNotNull()
    }

    private companion object {
        const val PARALLEL = 4
        const val MAX_RELEASES = 14
        const val MAX_READ = 24
        const val MAX_LINKS = 5
        const val MAX_OTHERS = 5
        const val MAX_BATCH_FILES = 60
        val VIDEO = setOf("mkv", "mp4", "avi", "webm")
    }
}
