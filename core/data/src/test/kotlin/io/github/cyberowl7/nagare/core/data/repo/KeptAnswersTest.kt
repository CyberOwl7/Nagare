package io.github.cyberowl7.nagare.core.data.repo

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.anilist.AnswerFiles
import io.github.cyberowl7.nagare.core.data.db.EpisodeEntity
import io.github.cyberowl7.nagare.core.data.db.NagareDatabase
import io.github.cyberowl7.nagare.core.model.AiringStatus
import io.github.cyberowl7.nagare.core.model.Anime
import io.github.cyberowl7.nagare.core.model.AnimeTitle
import io.github.cyberowl7.nagare.core.model.Episode
import io.github.cyberowl7.nagare.core.sources.AnimeMappingClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What's already stored is used while (or instead of) asking for it again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class KeptAnswersTest {
    @get:Rule val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private val scope = CoroutineScope(Dispatchers.Default)
    private lateinit var db: NagareDatabase
    private lateinit var metadata: MetadataRepository

    /** What the server answers; it takes [delayMs] to. */
    @Volatile private var answer: (RecordedRequest) -> MockResponse = { MockResponse(code = 500) }
    @Volatile private var delayMs = 0L

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                Thread.sleep(delayMs)
                return answer(request)
            }
        }
        server.start()
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), NagareDatabase::class.java).allowMainThreadQueries().build()
        metadata = newMetadata()
    }

    @After fun tearDown() {
        scope.cancel()
        db.close()
        server.close()
    }

    private fun newMetadata() = MetadataRepository(
        AnimeMappingClient(OkHttpClient(), server.url("/zip/"), server.url("/kitsu/")), db.animeDao(), db.episodeDao(), scope,
    )

    private fun zip(title: String) = MockResponse(body = """{"mappings":{"kitsu_id":9,"mal_id":2},"episodes":{"1":{"title":{"en":"$title"}}}}""")

    /** Show 1 with metadata fetched [ageMs] ago: one episode, called "Old". */
    private suspend fun storeShow(ageMs: Long) {
        db.animeDao().cache(listOf(Anime(id = 1, title = AnimeTitle("Show", null, null), status = AiringStatus.RELEASING)), 0)
        db.animeDao().updateMapping(1, 9, null, null, 2, null, null, System.currentTimeMillis() - ageMs)
        db.episodeDao().replace(1, listOf(EpisodeEntity.from(1, Episode(1, title = "Old"))))
    }

    @Test
    fun `old metadata finds streams at once and is renewed meanwhile`() = runBlocking {
        storeShow(ageMs = DAY)
        delayMs = 300
        answer = { zip("New") }
        assertThat(metadata.quickly(1) { true }.episodes.single().title).isEqualTo("Old")
        // The one on its way is shared, not asked for again.
        assertThat(metadata.metadata(1).episodes.single().title).isEqualTo("New")
        assertThat(server.requestCount).isEqualTo(1)
        assertThat(metadata.quickly(1) { true }.episodes.single().title).isEqualTo("New")
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun `metadata that doesn't know the episode is waited for`() = runBlocking {
        storeShow(ageMs = DAY)
        answer = { zip("New") }
        assertThat(metadata.quickly(1) { false }.episodes.single().title).isEqualTo("New")
    }

    @Test
    fun `old metadata is handed over first, and several callers ask once`() = runBlocking {
        storeShow(ageMs = DAY)
        delayMs = 200
        answer = { zip("New") }
        val shown = mutableListOf<String?>()
        val all = (1..3).map { async { metadata.metadata(1, onStored = { synchronized(shown) { shown += it.episodes.single().title } }) } }.awaitAll()
        assertThat(all.map { it.episodes.single().title }).containsExactly("New", "New", "New")
        assertThat(shown).containsExactly("Old", "Old", "Old")
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun `a service that's down isn't waited for by every caller`() = runBlocking {
        storeShow(ageMs = DAY)
        assertThat(metadata.metadata(1).episodes.single().title).isEqualTo("Old")
        val asked = server.requestCount
        assertThat(metadata.metadata(1).episodes.single().title).isEqualTo("Old")
        assertThat(server.requestCount).isEqualTo(asked)
        // Asked for by hand, it is.
        answer = { zip("New") }
        assertThat(metadata.metadata(1, forceRefresh = true).episodes.single().title).isEqualTo("New")
    }

    @Test
    fun `a show page and its seasons come back after a restart without asking for each season`() = runBlocking {
        fun media(id: Int, extra: String = "") = """{"id":$id,"title":{"romaji":"S$id"},"format":"TV","status":"FINISHED"$extra}"""
        fun relation(type: String, id: Int) = """{"relationType":"$type","node":${media(id, ""","type":"ANIME"""")}}"""
        answer = { request ->
            val id = Regex("\"id\":(\\d)").find(request.body!!.utf8())!!.groupValues[1].toInt()
            val links = listOfNotNull(relation("PREQUEL", id - 1).takeIf { id > 1 }, relation("SEQUEL", id + 1).takeIf { id < 4 })
            MockResponse(body = """{"data":{"Media":${media(id, ""","relations":{"edges":[${links.joinToString(",")}]}""")}}}""")
        }
        fun started() = CatalogRepository(AniListClient(OkHttpClient(), { null }, server.url("/"), saved = AnswerFiles(tmp.root)), db.animeDao())
        val first = started()
        assertThat(first.savedDetails(2)).isNull()
        val details = first.details(2)
        val seasons = first.seasons(details)
        assertThat(seasons.seasons.map { it.id }).containsExactly(1, 2, 3, 4).inOrder()
        assertThat(server.requestCount).isEqualTo(4)
        // Written without holding up the page.
        val deadline = System.nanoTime() + 5_000_000_000
        while (tmp.root.list()!!.count { it.endsWith(".gz") } < 4 && System.nanoTime() < deadline) Thread.sleep(5)

        answer = { MockResponse(code = 500) }
        val again = started()
        assertThat(again.savedDetails(2)).isEqualTo(details)
        assertThat(again.seasons(details)).isEqualTo(seasons)
        assertThat(server.requestCount).isEqualTo(4)
    }

    /** Answers for show 2 and its sequel 3, which is still airing. */
    private fun answerTwoSeasons() {
        fun media(id: Int, extra: String = "") =
            """{"id":$id,"title":{"romaji":"S$id"},"format":"TV","status":"${if (id == 3) "RELEASING" else "FINISHED"}"$extra}"""
        answer = { request ->
            val id = Regex("\"id\":(\\d)").find(request.body!!.utf8())!!.groupValues[1].toInt()
            val link = if (id == 2) """{"relationType":"SEQUEL","node":${media(3, ""","type":"ANIME"""")}}""" else ""
            MockResponse(body = """{"data":{"Media":${media(id, ""","relations":{"edges":[$link]}""")}}}""")
        }
    }

    /** As after a start of the app: only what's on disk is known. New answers are saved as of [savedAgo] ms ago. */
    private fun startedCatalog(savedAgo: Long = 0) = CatalogRepository(
        AniListClient(OkHttpClient(), { null }, server.url("/"), clock = { System.currentTimeMillis() - savedAgo }, saved = AnswerFiles(tmp.root)), db.animeDao(),
    )

    private fun awaitSaved(count: Int) {
        val deadline = System.nanoTime() + 5_000_000_000
        while (tmp.root.list()!!.count { it.endsWith(".gz") } < count && System.nanoTime() < deadline) Thread.sleep(5)
    }

    @Test
    fun `offline, a season still airing keeps its place`() = runBlocking<Unit> {
        answerTwoSeasons()
        val first = startedCatalog(savedAgo = DAY)
        val seasons = first.seasons(first.details(2))
        assertThat(seasons.seasons.map { it.id }).containsExactly(2, 3).inOrder()
        awaitSaved(2)
        answer = { MockResponse(code = 500) }
        val again = startedCatalog()
        assertThat(again.seasons(again.savedDetails(2)!!)).isEqualTo(seasons)
    }

    @Test
    fun `what was saved while the clock was ahead is asked for again`() = runBlocking<Unit> {
        answerTwoSeasons()
        startedCatalog(savedAgo = -365 * DAY).details(2)
        awaitSaved(1)
        startedCatalog().details(2)
        assertThat(server.requestCount).isEqualTo(2)

        storeShow(ageMs = -365 * DAY)
        answer = { zip("New") }
        assertThat(metadata.metadata(1).episodes.single().title).isEqualTo("New")
    }

    private companion object {
        const val DAY = 24 * 3_600_000L
    }
}
