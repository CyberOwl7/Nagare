package io.github.cyberowl7.nagare.core.data.repo

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.SubtitleText
import io.github.cyberowl7.nagare.core.sources.AnimeMappingClient
import io.github.cyberowl7.nagare.core.sources.AnimeToshoClient
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import kotlin.random.Random

class FaithfulSubtitleRepositoryTest {
    private class Release(val title: String, val hash: String, val tracks: List<Triple<String, String?, String>>)

    private val starts = Random(3).let { r -> var t = 3_000L; List(200) { t += r.nextLong(1_500, 7_000); t } }

    /** An SRT of the episode, [lateMs] later, line [i] saying what [text] makes of it. */
    private fun srt(lateMs: Long = 0, text: (Int) -> String) = starts.mapIndexed { i, t -> "$i\n${time(t + lateMs)} --> ${time(t + lateMs + 1_000)}\n${text(i)}\n" }.joinToString("\n")
    private fun time(ms: Long) = "%02d:%02d:%02d,%03d".format(ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)

    private val service = srt { if (it % 10 == 0) "Mister Tanaka said number $it" else "The service's line $it" }
    private val honorifics = srt(1_500) { if (it % 10 == 0) "Tanaka-san said number $it" else "What the fans wrote $it" }
    private val plainFans = srt(-800) { "Another group's words $it" }

    /** Another episode, or another cut of this one. */
    private val elsewhere = Random(9).let { r -> var t = 3_000L; List(200) { t += r.nextLong(1_500, 7_000); "$it\n${time(t)} --> ${time(t + 900)}\nSato-san $it\n" } }.joinToString("\n")

    private var down = false

    /** The list ("eid", "aid") that can't be read. */
    private var listDown: String? = null
    private var forced = false

    /** Whole seasons, which only the show's own list has: the files' names, and the subtitles in each. */
    private var batch: Pair<String, List<Pair<String, String>>>? = null

