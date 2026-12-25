package io.github.cyberowl7.nagare.core.data

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import io.github.cyberowl7.nagare.core.data.backup.writeWhole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File

/** The logged-in AniList account. */
data class Account(
    val userId: Int,
    val name: String,
    val avatarUrl: String?,
    val expiresAtEpochMs: Long,
    /** Set when AniList rejected the token; the user must log in again. */
    val needsReauth: Boolean = false,
)

/** How the last AniList sync or import went, for the settings screen. */
data class SyncStatus(
    /** Last sync or import that finished, epoch millis; 0 = never. */
    val lastSuccessAt: Long = 0,
    /** Why the last attempt failed; null after a success. */
    val lastError: String? = null,
    val lastErrorAt: Long = 0,
    /** A public AniList profile whose list is imported regularly while not logged in. */
    val followedUser: String? = null,
    /** Something about the last sync the user should know, although it went through. */
    val notice: String? = null,
)

/** Encrypts small secrets at rest. */
interface SecretCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(cipher: ByteArray): ByteArray
}

/**
 * AES-256-GCM via Tink, with the keyset wrapped by a key in the Android Keystore. The wrapped keyset is kept a second
 * time in [copy]: without it, the stored login can't be read any more.
 */
class KeystoreSecretCipher(private val context: Context, private val copy: File) : SecretCipher {
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private var opened: Aead? = null

    /** To save a login. When the key is beyond help, a new one takes its place: this login doesn't need the old one. */
    override fun encrypt(plain: ByteArray): ByteArray = (runCatching { aead() }.getOrElse { startOver() }).encrypt(plain, AD)

    override fun decrypt(cipher: ByteArray): ByteArray = aead().decrypt(cipher, AD)

    @Synchronized
    private fun aead(): Aead = opened ?: open().also { opened = it }

    /** Opens the keyset, or the copy of it when it's gone or can't be read. */
    private fun open(): Aead {
        val stored = prefs.getString(KEYSET, null)
        val kept = runCatching { copy.readText() }.getOrNull()?.ifBlank { null }
        if (stored == null && kept != null) put(kept)
        val aead = try {
            readKeyset()
        } catch (e: Exception) {
            if (stored == null || kept == null || kept == stored) throw e
            put(kept)
            try {
                readKeyset()
            } catch (_: Exception) {
                put(stored) // no better: the Keystore may only be failing for now
                throw e
            }
        }
        val current = prefs.getString(KEYSET, null)
        if (current != null && current != kept) runCatching { copy.writeWhole(current.toByteArray()) }
        return aead
    }

    /** The old keyset goes only once there's a new one: with the Keystore failing for now, neither can be read. */
    @Synchronized
    private fun startOver(): Aead {
        val old = prefs.getString(KEYSET, null)
        prefs.edit().remove(KEYSET).commit()
        try {
            opened = readKeyset()
        } catch (e: Exception) {
            old?.let(::put)
            throw e
        }
        copy.delete()
        return aead()
    }

    private fun put(keyset: String) = prefs.edit().putString(KEYSET, keyset).commit()

    /** Makes a new keyset when there's none. */
    private fun readKeyset(): Aead {
        AeadConfig.register()
        return AndroidKeysetManager.Builder()
            .withSharedPref(context, KEYSET, PREFS)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri("android-keystore://nagare_master_key")
            .build()
            .keysetHandle
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    private companion object {
        val AD = "nagare-anilist-token".toByteArray()
        const val KEYSET = "nagare_keyset"
        const val PREFS = "nagare_secure_prefs"
    }
}

/** Stores the AniList account and its token (encrypted) in DataStore. */
class AccountStore(private val store: DataStore<Preferences>, private val cipher: SecretCipher) {
    private object K {
        val token = stringPreferencesKey("anilist_token_enc")
        val userId = intPreferencesKey("anilist_user_id")
        val name = stringPreferencesKey("anilist_user_name")
        val avatar = stringPreferencesKey("anilist_avatar")
        val expires = longPreferencesKey("anilist_expires")
        val reauth = stringPreferencesKey("anilist_needs_reauth")
        val lastSuccess = longPreferencesKey("sync_last_success")
        val lastError = stringPreferencesKey("sync_last_error")
        val lastErrorAt = longPreferencesKey("sync_last_error_at")
        val syncNotice = stringPreferencesKey("sync_notice")
        val followedUser = stringPreferencesKey("anilist_followed_user")
        val loginStartedAt = longPreferencesKey("anilist_login_started_at")
    }

