package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.anilist.AniListAuth
import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.data.Account
import io.github.cyberowl7.nagare.core.data.AccountStore
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.db.LibraryDao
import io.github.cyberowl7.nagare.core.data.db.SyncDao
import kotlinx.coroutines.flow.Flow
import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

@Singleton
class AccountRepository @Inject constructor(
    private val store: AccountStore,
    private val aniList: AniListClient,
    private val settings: SettingsRepository,
    private val libraryDao: LibraryDao,
    private val syncDao: SyncDao,
    private val syncRequester: SyncRequester,
    @param:Named("buildAniListClientId") private val buildClientId: String,
) {
    val account: Flow<Account?> = store.account

    /** The AniList client id to log in with: the user's own if set, else the one the app was built with. */
    suspend fun clientId(): String? =
        settings.current().aniListClientId.ifBlank { buildClientId }.takeIf { it.isNotBlank() }

    suspend fun loginUrl(): String? = clientId()?.let(AniListAuth::authorizeUrl)

    /** Completes the OAuth redirect. Returns the account, or throws with a readable message. */
    suspend fun completeLogin(redirectUri: String): Account {
        val token = AniListAuth.parseRedirect(redirectUri, System.currentTimeMillis())
            ?: throw IOException("AniList didn't return a token")
        // Save first so the client sends it, then fetch who we are.
        store.save(token.accessToken, token.expiresAtEpochMs, userId = -1, name = "", avatarUrl = null)
        val viewer = try {
            aniList.viewer()
        } catch (e: Exception) {
            store.clear()
            throw e
        }
        store.save(token.accessToken, token.expiresAtEpochMs, viewer.id, viewer.name, viewer.avatarUrl)
        syncRequester.requestSync()
        return Account(viewer.id, viewer.name, viewer.avatarUrl, token.expiresAtEpochMs)
    }

    /**
     * Logs out. The local library stays; entries are marked never-synced so a later login (maybe to another
     * account) merges instead of deleting them.
     */
    suspend fun logout() {
        store.clear()
        syncDao.clear()
        libraryDao.getAll().forEach { libraryDao.upsert(it.copy(remoteId = null, everSynced = false)) }
    }
}
