package io.github.cyberowl7.nagare.core.anilist

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.AiringStatus
import io.github.cyberowl7.nagare.core.model.AnimeFormat
import io.github.cyberowl7.nagare.core.model.LibraryEntry
import io.github.cyberowl7.nagare.core.model.ListStatus
import io.github.cyberowl7.nagare.core.model.RelationType
import io.github.cyberowl7.nagare.core.net.background
import io.github.cyberowl7.nagare.core.net.isBackground
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import org.junit.rules.TemporaryFolder

class AniListClientTest {
    private val server = MockWebServer()
    private var token: String? = "tok"
    private lateinit var client: AniListClient

    @get:Rule val tmp = TemporaryFolder()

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
        val list = client.animeList(42).entries
        val request = server.takeRequest()
        assertThat(request.headers["Authorization"]).isEqualTo("Bearer tok")
        assertThat(request.headers["User-Agent"]).startsWith("Nagare")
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
        assertThat(vars.containsKey("scoreRaw")).isFalse()
        assertThat(saved.remoteId).isEqualTo(12)
        assertThat(saved.entry.score).isNull()
    }

    @Test
    fun `save sends the score out of 100, whatever the user's scoring format`() = runTest {
        server.enqueue(
            MockResponse(body = """{"data":{"SaveMediaListEntry":{"id":12,"status":"CURRENT","progress":3,"score":8.5,"updatedAt":1,"media":$media}}}"""),
        )
        client.save(LibraryEntry(154587, ListStatus.CURRENT, 3, score = 8.5, updatedAt = 0))
        val request = server.takeRequest()
        val vars = Json.parseToJsonElement(request.body!!.utf8()).jsonObject["variables"]!!.jsonObject
        assertThat(vars["scoreRaw"]!!.jsonPrimitive.int).isEqualTo(85)
        assertThat(vars.containsKey("score")).isFalse()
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

    @Test
    fun `the in-app login shows AniList's own pages only`() {
        for (page in listOf(AniListAuth.authorizeUrl("1234"), "https://anilist.co/login", "https://www.anilist.co/", AniListAuth.PIN_REDIRECT_URI)) {
            assertThat(AniListAuth.isAniListPage(page)).isTrue()
        }
        for (other in listOf(
            "http://anilist.co/login", "https://anilist.co.evil.example/", "https://evilanilist.co/", "https://anilist.co@evil.example/",
            "https://evil.example/anilist.co", "https://evil.example\\@anilist.co/", "intent://anilist.co/", "nagare://anilist-auth", "about:blank", "",
        )) {
            assertThat(AniListAuth.isAniListPage(other)).isFalse()
        }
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

    @Test
    fun `login callbacks are read from any redirect, errors explained`() {
        val ok = AniListAuth.parseCallback("https://anilist.co/api/v2/oauth/pin#access_token=abc.def&token_type=Bearer&expires_in=100", 1000)
        assertThat(ok).isEqualTo(AniListAuth.Callback.Success(AniListAuth.Token("abc.def", 101_000)))
        val denied = AniListAuth.parseCallback("nagare://anilist-auth?error=access_denied&error_description=The+user+denied", 0)
        assertThat((denied as AniListAuth.Callback.Failure).message).contains("declined")
        assertThat(AniListAuth.parseCallback("https://anilist.co/home", 0)).isNull()
    }

    @Test
    fun `pasted tokens are accepted bare or as the token page address, with the JWT expiry`() {
        // {"exp":2000000000}
        val payload = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"aud":"1","exp":2000000000}""".toByteArray())
        val jwt = "eyJ0eXAiOiJKV1QiLCJhbGciOiJSUzI1NiJ9.$payload.c2lnbmF0dXJlc2lnbmF0dXJlc2lnbmF0dXJl"
        assertThat(AniListAuth.extractToken("  $jwt\n", 0)).isEqualTo(AniListAuth.Token(jwt, 2_000_000_000_000))
        assertThat(AniListAuth.extractToken("https://anilist.co/api/v2/oauth/pin#access_token=$jwt&token_type=Bearer", 0)?.accessToken)
            .isEqualTo(jwt)
        assertThat(AniListAuth.extractToken("hello world", 0)).isNull()
        assertThat(AniListAuth.extractToken("short", 0)).isNull()
    }

    @Test
    fun `client ids are numbers`() {
        assertThat(AniListAuth.isValidClientId(" 12345 ")).isTrue()
        assertThat(AniListAuth.isValidClientId("abc")).isFalse()
        assertThat(AniListAuth.isValidClientId("")).isFalse()
    }

    @Test
    fun `reads a public list by user name and explains a private one`() = runTest {
        server.enqueue(
            MockResponse(
                body = """{"data":{"MediaListCollection":{"user":{"id":5,"name":"Someone","avatar":{"medium":null}},"lists":[{"entries":[""" +
                    """{"id":1,"status":"CURRENT","progress":3,"score":0,"updatedAt":10,"media":{"id":20,"title":{"romaji":"A"},"coverImage":{},"genres":[]}}]}]}}}""",
            ),
        )
        val list = client.animeListOf("Someone")
        assertThat(list.user.name).isEqualTo("Someone")
        assertThat(list.list.entries.single().entry.progress).isEqualTo(3)
        assertThat(server.takeRequest().body!!.utf8()).contains("\"name\":\"Someone\"")

        server.enqueue(MockResponse(code = 404, body = """{"data":{"MediaListCollection":null},"errors":[{"message":"Private User","status":404}]}"""))
        val e = runCatching { client.animeListOf("Hidden") }.exceptionOrNull()
        assertThat(e).hasMessageThat().contains("private")
    }

    @Test
    fun `an answer without the list is a failure, not an empty list`() = runTest {
        for (body in listOf("""{"data":{"MediaListCollection":null}}""", """{"data":{"MediaListCollection":{"lists":null}}}""", """{"data":{}}""")) {
            server.enqueue(MockResponse(body = body))
            assertThat(runCatching { client.animeList(42) }.exceptionOrNull()).isInstanceOf(AniListException::class.java)
            server.enqueue(MockResponse(body = body))
            assertThat(runCatching { client.animeListOf("Someone") }.exceptionOrNull()).isInstanceOf(AniListException::class.java)
        }
        server.enqueue(MockResponse(body = """{"data":{"MediaListCollection":{"lists":[]}}}"""))
        assertThat(client.animeList(42)).isEqualTo(AnimeList(emptyList()))
    }

    @Test
    fun `an answer that isn't the whole list says so, and which shows it couldn't read`() = runTest {
        fun entry(id: Int, media: String = """{"id":$id,"title":{"romaji":"A"},"coverImage":{},"genres":[]}""", status: String = "CURRENT") =
            """{"id":$id,"mediaId":$id,"status":"$status","progress":3,"score":0,"updatedAt":10,"media":$media}"""
        suspend fun answer(lists: String, errors: String = ""): AnimeList {
            server.enqueue(MockResponse(body = """{$errors"data":{"MediaListCollection":{"lists":[$lists]}}}"""))
            return client.animeList(42)
        }
        fun AnimeList.ids() = entries.map { it.entry.anilistId }

        val all = answer("""{"entries":[${entry(1)},${entry(2)}]}""")
        assertThat(all.ids()).containsExactly(1, 2)
        assertThat(all.whole).isTrue()
        assertThat(all.unread).isEmpty()

        val some = answer("""{"entries":[${entry(1)},${entry(2, media = "null")},${entry(3, status = "SOMEDAY")}]}""")
        assertThat(some.ids()).containsExactly(1)
        assertThat(some.unread).containsExactly(2, 3)
        assertThat(some.whole).isTrue()

        for (lists in listOf("""{"entries":[${entry(1)},null]}""", """{"entries":[${entry(1)}]},{"entries":null}""", """{"entries":[${entry(1)}]},null""")) {
            val part = answer(lists)
            assertThat(part.ids()).containsExactly(1)
            assertThat(part.whole).isFalse()
        }
        assertThat(answer("""{"entries":[${entry(1)}]}""", errors = """"errors":[{"message":"Internal Server Error"}],""").whole).isFalse()
    }

    @Test
    fun `public reads still work when AniList rejects the stored token`() = runTest {
        server.enqueue(MockResponse(code = 400, body = """{"errors":[{"message":"Invalid token","status":400}],"data":null}"""))
        server.enqueue(MockResponse(body = """{"data":{"Page":{"pageInfo":{"hasNextPage":false},"media":[]}}}"""))
        assertThat(client.trending().items).isEmpty()
        assertThat(server.takeRequest().headers["Authorization"]).isEqualTo("Bearer tok")
        assertThat(server.takeRequest().headers["Authorization"]).isNull()
    }

    @Test
    fun `aired episodes are fetched newest first, so a page cap leaves out the oldest, and come back oldest first`() = runTest {
        fun airing(ep: Int, at: Long) = """{"episode":$ep,"airingAt":$at,"media":$media}"""
        server.enqueue(MockResponse(body = """{"data":{"Page":{"pageInfo":{"hasNextPage":true},"airingSchedules":[${airing(9, 900)},${airing(8, 800)}]}}}"""))
        server.enqueue(MockResponse(body = """{"data":{"Page":{"pageInfo":{"hasNextPage":true},"airingSchedules":[${airing(7, 700)}]}}}"""))
        val aired = client.airedBetween(listOf(154587), fromSec = 0, toSec = 1_000, maxPages = 2)
        assertThat(aired.map { it.episode to it.airingAtSec }).containsExactly(7 to 700L, 8 to 800L, 9 to 900L).inOrder()
        assertThat(server.takeRequest().body!!.utf8()).contains("sort: TIME_DESC")
        assertThat(Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["variables"]!!.jsonObject["page"]!!.jsonPrimitive.int).isEqualTo(2)
        assertThat(server.requestCount).isEqualTo(2)
    }

    @Test
    fun `every show's airings come oldest first, without a show filter, and leave out adult ones`() = runTest {
        val adult = media.removeSuffix("}") + ""","isAdult":true}"""
        fun airing(ep: Int, at: Long, m: String = media) = """{"episode":$ep,"airingAt":$at,"media":$m}"""
        server.enqueue(MockResponse(body = """{"data":{"Page":{"pageInfo":{"hasNextPage":false},"airingSchedules":[${airing(1, 100)},${airing(2, 200, adult)},${airing(3, 300)}]}}}"""))
        val all = client.airingsBetween(fromSec = 0, toSec = 1_000)
        assertThat(all.map { it.episode to it.airingAtSec }).containsExactly(1 to 100L, 3 to 300L).inOrder()
        val body = server.takeRequest().body!!.utf8()
        assertThat(body).contains("sort: TIME)")
        assertThat(body).doesNotContain("mediaId_in")
        assertThat(body).doesNotContain("\$ids")
    }

    private val emptyPage = """{"pageInfo":{"hasNextPage":false},"media":[]}"""

    @Test
    fun `the same read made twice at once is sent once, and kept for a while`() = runTest {
        var now = 0L
        val timed = AniListClient(OkHttpClient(), { null }, server.url("/"), clock = { now })
        server.enqueue(MockResponse(body = """{"data":{"Page":{"pageInfo":{"hasNextPage":true},"media":[$media]}}}"""))
        val both = listOf(async { timed.trending() }, async { timed.trending() }).awaitAll()
        assertThat(both[0]).isEqualTo(both[1])
        assertThat(timed.trending().items.single().id).isEqualTo(154587)
        assertThat(server.requestCount).isEqualTo(1)

        now += AniListClient.BROWSE_TTL_MS
        server.enqueue(MockResponse(body = """{"data":{"Page":$emptyPage}}"""))
        assertThat(timed.trending().items).isEmpty()
        assertThat(server.requestCount).isEqualTo(2)
    }

    @Test
    fun `list reads and writes are never kept`() = runTest {
        repeat(2) {
            server.enqueue(MockResponse(body = """{"data":{"MediaListCollection":{"lists":[]}}}"""))
            client.animeList(42)
        }
        assertThat(server.requestCount).isEqualTo(2)
    }

    @Test
    fun `Discover's rows, pinned genres and the genre list come in one request, and the rows are kept for See all`() = runTest {
        val page = """{"pageInfo":{"hasNextPage":true},"media":[$media]}"""
        server.enqueue(MockResponse(body = """{"data":{"p0":$page,"p1":$page,"p2":$emptyPage,"p3":$page,"p4":$page,"p5":$page,"GenreCollection":["Action","Hentai"]}}"""))
        val feed = client.feed(listOf("Action"))
        assertThat(feed.trending.items.single().id).isEqualTo(154587)
        assertThat(feed.nextSeason.items).isEmpty()
        assertThat(feed.genreRows.keys).containsExactly("Action")
        assertThat(feed.genres).containsExactly("Action")
        val sent = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertThat(sent["query"]!!.jsonPrimitive.content).contains("p5: Page(page: 1, perPage: 30)")
        assertThat(sent["variables"]!!.jsonObject["g0"]!!.jsonPrimitive.content).isEqualTo("Action")

        assertThat(client.trending().hasNextPage).isTrue()
        assertThat(client.byGenre("Action").items).hasSize(1)
        assertThat(client.genres()).containsExactly("Action")
        client.feed(listOf("Action"))
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun `without pinned genres the combined request declares no variables`() = runTest {
        server.enqueue(MockResponse(body = """{"data":{"p0":$emptyPage,"p1":$emptyPage,"p2":$emptyPage,"p3":$emptyPage,"p4":$emptyPage,"GenreCollection":[]}}"""))
        client.feed(emptyList())
        val q = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["query"]!!.jsonPrimitive.content
        assertThat(q).startsWith("query { p0: Page(")
        assertThat(q).doesNotContain("\$")
    }

    @Test
    fun `when AniList refuses the combined request, the rows are asked for one by one from then on`() = runTest {
        var now = 0L
        val client = AniListClient(OkHttpClient(), { null }, server.url("/"), clock = { now })
        server.enqueue(MockResponse(code = 400, body = """{"errors":[{"message":"Max query complexity","status":400}],"data":null}"""))
        repeat(6) { server.enqueue(MockResponse(body = """{"data":{"Page":$emptyPage,"GenreCollection":["Drama"]}}""")) }
        val feed = client.feed(emptyList())
        assertThat(feed.genres).containsExactly("Drama")
        assertThat(server.requestCount).isEqualTo(7)

        now += AniListClient.GENRES_TTL_MS
        repeat(6) { server.enqueue(MockResponse(body = """{"data":{"Page":$emptyPage,"GenreCollection":["Drama"]}}""")) }
        client.feed(emptyList())
        assertThat(server.requestCount).isEqualTo(13)
        repeat(13) { assertThat(server.takeRequest().body!!.utf8().contains("p1: Page")).isEqualTo(it == 0) }
    }

    @Test
    fun `when AniList can't finish the combined request, the rows are asked for one by one this time only`() = runTest {
        server.enqueue(MockResponse(code = 504, body = "Gateway Timeout"))
        repeat(6) { server.enqueue(MockResponse(body = """{"data":{"Page":$emptyPage,"GenreCollection":["Drama"]}}""")) }
        assertThat(client.feed(emptyList()).genres).containsExactly("Drama")
        assertThat(server.requestCount).isEqualTo(7)

        val page = """{"pageInfo":{"hasNextPage":true},"media":[$media]}"""
        server.enqueue(MockResponse(body = """{"data":{"p0":$page,"p1":$page,"p2":$page,"p3":$page,"p4":$page,"p5":$page,"GenreCollection":[]}}"""))
        assertThat(client.feed(listOf("Action")).genreRows.keys).containsExactly("Action")
        assertThat(server.requestCount).isEqualTo(8)
    }

    @Test
    fun `when AniList turns the app away, the rows aren't asked for one by one`() = runTest {
        server.enqueue(MockResponse(code = 403, body = """{"errors":[{"message":"Temporarily disabled","status":403}],"data":null}"""))
        assertThat(runCatching { client.feed(emptyList()) }.exceptionOrNull()).isInstanceOf(AniListException::class.java)
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun `an airing that comes back on two pages is listed once`() = runTest {
        fun airing(ep: Int, at: Long) = """{"episode":$ep,"airingAt":$at,"media":$media}"""
        server.enqueue(MockResponse(body = """{"data":{"Page":{"pageInfo":{"hasNextPage":true},"airingSchedules":[${airing(1, 100)},${airing(2, 200)}]}}}"""))
        server.enqueue(MockResponse(body = """{"data":{"Page":{"pageInfo":{"hasNextPage":false},"airingSchedules":[${airing(2, 200)},${airing(3, 200)}]}}}"""))
        assertThat(client.airingsBetween(0, 1_000).map { it.episode }).containsExactly(1, 2, 3).inOrder()
    }

    @Test
    fun `the user's own read doesn't wait for the same one made in the background`() = runTest {
        val held = java.util.concurrent.CountDownLatch(1)
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val holding = AniListClient(
            OkHttpClient.Builder().addInterceptor {
                if (it.request().isBackground) {
                    started.complete(Unit)
                    held.await()
                }
                it.proceed(it.request())
            }.build(),
            { null },
            server.url("/"),
        )
        repeat(2) { server.enqueue(MockResponse(body = """{"data":{"Page":{"pageInfo":{"hasNextPage":false},"media":[$media]}}}""")) }
        val inBackground = async { background { holding.trending() } }
        started.await()
        assertThat(holding.trending().items).hasSize(1)
        held.countDown()
        assertThat(inBackground.await().items).hasSize(1)
        assertThat(server.requestCount).isEqualTo(2)
    }

    @Test
    fun `background reads leave most of OkHttp's calls per host free`() = runTest {
        val running = java.util.concurrent.atomic.AtomicInteger()
        val most = java.util.concurrent.atomic.AtomicInteger()
        val counting = AniListClient(
            OkHttpClient.Builder().addInterceptor { chain ->
                most.accumulateAndGet(running.incrementAndGet(), ::maxOf)
                Thread.sleep(50)
                running.decrementAndGet()
                chain.proceed(chain.request())
            }.build(),
            { null },
            server.url("/"),
        )
        repeat(5) { server.enqueue(MockResponse(body = """{"data":{"Media":$media}}""")) }
        background { kotlinx.coroutines.coroutineScope { (1..5).map { async { counting.anime(it) } }.awaitAll() } }
        assertThat(most.get()).isEqualTo(2)
    }

    @Test
    fun `a large library is refreshed in one request of several pages, or page by page if AniList refuses`() = runTest {
        fun chunk(from: Int, to: Int) = """{"media":[${(from..to).joinToString(",") { mediaWith(it, "TV") }}]}"""
        server.enqueue(MockResponse(body = """{"data":{"c0":${chunk(1, 50)},"c1":${chunk(51, 100)},"c2":${chunk(101, 120)}}}"""))
        assertThat(client.byIds((1..120).toList()).map { it.id }).containsExactlyElementsIn(1..120)
        assertThat(server.requestCount).isEqualTo(1)
        assertThat(server.takeRequest().body!!.utf8()).contains("c2: Page(perPage: 50)")

        server.enqueue(MockResponse(code = 400, body = """{"errors":[{"message":"Max query complexity","status":400}],"data":null}"""))
        server.enqueue(MockResponse(body = """{"data":{"Page":${chunk(1, 50).dropLast(1)},"pageInfo":{"hasNextPage":false}}}}"""))
        server.enqueue(MockResponse(body = """{"data":{"Page":${chunk(51, 60).dropLast(1)},"pageInfo":{"hasNextPage":false}}}}"""))
        assertThat(client.byIds((1..60).toList())).hasSize(60)
        assertThat(server.requestCount).isEqualTo(4)
    }

    @Test
    fun `requests made in the background are tagged for the pacer`() = runTest {
        val seen = mutableListOf<Boolean>()
        val tagging = AniListClient(
            OkHttpClient.Builder().addInterceptor { seen += it.request().isBackground; it.proceed(it.request()) }.build(),
            { null },
            server.url("/"),
        )
        repeat(2) { server.enqueue(MockResponse(body = """{"data":{"Media":$media}}""")) }
        tagging.anime(1)
        background { tagging.anime(2) }
        assertThat(seen).containsExactly(false, true).inOrder()
    }

    private fun restarted(now: () -> Long) =
        AniListClient(OkHttpClient(), { null }, server.url("/"), clock = now, saved = AnswerFiles(tmp.root))

    /** Answers are written without holding up the read: waits for [count] of them. */
    private fun awaitSaved(count: Int) {
        val deadline = System.nanoTime() + 5_000_000_000
        while (tmp.root.list()!!.count { it.endsWith(".gz") } < count && System.nanoTime() < deadline) Thread.sleep(5)
        assertThat(tmp.root.list()!!.count { it.endsWith(".gz") }).isEqualTo(count)
    }

    @Test
    fun `Discover's rows are there again after a restart, without a request while they're recent`() = runTest {
        var now = 1_000_000L
        val page = """{"pageInfo":{"hasNextPage":true},"media":[$media]}"""
        assertThat(restarted { now }.savedFeed(listOf("Action"))).isNull()
        server.enqueue(MockResponse(body = """{"data":{"p0":$page,"p1":$page,"p2":$emptyPage,"p3":$page,"p4":$page,"p5":$page,"GenreCollection":["Action"]}}"""))
        val feed = restarted { now }.feed(listOf("Action"))
        awaitSaved(7)

        now += AniListClient.BROWSE_TTL_MS - 1
        assertThat(restarted { now }.feed(listOf("Action"))).isEqualTo(feed)
        assertThat(server.requestCount).isEqualTo(1)

        // Older: still shown, but asked for again. A genre pinned since has no row yet.
        now += 1
        val client = restarted { now }
        val saved = client.savedFeed(listOf("Action", "Drama"))!!
        assertThat(saved).isEqualTo(feed)
        server.enqueue(MockResponse(code = 503))
        repeat(6) { server.enqueue(MockResponse(body = """{"data":{"Page":$emptyPage}}""")) }
        assertThat(client.feed(listOf("Action")).trending.items).isEmpty()

        now += AniListClient.SAVED_FEED_MAX_MS + AniListClient.BROWSE_TTL_MS
        assertThat(restarted { now }.savedFeed(emptyList())).isNull()
    }

    @Test
    fun `a show page is kept for the next start, and a damaged file is only a missing one`() = runTest {
        var now = 5L
        server.enqueue(MockResponse(body = """{"data":{"Media":$media}}"""))
        val details = restarted { now }.details(154587)
        awaitSaved(1)
        now = 99
        assertThat(restarted { now }.savedDetails(154587)).isEqualTo(5L to details)
        assertThat(restarted { now }.savedDetails(1)).isNull()

        tmp.root.listFiles()!!.single().writeText("not gzip")
        assertThat(restarted { now }.savedDetails(154587)).isNull()
        assertThat(tmp.root.list()).isEmpty()
    }

    @Test
    fun `saved answers stay within their limit, the oldest going first`() {
        val files = AnswerFiles(tmp.root, maxBytes = 400)
        // Doesn't compress: each file is over 100 bytes.
        fun answer(i: Int) = Json.parseToJsonElement("""{"v":"${java.util.Random(i.toLong()).let { r -> (1..100).joinToString("") { r.nextInt(16).toString(16) } }}"}""").jsonObject
        for (i in 1..10) {
            files.write("k$i", i.toLong(), answer(i))
            tmp.root.listFiles()!!.filter { it.lastModified() > 1_000_000 }.forEach { it.setLastModified(i * 1_000L) }
        }
        assertThat(tmp.root.listFiles()!!.sumOf { it.length() }).isAtMost(400)
        assertThat(files.read("k1")).isNull()
        assertThat(files.read("k10")).isEqualTo(10L to answer(10))
    }
}