    private fun repository(vararg releases: Release): FaithfulSubtitleRepository {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            if (down) throw IOException("${url.host} is down")
            if (listDown?.let(url::queryParameter) != null) throw IOException("timeout")
            val body = when {
                url.host == "api.ani.zip" -> """{"mappings":{"anidb_id":7},"episodes":{"4":{"anidbEid":99}}}"""
                url.queryParameter("eid") == "99" -> releases.withIndex().joinToString(",", "[", "]") { (i, r) -> """{"id":$i,"title":"${r.title}","info_hash":"${r.hash}","num_files":1}""" }
                url.queryParameter("aid") == "7" -> batch?.let { """[{"id":50,"title":"${it.first}","num_files":${it.second.size}}]""" } ?: "[]"
                url.queryParameter("id") == "50" -> batch!!.second.withIndex().joinToString(",", """{"files":[""", "]}") { (n, f) ->
                    """{"filename":"${f.first}","attachments":[{"type":"subtitle","info":{"format":"SRT","language_code":"enm"},"url":"https://storage.animetosho.net/50/$n"}]}"""
                }
                url.host == "storage.animetosho.net" && url.pathSegments[0] == "50" -> batch!!.second[url.pathSegments[1].toInt()].second
                url.queryParameter("show") == "torrent" -> {
                    val i = url.queryParameter("id")!!.toInt()
                    releases[i].tracks.withIndex().joinToString(",", """{"files":[{"filename":"x.mkv","attachments":[""", "]}]}") { (n, t) ->
                        val name = t.second?.let { """"name":"$it",""" }.orEmpty()
                        """{"type":"subtitle","info":{"forced":$forced,"format":"SRT",$name"language_code":"${t.first}"},"url":"https://storage.animetosho.net/$i/$n"}"""
                    }
                }
                url.host == "storage.animetosho.net" -> releases[url.pathSegments[0].toInt()].tracks[url.pathSegments[1].toInt()].third
                else -> error("asked $url")
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        return FaithfulSubtitleRepository(AnimeMappingClient(http), AnimeToshoClient(http))
    }

    private val playing = PlayingSubtitles(infoHash = "AA")
    private val current = Release("[SubsPlease] Show - 04 (1080p)", "aa", listOf(Triple("eng", null, service)))

    @Test fun `takes the version with honorifics, timed to the file playing, and lists the other fans'`() = runBlocking<Unit> {
        val found = repository(
            current,
            Release("[Erai-raws] Show - 04", "bb", listOf(Triple("eng", "CR", service))),
            Release("[Others] Show - 04", "cc", listOf(Triple("eng", null, plainFans))),
            Release("[Fans] Show - 04", "dd", listOf(Triple("eng", "Signs & Songs", honorifics), Triple("enm", "Honorifics", honorifics))),
        ).find(1, 4, playing)
        assertThat(found.best!!.name).isEqualTo("Fans · Honorifics")
        assertThat(found.best.timed).isTrue()
        assertThat(SubtitleText.dialogue(found.best.content).map { it.startMs }).isEqualTo(starts)
        assertThat(found.others.map { it.name }).containsExactly("Others")
    }

    @Test fun `nothing is better when the current subtitles keep honorifics too, or nobody's do`() = runBlocking<Unit> {
        val same = repository(Release("[SubsPlease] Show - 04", "aa", listOf(Triple("eng", null, honorifics))), Release("[Copy] Show - 04", "bb", listOf(Triple("eng", null, honorifics))))
        val none = same.find(1, 4, playing)
        assertThat(none).isEqualTo(TranslationResults(null, emptyList(), TranslationSearch(releases = 2, read = 1, currentKeepsHonorifics = true)))
        val plain = repository(current, Release("[Others] Show - 04", "cc", listOf(Triple("eng", null, plainFans)))).find(1, 4, playing)
        assertThat(plain.best).isNull()
        assertThat(plain.others.map { it.name }).containsExactly("Others")
    }

    @Test fun `says so when the playing file's own subtitles aren't known`() = runBlocking<Unit> {
        val found = repository(current, Release("[Fans] Show - 04", "dd", listOf(Triple("enm", null, honorifics)))).find(1, 4, PlayingSubtitles(infoHash = "ff"))
        assertThat(found.best!!.timed).isFalse()
        assertThat(found.best.name).isEqualTo("Fans · Honorifics")
    }

    @Test fun `times are fitted to the group's other file, but not a broadcast's to its Blu-ray`() = runBlocking<Unit> {
        val repository = repository(current, Release("[Fans] Show - 04", "dd", listOf(Triple("enm", null, honorifics))))
        assertThat(repository.find(1, 4, PlayingSubtitles(fileName = "[SubsPlease] Show - 04 (720p).mkv", releaseGroup = "SubsPlease")).best!!.timed).isTrue()
        assertThat(repository.find(1, 4, PlayingSubtitles(fileName = "[SubsPlease] Show - 04 (BD 1080p).mkv", releaseGroup = "SubsPlease")).best!!.timed).isFalse()
        // Said by the stream, not the file's name; or by nothing at all.
        assertThat(repository.find(1, 4, PlayingSubtitles(fileName = "Show - 04.mkv", releaseGroup = "SubsPlease", bluray = true)).best!!.timed).isFalse()
        assertThat(repository.find(1, 4, PlayingSubtitles(releaseGroup = "SubsPlease")).best!!.timed).isFalse()
    }

    @Test fun `a list of releases that couldn't be read is asked for again`() = runBlocking<Unit> {
        batch = "[GJM] Show (BD)" to listOf("Show - 04.mkv" to honorifics, "Show - 05.mkv" to elsewhere)
        val repository = repository(current)
        listDown = "aid"
        val partial = repository.find(1, 4, playing)
        assertThat(partial.best).isNull()
        assertThat(partial.search.failed).isEqualTo(1)
        listDown = null
        assertThat(repository.find(1, 4, playing).best).isNotNull()
    }

    @Test fun `looks through whole seasons too, telling the episode from another season's by its timing`() = runBlocking<Unit> {
        batch = "[GJM] Show (BD)" to listOf("Show - S01E04.mkv" to elsewhere, "Show - S02E04.mkv" to honorifics, "Show - S02E05.mkv" to elsewhere)
        val found = repository(current).find(1, 4, playing)
        assertThat(SubtitleText.dialogue(found.best!!.content).first().text).isEqualTo("Tanaka-san said number 0")
        // Without the playing file's own subtitles nothing tells the two apart.
        assertThat(repository(current).find(1, 4, PlayingSubtitles(infoHash = "ff")).best).isNull()
    }

    @Test fun `a track whose language isn't given counts when its text is English`() = runBlocking<Unit> {
        val english = srt { if (it % 10 == 0) "What is it, Tanaka-san?" else "This is what the fans wrote $it" }
        val german = srt { if (it % 10 == 0) "Was denn, Tanaka-san?" else "Das haben Fans geschrieben $it" }
        assertThat(repository(current, Release("[Fans] Show - 04", "dd", listOf(Triple("und", null, english)))).find(1, 4, playing).best!!.name).isEqualTo("Fans")
        val other = repository(current, Release("[Fans] Show - 04", "dd", listOf(Triple("und", null, german)))).find(1, 4, playing)
        assertThat(other).isEqualTo(TranslationResults(null, emptyList(), TranslationSearch(releases = 2)))
    }

    @Test fun `an only track flagged as forced is still the dialogue`() = runBlocking<Unit> {
        forced = true
        assertThat(repository(current, Release("[Fans] Show - 04", "dd", listOf(Triple("enm", null, honorifics)))).find(1, 4, playing).best!!.timed).isTrue()
    }

    @Test fun `says when a closer translation doesn't fit the video`() = runBlocking<Unit> {
        val found = repository(current, Release("[Fans] Show - 04", "dd", listOf(Triple("enm", null, elsewhere)))).find(1, 4, playing)
        assertThat(found.best).isNull()
        assertThat(found.search.unfitting).isEqualTo("Fans · Honorifics")
    }

    @Test fun `an episode AniDB doesn't have finds nothing, and no network is an error`() {
        val repository = repository(current)
        assertThat(runBlocking { repository.find(1, 5, playing) }).isEqualTo(TranslationResults(null, emptyList()))
        down = true
        assertThrows(IOException::class.java) { runBlocking { repository.find(1, 4, playing) } }
    }
}
