package io.github.cyberowl7.nagare.core.sources

import io.github.cyberowl7.nagare.core.model.Addon
import io.github.cyberowl7.nagare.core.model.Stream
import io.github.cyberowl7.nagare.core.model.StreamParser
import io.github.cyberowl7.nagare.core.model.StreamQuery
import io.github.cyberowl7.nagare.core.model.StreamSource
import io.github.cyberowl7.nagare.core.model.SubtitleLink
import io.github.cyberowl7.nagare.core.net.getString
import io.github.cyberowl7.nagare.core.net.string
import io.github.cyberowl7.nagare.core.net.stringList
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.URLEncoder

/**
 * Client for the Stremio addon protocol (https://github.com/Stremio/stremio-addon-sdk/blob/master/docs/protocol.md).
 * Only the parts Nagare needs: the manifest and the `stream` resource.
 */
class StremioAddonClient(private val http: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Fetches and validates an addon's manifest. Throws [IOException] on network or format errors. */
    suspend fun fetchManifest(urlInput: String): Addon {
        val transportUrl = Addon.normalizeTransportUrl(urlInput)
        val body = get("$transportUrl/manifest.json")
        val root = runCatching { json.parseToJsonElement(body).jsonObject }
            .getOrElse { throw IOException("Not a Stremio addon manifest", it) }
        return parseManifest(transportUrl, root)
    }

    internal fun parseManifest(transportUrl: String, root: JsonObject): Addon {
        val id = root.string("id") ?: throw IOException("Manifest has no id")
        val name = root.string("name") ?: id
        val topTypes = root.stringList("types")
        val topPrefixes = root.stringList("idPrefixes")
        var streamTypes = emptyList<String>()
        var streamPrefixes = emptyList<String>()
        var subtitles = false
        (root["resources"] as? JsonArray)?.forEach { resource ->
            when (resource) {
                is JsonPrimitive -> {
                    if (resource.contentOrNull == "stream") {
                        streamTypes = topTypes
                        streamPrefixes = topPrefixes
                    }
                    if (resource.contentOrNull == "subtitles") subtitles = true
                }
                is JsonObject -> {
                    if (resource.string("name") == "stream") {
                        streamTypes = resource.stringList("types").ifEmpty { topTypes }
                        streamPrefixes = if ("idPrefixes" in resource) resource.stringList("idPrefixes") else topPrefixes
                    }
                    if (resource.string("name") == "subtitles") subtitles = true
                }
                else -> Unit
            }
        }
        return Addon(
            transportUrl = transportUrl,
            id = id,
            name = name,
            version = root.string("version") ?: "",
            description = root.string("description"),
            logoUrl = root.string("logo"),
            streamTypes = streamTypes,
            streamIdPrefixes = streamPrefixes,
            providesSubtitles = subtitles,
        )
    }

    suspend fun fetchStreams(addon: Addon, query: StreamQuery): List<Stream> {
        val id = URLEncoder.encode(query.id, "UTF-8").replace("%3A", ":")
        val body = get("${addon.transportUrl}/stream/${query.type}/$id.json")
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse { throw IOException("Bad stream response", it) }
        val streams = root["streams"] as? JsonArray ?: return emptyList()
        return streams.mapNotNull { (it as? JsonObject)?.let { obj -> parseStream(addon, obj) } }
    }

    internal fun parseStream(addon: Addon, obj: JsonObject): Stream? {
        val hints = obj["behaviorHints"] as? JsonObject
        val filename = hints?.string("filename")
        val name = obj.string("name") ?: addon.name
        // Newer addons put the long text in "description"; older ones in "title".
        val title = obj.string("description") ?: obj.string("title") ?: ""
        val infoHash = obj.string("infoHash")
        val source: StreamSource = when {
            infoHash != null -> StreamSource.Torrent(
                // Not a hex v1 hash (garbage, or base32): the engine can't open it.
                infoHash = infoHash.lowercase().takeIf { StreamSource.isInfoHash(it) } ?: return null,
                fileIdx = (obj["fileIdx"] as? JsonPrimitive)?.intOrNull,
                trackers = obj.stringList("sources").mapNotNull { src ->
                    src.takeIf { it.startsWith("tracker:") }?.removePrefix("tracker:")
                },
                fileNameHint = filename,
            )
            obj.string("url") != null -> StreamSource.Http(
                url = obj.string("url")!!,
                headers = ((hints?.get("proxyHeaders") as? JsonObject)?.get("request") as? JsonObject)
                    ?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }?.toMap()
                    ?: emptyMap(),
            )
            else -> return null // ytId / externalUrl streams can't be played in-app.
        }
        val parsed = StreamParser.parse(name, title, filename)
        return Stream(
            addonId = addon.id,
            addonName = addon.name,
            source = source,
            name = name,
            title = title,
            quality = parsed.quality,
            seeders = parsed.seeders,
            sizeBytes = parsed.sizeBytes ?: hints?.string("videoSize")?.toLongOrNull(),
            provider = parsed.provider,
            releaseGroup = parsed.releaseGroup,
            torrentName = parsed.torrentName,
            fileName = parsed.fileName,
            tags = parsed.tags,
            bingeGroup = hints?.string("bingeGroup"),
            subtitles = parseSubtitles(addon, obj["subtitles"]),
        )
    }

    /** Subtitles for an episode from the addon's "subtitles" resource; empty when it has none for it. */
    suspend fun fetchSubtitles(addon: Addon, query: StreamQuery): List<SubtitleLink> {
        val id = URLEncoder.encode(query.id, "UTF-8").replace("%3A", ":")
        val body = get("${addon.transportUrl}/subtitles/${query.type}/$id.json")
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse { throw IOException("Bad subtitles response", it) }
        return parseSubtitles(addon, root["subtitles"])
    }

    /** A Stremio subtitles list: `[{"id", "url", "lang"}]`; entries without an http(s) URL are skipped. */
    internal fun parseSubtitles(addon: Addon, element: JsonElement?): List<SubtitleLink> =
        (element as? JsonArray).orEmpty().mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val url = o.string("url")?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return@mapNotNull null
            SubtitleLink(url, o.string("lang")?.takeIf { it.isNotBlank() } ?: "und", addon.name)
        }

    private suspend fun get(url: String): String = http.getString(url.toHttpUrl())
}
