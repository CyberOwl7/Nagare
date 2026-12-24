package io.github.cyberowl7.nagare.core.data.repo

import io.github.cyberowl7.nagare.core.anilist.AniListAuth
import io.github.cyberowl7.nagare.core.anilist.AniListAuthException
import io.github.cyberowl7.nagare.core.anilist.AniListClient
import io.github.cyberowl7.nagare.core.data.Account
import io.github.cyberowl7.nagare.core.data.AccountStore
import io.github.cyberowl7.nagare.core.data.SettingsRepository
import io.github.cyberowl7.nagare.core.data.SyncStatus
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
    private val syncRequester: SyncRequester,
    // Lazy: only logging out needs it.
    private val sync: dagger.Lazy<SyncRepository>,
    @param:Named("buildAniListClientId") private val buildClientId: String,
) {
    val account: Flow<Account?> = store.account

    val syncStatus: Flow<SyncStatus> = store.syncStatus

    /** Whether this build comes with an AniList client id, so logging in needs no setup. */
    val hasBuiltInClientId: Boolean get() = buildClientId.isNotBlank()

    /** The AniList client id to log in with: the user's own if set, else the one the app was built with. */
    suspend fun clientId(): String? =
        settings.current().aniListClientId.ifBlank { buildClientId }.takeIf { it.isNotBlank() }

    /**
     * AniList's login page, for the in-app login page, which catches the redirect itself ([completeLogin]). Each one is
     * a login of its own, with its own `state`.
     */
    suspend fun loginUrl(): String? = clientId()?.let { AniListAuth.authorizeUrl(it, AniListAuth.newState()) }

    /** AniList's login page for a browser; asking for it starts a login, so the redirect back to the app is accepted. */
    suspend fun browserLoginUrl(): String? = clientId()?.let { AniListAuth.authorizeUrl(it) }?.also { store.markLoginStarted() }

    /**
     * Completes a redirect that reached the app from outside (the browser). Any app or page can open a
     * nagare:// link, so it's only taken when a browser login was started here recently: otherwise a crafted link could log
     * the app into someone else's account and send them this library.
     */
    suspend fun completeExternalLogin(redirectUri: String): Account {
        val startedAt = store.takeLoginStartedAt()
        if (startedAt <= 0 || System.currentTimeMillis() - startedAt > LOGIN_WINDOW_MS) {
            throw IOException("This login wasn't started from Nagare. Start it from Settings → AniList.")
        }
        return finishRedirect(redirectUri)
    }

    /** Completes the OAuth redirect caught by the in-app login page. Throws with a readable message. */
    suspend fun completeLogin(redirectUri: String): Account {
        store.takeLoginStartedAt() // this login is done; a stray redirect later isn't part of it
        return finishRedirect(redirectUri)
    }

    private suspend fun finishRedirect(redirectUri: String): Account =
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
        // Another account: entries still marked as synced with the old one would look removed on the website and be
        // deleted locally, and its queued changes would go to this account. Log out first, as the user would.
        // Without a record of who it was, it may have been another: the same, but for what's waiting to be sent.
        when (store.storedUserId()) {
            viewer.id -> Unit
            null -> sync.get().forgetLastAccount()
            else -> sync.get().logout()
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
    suspend fun logout() = sync.get().logout()

    private companion object {
        /** How long a login started in the app may take in the browser. */
        const val LOGIN_WINDOW_MS = 30 * 60_000L
    }
}
