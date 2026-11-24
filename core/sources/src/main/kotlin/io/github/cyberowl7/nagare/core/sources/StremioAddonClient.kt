package io.github.cyberowl7.nagare.core.sources

import io.github.cyberowl7.nagare.core.model.Addon
import io.github.cyberowl7.nagare.core.model.Stream
import io.github.cyberowl7.nagare.core.model.StreamParser
import io.github.cyberowl7.nagare.core.model.StreamQuery
import io.github.cyberowl7.nagare.core.model.StreamSource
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
import okhttp3.OkHttpClient
import okhttp3.Request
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
        (root["resources"] as? JsonArray)?.forEach { resource ->
            when (resource) {
                is JsonPrimitive -> if (resource.contentOrNull == "stream") {
                    streamTypes = topTypes
                    streamPrefixes = topPrefixes
                }
                is JsonObject -> if (resource.string("name") == "stream") {
                    streamTypes = resource.stringList("types").ifEmpty { topTypes }
                    streamPrefixes = if ("idPrefixes" in resource) resource.stringList("idPrefixes") else topPrefixes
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
        )
    }

    suspend fun fetchStreams(addon: Addon, query: StreamQuery): List<Stream> {
        val id = URLEncoder.encode(query.id, Charsets.UTF_8).replace("%3A", ":")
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
        val source: StreamSource = when {
            obj.string("infoHash") != null -> StreamSource.Torrent(
                infoHash = obj.string("infoHash")!!.lowercase(),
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
            sizeBytes = parsed.sizeBytes ?: (hints?.get("videoSize") as? JsonPrimitive)?.contentOrNull?.toLongOrNull(),
            provider = parsed.provider,
            releaseGroup = parsed.releaseGroup,
            torrentName = parsed.torrentName,
            fileName = parsed.fileName,
            tags = parsed.tags,
            bingeGroup = hints?.string("bingeGroup"),
        )
    }

    private suspend fun get(url: String): String {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(request).await().use { response ->
            if (!response.isSuccessful) throw HttpException(response.code, "HTTP ${response.code} from ${request.url.host}")
            return response.body.string()
        }
    }
}

internal fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.stringList(key: String): List<String> =
    (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()

internal fun JsonElement.objOrNull(): JsonObject? = this as? JsonObject
