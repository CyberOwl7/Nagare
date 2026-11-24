package io.github.cyberowl7.nagare.core.anilist

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.AiringStatus
import io.github.cyberowl7.nagare.core.model.AnimeFormat
import io.github.cyberowl7.nagare.core.model.LibraryEntry
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.RelationType
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

class AniListClientTest {
    private val server = MockWebServer()
    private var token: String? = "tok"
    private lateinit var client: AniListClient

    private val media = """{"id":154587,"idMal":52991,"title":{"romaji":"Sousou no Frieren","english":"Frieren","native":"葬送のフリーレン"},
        "coverImage":{"extraLarge":"https://img/xl.jpg","large":"https://img/l.jpg","color":"#aabbcc"},"bannerImage":"https://img/b.jpg",
        "description":"A mage.<br>","format":"TV","status":"RELEASING","episodes":28,"duration":24,"season":"FALL","seasonYear":2023,
        "genres":["Adventure","Drama"],"averageScore":90,"nextAiringEpisode":{"episode":5,"airingAt":1700000000}}"""

    @Before fun setUp() {
        server.start()
        client = AniListClient(OkHttpClient(), { token }, server.url("/"))
    }

    @After fun tearDown() = server.close()

    @Test
    fun `parses media pages`() = runTest {
        server.enqueue(MockResponse(body = """{"data":{"Page":{"pageInfo":{"hasNextPage":true},"media":[$media]}}}"""))
        val page = client.search("frieren")
        val sent = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertThat(sent["variables"]!!.jsonObject["search"]!!.jsonPrimitive.content).isEqualTo("frieren")
        assertThat(page.hasNextPage).isTrue()
        val a = page.items.single()
        assertThat(a.id).isEqualTo(154587)
        assertThat(a.title.preferred()).isEqualTo("Sousou no Frieren")
        assertThat(a.coverUrl).isEqualTo("https://img/xl.jpg")
        assertThat(a.format).isEqualTo(AnimeFormat.TV)
        assertThat(a.status).isEqualTo(AiringStatus.RELEASING)
        assertThat(a.malId).isEqualTo(52991)
        assertThat(a.availableEpisodes).isEqualTo(4)
        assertThat(a.genres).containsExactly("Adventure", "Drama")
    }

    @Test
    fun `sends bearer token and parses list entries`() = runTest {
        server.enqueue(
            MockResponse(
                body = """{"data":{"MediaListCollection":{"lists":[
                {"entries":[{"id":11,"status":"CURRENT","progress":3,"score":8.5,"updatedAt":1700000000,"media":$media}]},
                {"entries":[{"id":11,"status":"CURRENT","progress":3,"score":0,"updatedAt":1700000000,"media":$media}]}]}}}""",
            ),
        )
        val list = client.animeList(42)
        val request = server.takeRequest()
        assertThat(request.headers["Authorization"]).isEqualTo("Bearer tok")
        assertThat(list).hasSize(1)
        assertThat(list[0].remoteId).isEqualTo(11)
        assertThat(list[0].entry).isEqualTo(LibraryEntry(154587, ListStatus.CURRENT, 3, 8.5, 1_700_000_000_000))
    }

    @Test
    fun `save sends status and progress`() = runTest {
        server.enqueue(
            MockResponse(body = """{"data":{"SaveMediaListEntry":{"id":12,"status":"COMPLETED","progress":28,"score":0,"updatedAt":1,"media":$media}}}"""),
        )
        val saved = client.save(LibraryEntry(154587, ListStatus.COMPLETED, 28, updatedAt = 0))
        val vars = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["variables"]!!.jsonObject
        assertThat(vars["mediaId"]!!.jsonPrimitive.int).isEqualTo(154587)
        assertThat(vars["status"]!!.jsonPrimitive.content).isEqualTo("COMPLETED")
        assertThat(vars["progress"]!!.jsonPrimitive.int).isEqualTo(28)
        assertThat(vars.containsKey("score")).isFalse()
        assertThat(saved.remoteId).isEqualTo(12)
        assertThat(saved.entry.score).isNull()
    }

