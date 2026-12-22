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
        val existing = dao.getAll().firstOrNull { it.transportUrl == manifest.transportUrl }
        val addon = manifest.copy(enabled = existing?.enabled ?: true, position = existing?.position ?: dao.nextPosition())
        dao.upsert(AddonEntity.from(addon))
        return addon
    }

    suspend fun remove(addon: Addon) = dao.delete(addon.transportUrl)

    suspend fun setEnabled(addon: Addon, enabled: Boolean) = dao.upsert(AddonEntity.from(addon.copy(enabled = enabled)))

    /** Moves [addon] one place up (-1) or down (+1); earlier addons' streams win ties. */
    suspend fun move(addon: Addon, delta: Int) {
        val list = dao.getAll().map { it.toModel() }.toMutableList()
        val i = list.indexOfFirst { it.transportUrl == addon.transportUrl }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        dao.upsertAll(list.mapIndexed { index, a -> AddonEntity.from(a.copy(position = index)) })
    }

    /** Re-fetches every manifest (addons change their supported types and ids). Failures keep the old data. */
    suspend fun refreshAll() {
        dao.getAll().forEach { old ->
            val fresh = attempt { client.fetchManifest(old.transportUrl) }.getOrNull() ?: return@forEach
            // As it is by now: it may have been removed, switched off or moved while its manifest was on the way.
            val now = dao.getAll().firstOrNull { it.transportUrl == old.transportUrl } ?: return@forEach
            dao.upsert(AddonEntity.from(fresh.copy(enabled = now.enabled, position = now.position)))
        }
    }
}
