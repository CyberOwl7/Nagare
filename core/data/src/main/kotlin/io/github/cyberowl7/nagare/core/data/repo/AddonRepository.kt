package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.data.backup.SourceList
import io.github.cyberowl7.nagare.core.data.db.AddonDao
import io.github.cyberowl7.nagare.core.data.db.AddonEntity
import io.github.cyberowl7.nagare.core.model.Addon
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.core.sources.StremioAddonClient
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** What an import did: the sources [added], those of them that didn't answer ([silent]), and what was passed over. */
data class SourceImport(val added: List<Addon>, val silent: List<Addon>, val alreadyThere: Int, val invalid: Int)

/** The user's stream sources: Stremio addons installed by manifest URL. Nagare ships with none. */
@Singleton
class AddonRepository @Inject constructor(
    private val dao: AddonDao,
    private val client: StremioAddonClient,
) {
    val addons: Flow<List<Addon>> = dao.observeAll().map { list -> list.map { it.toModel() } }

    suspend fun enabledAddons(): List<Addon> = dao.getAll().map { it.toModel() }.filter { it.enabled }

    /** Whether an enabled addon gives anime streams: a subtitles-only one (OpenSubtitles) can't play anything. */
    suspend fun hasStreamSource(): Boolean = enabledAddons().any { it.providesAnime }

    /** As [hasStreamSource], but also true with every source switched off: that was the user's choice. */
    suspend fun hasInstalledStreamSource(): Boolean = dao.getAll().any { it.toModel().providesAnime }

    /** Installs (or updates) the addon at [url]. Throws [IOException] with a user-readable message on failure. */
    suspend fun add(url: String): Addon {
        // The page where an addon is set up, copied from the browser instead of the link that page makes.
        if (url.trim().substringBefore('?').substringBefore('#').trimEnd('/').endsWith("/configure", ignoreCase = true)) {
            throw IOException("This is the addon's setup page. Choose your options there, then copy the link its Install button has.")
        }
        val manifest = client.fetchManifest(url)
        // A subtitles addon (OpenSubtitles) is welcome too: the player's Find subtitles online asks it.
        if (!manifest.providesStreams && !manifest.providesSubtitles) throw IOException("${manifest.name} provides neither streams nor subtitles")
        dao.install(AddonEntity.from(manifest))
        return manifest
    }

    /** The sources as a file's text ([SourceList]). */
    suspend fun export(): String = SourceList.write(dao.getAll().map { it.toModel() })

    /**
     * Adds what [list] has and isn't installed yet, in its order, after checking each. One that doesn't answer is
     * added as the list describes it: it may only be down now. One whose link can't be a link is left out.
     */
    suspend fun import(list: SourceList): SourceImport {
        val installed = dao.getAll().mapTo(HashSet()) { it.transportUrl }
        val entries = list.sources.map { it.toAddon() }.distinctBy { it.transportUrl }
        val new = entries.filter { it.transportUrl !in installed }
        val answers = coroutineScope { new.map { async { attempt { client.fetchManifest(it.transportUrl) } } }.awaitAll() }
        val added = mutableListOf<Addon>()
        val silent = mutableListOf<Addon>()
        var invalid = 0
        new.zip(answers).forEach { (listed, answer) ->
            // OkHttp refuses an address it can't read with an IllegalArgumentException.
            if (answer.exceptionOrNull().let { it != null && it !is IOException }) {
                invalid++
                return@forEach
            }
            val addon = answer.getOrNull() ?: listed.also { silent += it }
            dao.install(AddonEntity.from(addon))
            if (!listed.enabled) dao.setEnabled(addon.transportUrl, false)
            added += addon.copy(enabled = listed.enabled)
        }
        return SourceImport(added, silent, alreadyThere = entries.size - new.size, invalid = invalid)
    }

    suspend fun remove(addon: Addon) = dao.delete(addon.transportUrl)

    suspend fun setEnabled(addon: Addon, enabled: Boolean) = dao.setEnabled(addon.transportUrl, enabled)

    /** Moves [addon] one place up (-1) or down (+1); earlier addons' streams win ties. */
    suspend fun move(addon: Addon, delta: Int) = dao.move(addon.transportUrl, delta)

    /** Re-fetches every manifest (addons change their supported types and ids). Failures keep the old data. */
    suspend fun refreshAll() = coroutineScope {
        // At once, so that one that doesn't answer doesn't hold up the others.
        dao.getAll().forEach { old ->
            launch { attempt { client.fetchManifest(old.transportUrl) }.onSuccess { dao.update(AddonEntity.from(it)) } }
        }
    }
}