    @Test
    fun `maps auth and rate limit errors`() = runTest {
        server.enqueue(MockResponse(code = 400, body = """{"errors":[{"message":"Invalid token","status":400}],"data":null}"""))
        assertThrows(AniListAuthException::class.java) { kotlinx.coroutines.runBlocking { client.viewer() } }
        server.enqueue(MockResponse.Builder().code(429).addHeader("Retry-After", "30").body("{}").build())
        val e = assertThrows(AniListRateLimitException::class.java) { kotlinx.coroutines.runBlocking { client.trending() } }
        assertThat(e.retryAfterSec).isEqualTo(30)
        token = null
        assertThrows(AniListAuthException::class.java) { kotlinx.coroutines.runBlocking { client.animeList(1) } }
        server.enqueue(MockResponse(body = """{"errors":[{"message":"Not Found."}],"data":{"Media":null}}"""))
        assertThrows(AniListException::class.java) { kotlinx.coroutines.runBlocking { client.anime(1) } }
    }

    @Test
    fun `season of date`() {
        assertThat(Season.of(LocalDate.of(2026, 1, 5))).isEqualTo(Season.WINTER to 2026)
        assertThat(Season.of(LocalDate.of(2026, 5, 31))).isEqualTo(Season.SPRING to 2026)
        assertThat(Season.of(LocalDate.of(2026, 7, 1))).isEqualTo(Season.SUMMER to 2026)
        assertThat(Season.of(LocalDate.of(2026, 12, 31))).isEqualTo(Season.FALL to 2026)
    }

    @Test
    fun `parses oauth redirect`() {
        val t = AniListAuth.parseRedirect("nagare://anilist-auth#access_token=abc.def&token_type=Bearer&expires_in=100", 1000)
        assertThat(t).isEqualTo(AniListAuth.Token("abc.def", 101_000))
        assertThat(AniListAuth.parseRedirect("nagare://anilist-auth#error=access_denied", 0)).isNull()
        assertThat(AniListAuth.parseRedirect("https://evil/#access_token=x", 0)).isNull()
    }

    private fun mediaWith(id: Int, format: String, extra: String = "") =
        """{"id":$id,"title":{"romaji":"T$id"},"format":"$format","status":"FINISHED"$extra}"""

    @Test
    fun `details keep anime relations only and parse recommendations and studios`() = runTest {
        val body = """{"data":{"Media":${media.dropLast(1)},
            "relations":{"edges":[
              {"relationType":"SEQUEL","node":${mediaWith(2, "TV", ""","type":"ANIME","isAdult":false""")}},
              {"relationType":"ADAPTATION","node":${mediaWith(3, "MANGA", ""","type":"MANGA","isAdult":false""")}},
              {"relationType":"SIDE_STORY","node":${mediaWith(4, "OVA", ""","type":"ANIME","isAdult":true""")}},
              {"relationType":"SOMETHING_NEW","node":${mediaWith(5, "MOVIE", ""","type":"ANIME","isAdult":false""")}}]},
            "recommendations":{"nodes":[
              {"rating":120,"mediaRecommendation":${mediaWith(6, "TV", ""","isAdult":false""")}},
              {"rating":80,"mediaRecommendation":null},
              {"rating":50,"mediaRecommendation":${mediaWith(7, "TV", ""","isAdult":true""")}}]},
            "studios":{"nodes":[{"name":"Madhouse"}]}}}}"""
        server.enqueue(MockResponse(body = body))
        val d = client.details(154587)
        assertThat(d.anime.id).isEqualTo(154587)
        assertThat(d.relations.map { it.anime.id to it.type })
            .containsExactly(2 to RelationType.SEQUEL, 5 to RelationType.OTHER).inOrder()
        assertThat(d.recommendations.map { it.anime.id to it.rating }).containsExactly(6 to 120)
        assertThat(d.studios).containsExactly("Madhouse")
    }

    @Test
    fun `recommendations for several anime are keyed by anime`() = runTest {
        server.enqueue(MockResponse(body = """{"data":{"Page":{"media":[
            {"id":1,"recommendations":{"nodes":[{"rating":9,"mediaRecommendation":${mediaWith(10, "TV")}}]}},
            {"id":2,"recommendations":{"nodes":[]}}]}}}"""))
        val recs = client.recommendationsFor(listOf(1, 2, 2))
        val ids = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["variables"]!!.jsonObject["ids"].toString()
        assertThat(ids).isEqualTo("[1,2]")
        assertThat(recs.getValue(1).single().anime.id).isEqualTo(10)
        assertThat(recs.getValue(2)).isEmpty()
    }
}
