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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** The logged-in AniList account. */
data class Account(
    val userId: Int,
    val name: String,
    val avatarUrl: String?,
    val expiresAtEpochMs: Long,
    /** Set when AniList rejected the token; the user must log in again. */
    val needsReauth: Boolean = false,
)

/** Encrypts small secrets at rest. */
interface SecretCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(cipher: ByteArray): ByteArray
}

/** AES-256-GCM via Tink, with the keyset wrapped by a key in the Android Keystore. */
class KeystoreSecretCipher(context: Context) : SecretCipher {
    private val aead: Aead by lazy {
        AeadConfig.register()
        AndroidKeysetManager.Builder()
            .withSharedPref(context, "nagare_keyset", "nagare_secure_prefs")
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri("android-keystore://nagare_master_key")
            .build()
            .keysetHandle
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    override fun encrypt(plain: ByteArray): ByteArray = aead.encrypt(plain, AD)
    override fun decrypt(cipher: ByteArray): ByteArray = aead.decrypt(cipher, AD)

    private companion object {
        val AD = "nagare-anilist-token".toByteArray()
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
    }

    val account: Flow<Account?> = store.data.map { p ->
        val id = p[K.userId] ?: return@map null
        if (p[K.token] == null) return@map null
        Account(id, p[K.name] ?: "?", p[K.avatar], p[K.expires] ?: 0, p[K.reauth] == "1")
    }

    suspend fun token(): String? {
        val p = store.data.first()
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

    suspend fun markNeedsReauth() = store.edit { it[K.reauth] = "1" }

    suspend fun clear() = store.edit { p ->
        listOf(K.token, K.userId, K.name, K.avatar, K.expires, K.reauth).forEach { p.remove(it) }
    }
}