    val account: Flow<Account?> = store.data.map { p ->
        val id = p[K.userId] ?: return@map null
        if (p[K.token] == null) return@map null
        Account(id, p[K.name] ?: "?", p[K.avatar], p[K.expires] ?: 0, p[K.reauth] == "1")
    }

    val syncStatus: Flow<SyncStatus> = store.data.map { p ->
        SyncStatus(p[K.lastSuccess] ?: 0, p[K.lastError], p[K.lastErrorAt] ?: 0, p[K.followedUser], p[K.syncNotice])
    }

    /** [notice] takes the place of the last one, unless [keepNotice]: this said nothing about what that one is about. */
    suspend fun recordSuccess(notice: String? = null, keepNotice: Boolean = false, now: Long = System.currentTimeMillis()) = store.edit {
        it[K.lastSuccess] = now
        if (notice != null) it[K.syncNotice] = notice else if (!keepNotice) it.remove(K.syncNotice)
        it.remove(K.lastError)
        it.remove(K.lastErrorAt)
    }

    suspend fun recordFailure(message: String, now: Long = System.currentTimeMillis()) = store.edit {
        it[K.lastError] = message
        it[K.lastErrorAt] = now
    }

    suspend fun followedUser(): String? = store.data.first()[K.followedUser]

    suspend fun setFollowedUser(name: String?) = store.edit {
        if (name.isNullOrBlank()) it.remove(K.followedUser) else it[K.followedUser] = name.trim()
    }

    /** The login's token; null when there's none, it expired, or AniList rejected it (every request would be sent twice). */
    suspend fun token(): String? {
        val p = store.data.first()
        if (p[K.reauth] == "1") return null
        val enc = p[K.token] ?: return null
        if ((p[K.expires] ?: 0) in 1 until System.currentTimeMillis()) return null
        return runCatching { String(cipher.decrypt(Base64.decode(enc, Base64.NO_WRAP))) }.getOrNull()
    }

    suspend fun save(token: String, expiresAtEpochMs: Long, userId: Int, name: String, avatarUrl: String?) {
        val enc = Base64.encodeToString(cipher.encrypt(token.toByteArray()), Base64.NO_WRAP)
        store.edit {
            it[K.token] = enc
            it[K.expires] = expiresAtEpochMs
            it[K.userId] = userId
            it[K.name] = name
            if (avatarUrl != null) it[K.avatar] = avatarUrl else it.remove(K.avatar)
            it.remove(K.reauth)
        }
    }

    /** The AniList user the stored login belongs to, even when its token was rejected. */
    suspend fun storedUserId(): Int? = store.data.first()[K.userId]

    suspend fun markNeedsReauth() = store.edit { it[K.reauth] = "1" }

    /** Remembers that a login was started from the app, so a redirect that arrives later can be trusted. */
    suspend fun markLoginStarted(now: Long = System.currentTimeMillis()) = store.edit { it[K.loginStartedAt] = now }

    /** When the last login was started from the app (0 = none pending), and forgets it: a redirect is used once. */
    suspend fun takeLoginStartedAt(): Long {
        var at = 0L
        store.edit { at = it[K.loginStartedAt] ?: 0L; it.remove(K.loginStartedAt) }
        return at
    }

    suspend fun clear() = store.edit { p ->
        listOf(K.token, K.userId, K.name, K.avatar, K.expires, K.reauth, K.lastSuccess, K.lastError, K.lastErrorAt, K.syncNotice).forEach { p.remove(it) }
    }
}
