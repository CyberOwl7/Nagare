package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.anilist.AniListAuth
import io.github.cyberowl7.nagare.core.anilist.AniListAuthException
import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.data.Account
import io.github.cyberowl7.nagare.core.data.AccountStore
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.SyncStatus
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

    val syncStatus: Flow<SyncStatus> = store.syncStatus

    /** Whether this build comes with an AniList client id, so logging in needs no setup. */
    val hasBuiltInClientId: Boolean get() = buildClientId.isNotBlank()

    /** The AniList client id to log in with: the user's own if set, else the one the app was built with. */
    suspend fun clientId(): String? =
        settings.current().aniListClientId.ifBlank { buildClientId }.takeIf { it.isNotBlank() }

    suspend fun loginUrl(): String? = clientId()?.let(AniListAuth::authorizeUrl)

    /** Completes the OAuth redirect (from the browser or the in-app login page). Throws with a readable message. */
    suspend fun completeLogin(redirectUri: String): Account =
        when (val callback = AniListAuth.parseCallback(redirectUri, System.currentTimeMillis())) {
            is AniListAuth.Callback.Success -> finishLogin(callback.token)
            is AniListAuth.Callback.Failure -> throw IOException(callback.message)
            null -> throw IOException("AniList didn't return a token")
        }

    /** Logs in with a token the user pasted (the token, or the address of AniList's token page). */
    suspend fun loginWithToken(text: String): Account {
        val token = AniListAuth.extractToken(text, System.currentTimeMillis())
            ?: throw IOException("That doesn't look like an AniList token. Copy the whole token from AniList's page.")
        return finishLogin(token)
    }

    private suspend fun finishLogin(token: AniListAuth.Token): Account {
        if (token.expiresAtEpochMs in 1..System.currentTimeMillis()) throw IOException("This token has expired. Get a new one.")
        // Check the token before saving it, so a bad one never shows as logged in.
        val viewer = try {
            aniList.viewer(token.accessToken)
        } catch (e: AniListAuthException) {
            throw IOException("AniList didn't accept this token. It may be cut off, expired or revoked.", e)
        }
        store.save(token.accessToken, token.expiresAtEpochMs, viewer.id, viewer.name, viewer.avatarUrl)
        syncRequester.requestSync()
        return Account(viewer.id, viewer.name, viewer.avatarUrl, token.expiresAtEpochMs)
    }

    /** Imports [userName]'s public list regularly while not logged in (null stops it). */
    suspend fun follow(userName: String?) {
        store.setFollowedUser(userName)
        if (userName != null) syncRequester.requestSync()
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
