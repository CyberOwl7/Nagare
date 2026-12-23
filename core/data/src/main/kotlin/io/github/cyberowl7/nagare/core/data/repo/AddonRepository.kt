package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.data.db.AddonDao
import io.github.cyberowl7.nagare.core.data.db.AddonEntity
import io.github.cyberowl7.nagare.core.model.Addon
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.core.sources.StremioAddonClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** The user's stream sources: Stremio addons installed by manifest URL. Nagare ships with none. */
@Singleton
class AddonRepository @Inject constructor(
    private val dao: AddonDao,
    private val client: StremioAddonClient,
) {
    val addons: Flow<List<Addon>> = dao.observeAll().map { list -> list.map { it.toModel() } }

    suspend fun enabledAddons(): List<Addon> = dao.getAll().map { it.toModel() }.filter { it.enabled }

    /** Whether an enabled addon gives streams: a subtitles-only one (OpenSubtitles) can't play anything. */
    suspend fun hasStreamSource(): Boolean = enabledAddons().any { it.providesStreams }

    /** Installs (or updates) the addon at [url]. Throws [IOException] with a user-readable message on failure. */
    suspend fun add(url: String): Addon {
        val manifest = client.fetchManifest(url)
        // A subtitles addon (OpenSubtitles) is welcome too: the player's Find subtitles online asks it.
        if (!manifest.providesStreams && !manifest.providesSubtitles) throw IOException("${manifest.name} provides neither streams nor subtitles")
        dao.install(AddonEntity.from(manifest))
        return manifest
    }

    suspend fun remove(addon: Addon) = dao.delete(addon.transportUrl)

    suspend fun setEnabled(addon: Addon, enabled: Boolean) = dao.setEnabled(addon.transportUrl, enabled)

    /** Moves [addon] one place up (-1) or down (+1); earlier addons' streams win ties. */
    suspend fun move(addon: Addon, delta: Int) = dao.move(addon.transportUrl, delta)

    /** Re-fetches every manifest (addons change their supported types and ids). Failures keep the old data. */
    suspend fun refreshAll() {
        dao.getAll().forEach { old ->
            val fresh = attempt { client.fetchManifest(old.transportUrl) }.getOrNull() ?: return@forEach
            dao.update(AddonEntity.from(fresh))
        }
    }
}
