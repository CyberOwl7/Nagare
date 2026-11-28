package io.github.cyberowl7.nagare.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.cyberowl7.nagare.core.data.di.NetworkPrefs
import io.github.cyberowl7.nagare.core.model.NetworkKind
import io.github.cyberowl7.nagare.core.model.NetworkProfile
import io.github.cyberowl7.nagare.core.model.NetworkProfiles
import io.github.cyberowl7.nagare.core.model.NetworkSpeeds
import io.github.cyberowl7.nagare.core.model.SpeedSample
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/** The networks Nagare has seen: their measured speeds, names and rate limits. Kept as one JSON list. */
@Singleton
class NetworkProfileStore @Inject constructor(@param:NetworkPrefs private val store: DataStore<Preferences>) {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(NetworkProfile.serializer())
    private val key = stringPreferencesKey("profiles")

    /** Most recently seen first. */
    val profiles: Flow<List<NetworkProfile>> = store.data.map { decode(it[key]) }

    suspend fun seen(id: String, kind: NetworkKind, autoName: String, metered: Boolean, nowMs: Long = System.currentTimeMillis()) =
        edit { NetworkProfiles.seen(it, id, kind, autoName, metered, nowMs) }

    suspend fun record(id: String, sample: SpeedSample) = edit { list -> NetworkProfiles.update(list, id) { NetworkSpeeds.record(it, sample) } }

    /** A blank name is ignored. */
    suspend fun rename(id: String, name: String) {
        if (name.isBlank()) return
        edit { list -> NetworkProfiles.update(list, id) { it.copy(name = name.trim(), named = true) } }
    }

    /** KiB/s, 0 = unlimited; null = no limit of the network's own. */
    suspend fun setLimits(id: String, downloadKiBps: Int?, uploadKiBps: Int?) = edit { list ->
        NetworkProfiles.update(list, id) { it.copy(downloadLimitKiBps = downloadKiBps?.coerceAtLeast(0), uploadLimitKiBps = uploadKiBps?.coerceAtLeast(0)) }
    }

    /** Drops the network's measurements, name and limits; it's added afresh when seen again. */
    suspend fun forget(id: String) = edit { list -> list.filter { it.id != id } }

    private suspend fun edit(change: (List<NetworkProfile>) -> List<NetworkProfile>) {
        store.edit { it[key] = json.encodeToString(serializer, change(decode(it[key]))) }
    }

    private fun decode(value: String?): List<NetworkProfile> =
        value?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()
}
