package io.github.cyberowl7.nagare.di

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.io.IOException

/**
 * Canned AniList and ani.zip answers, so UI tests see real-looking shows without the network. Shows 1–8 are made
 * up; show 1 has a second season (5) and recommendations, and every show has eight episodes with metadata.
 */
object FakeApis {
    data class Show(val id: Int, val title: String, val episodes: Int, val airing: Boolean, val color: String, val genres: List<String>)

    val shows = listOf(
        Show(1, "Skyward Garden", 24, airing = true, "#e4a15d", listOf("Adventure", "Fantasy")),
        Show(2, "Midnight Courier", 12, airing = false, "#5d8be4", listOf("Action", "Mystery")),
        Show(3, "Paper Lanterns", 12, airing = false, "#e45d8b", listOf("Drama", "Slice of Life")),
        Show(4, "Iron Tide", 13, airing = true, "#5de4c1", listOf("Mecha", "Sci-Fi")),
        Show(5, "Skyward Garden Season 2", 12, airing = false, "#d9c25a", listOf("Adventure", "Fantasy")),
        Show(6, "Quiet Orbit", 10, airing = false, "#8b5de4", listOf("Sci-Fi", "Drama")),
        Show(7, "Fox and Kettle", 12, airing = false, "#e46b5d", listOf("Comedy", "Supernatural")),
        Show(8, "Lantern Road", 24, airing = true, "#5de46b", listOf("Adventure")),
    )

    /** Airing shows have aired this many episodes; the next one is two days away. */
    const val AIRED = 8

    private val json = Json { ignoreUnknownKeys = true }
    private val JSON = "application/json".toMediaType()

    fun media(id: Int, nowSec: Long = System.currentTimeMillis() / 1000): String {
        val s = shows.first { it.id == id }
        val next = if (s.airing) """{"episode":${AIRED + 1},"airingAt":${nowSec + 2 * 86_400}}""" else "null"
        return """{"id":$id,"idMal":${1000 + id},"title":{"romaji":"${s.title}","english":"${s.title}","native":null},
            "coverImage":{"extraLarge":"https://img.test/cover/$id.jpg","large":null,"color":"${s.color}"},
            "bannerImage":"https://img.test/banner/$id.jpg",
            "description":"A made-up show for UI tests. ${s.title} follows a small crew across a long journey.",
            "format":"TV","status":"${if (s.airing) "RELEASING" else "FINISHED"}","episodes":${s.episodes},"duration":24,
            "season":"FALL","seasonYear":${2020 + id},"genres":${s.genres.joinToString(",", "[", "]") { "\"$it\"" }},
            "averageScore":${70 + id * 2},"nextAiringEpisode":$next}"""
    }

    private const val GENRES = """["Action","Adventure","Comedy","Drama","Fantasy","Mecha","Sci-Fi"]"""

    private fun page(ids: List<Int>) =
        """{"data":{"Page":{"pageInfo":{"hasNextPage":false},"media":[${ids.joinToString(",") { media(it) }}]}}}"""

    private fun details(id: Int): String {
        val relations = when (id) {
            1 -> """[{"relationType":"SEQUEL","node":${media(5).dropLast(1)},"type":"ANIME","isAdult":false}}]"""
            5 -> """[{"relationType":"PREQUEL","node":${media(1).dropLast(1)},"type":"ANIME","isAdult":false}}]"""
            else -> "[]"
        }
        val recs = listOf(6, 7, 8).filter { it != id }
            .joinToString(",") { """{"rating":${50 - it},"mediaRecommendation":${media(it).dropLast(1)},"isAdult":false}}""" }
        return """{"data":{"Media":${media(id).dropLast(1)},"relations":{"edges":$relations},
            "recommendations":{"nodes":[$recs]},"studios":{"nodes":[{"name":"Studio Test"}]}}}}"""
    }

    private fun recommendationsFor(ids: List<Int>) = """{"data":{"Page":{"media":[${
        ids.joinToString(",") { id ->
            """{"id":$id,"recommendations":{"nodes":[{"rating":40,"mediaRecommendation":${media(6)}},{"rating":30,"mediaRecommendation":${media(7)}}]}}"""
        }
    }]}}}"""

    private fun aniZip(id: Int): String {
        val episodes = (1..8).joinToString(",") { n ->
            """"$n":{"episode":"$n","episodeNumber":$n,"title":{"en":"Chapter $n"},"overview":"Episode $n of a made-up show.",
               "image":"https://img.test/ep/$id-$n.jpg","airDate":"2024-0${(n % 9) + 1}-10","runtime":24}"""
        }
        return """{"mappings":{"anilist_id":$id,"kitsu_id":${2000 + id},"mal_id":${1000 + id}},"episodes":{$episodes}}"""
    }

    val interceptor = Interceptor { chain ->
        val request = chain.request()
        val body = when (request.url.host) {
            // A stream addon, to add as a source.
            "addon.test" -> """{"id":"test.addon","name":"Test Addon","version":"1.0.0","types":["series"],"resources":["stream"],"idPrefixes":["kitsu:"]}"""
            // One that also has a stream for every episode: a direct link nothing answers at.
            "streams.test" ->
                if ("/stream/" in request.url.encodedPath) """{"streams":[{"name":"Test 1080p","title":"b","url":"http://127.0.0.1:9/b.mkv"}]}"""
                else """{"id":"test.streams","name":"Test Streams","version":"1.0.0","types":["series"],"resources":["stream"],"idPrefixes":["kitsu:"]}"""
            "graphql.anilist.co" -> {
                val sent = Buffer().also { request.body?.writeTo(it) }.readUtf8()
                val root = json.parseToJsonElement(sent).jsonObject
                val query = root["query"]!!.jsonPrimitive.content
                val variables = root["variables"]?.jsonObject
                when {
                    // Discover's combined request: every row's first page and the genre list, under their aliases.
                    "p0: Page(" in query -> {
                        val rows = Regex("p(\\d+): Page\\(").findAll(query).joinToString(",") { m ->
                            "\"p${m.groupValues[1]}\":" + page(shows.map { it.id }).removePrefix("{\"data\":{\"Page\":").dropLast(2)
                        }
                        """{"data":{$rows,"GenreCollection":$GENRES}}"""
                    }
                    "GenreCollection" in query -> """{"data":{"GenreCollection":$GENRES}}"""
                    "relations {" in query -> details(variables!!["id"]!!.jsonPrimitive.int)
                    "Page(perPage: 25)" in query -> recommendationsFor(listOf(1, 2, 3, 4))
                    "Media(id:" in query -> """{"data":{"Media":${media(variables!!["id"]!!.jsonPrimitive.int)}}}"""
                    "Page(" in query -> page(shows.map { it.id })
                    else -> throw IOException("No fake for AniList query: $query")
                }
            }
            "api.ani.zip" -> aniZip(request.url.queryParameter("anilist_id")!!.toInt())
            else -> throw IOException("No network in tests: ${request.url}")
        }
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body.toResponseBody(JSON)).build()
    }
}
