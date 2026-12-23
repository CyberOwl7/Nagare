package io.github.cyberowl7.nagare.core.anilist

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.Base64

/**
 * AniList OAuth with the implicit grant: the app opens [authorizeUrl], the user approves, and AniList redirects to
 * the client's registered redirect URL with the token in the URL fragment. Tokens are valid for a year; there is no
 * refresh token.
 *
 * Nagare accepts the token three ways, so a login works whatever redirect URL the client was registered with:
 * - the in-app login page catches the redirect to any URL ([AniListLoginPages]);
 * - a browser login redirects to [REDIRECT_URI], which opens the app;
 * - with AniList's own [PIN_REDIRECT_URI], AniList shows the token, and the user pastes it ([extractToken]).
 */
object AniListAuth {
    const val REDIRECT_SCHEME = "nagare"
    const val REDIRECT_HOST = "anilist-auth"
    const val REDIRECT_URI = "$REDIRECT_SCHEME://$REDIRECT_HOST"

    /** AniList's own redirect page: shows the token so it can be copied, for apps without a redirect of their own. */
    const val PIN_REDIRECT_URI = "https://anilist.co/api/v2/oauth/pin"

    /** Where clients are created. */
    const val DEVELOPER_SETTINGS_URL = "https://anilist.co/settings/developer"

    private const val DEFAULT_LIFETIME_MS = 365L * 24 * 3600 * 1000

    data class Token(val accessToken: String, val expiresAtEpochMs: Long)

    /** What an OAuth redirect carried. */
    sealed interface Callback {
        data class Success(val token: Token) : Callback
        data class Failure(val message: String) : Callback
    }

    /** [state] is this login's own code ([newState]); a server that follows OAuth sends it back with the token. */
    fun authorizeUrl(clientId: String, state: String? = null): String =
        "https://anilist.co/api/v2/oauth/authorize?client_id=${clientId.trim()}&response_type=token" +
            (state?.let { "&state=$it" } ?: "")

    /** A code nobody can guess, for one login. */
    fun newState(): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16).also(SecureRandom()::nextBytes))

    /** Whether [url] is a page of AniList's own site over https: the only ones the in-app login shows. */
    fun isAniListPage(url: String): Boolean {
        val u = url.toHttpUrlOrNull() ?: return false
        return u.isHttps && (u.host == "anilist.co" || u.host.endsWith(".anilist.co"))
    }

    /** Client ids are the number AniList shows on the client's page. */
    fun isValidClientId(id: String): Boolean = id.trim().let { it.isNotEmpty() && it.length <= 12 && it.all(Char::isDigit) }

    /** Parses `nagare://anilist-auth#access_token=...&token_type=Bearer&expires_in=31536000`. */
    fun parseRedirect(uri: String, nowMs: Long): Token? {
        if (!uri.startsWith(REDIRECT_URI)) return null
        return (parseCallback(uri, nowMs) as? Callback.Success)?.token
    }

    /**
     * Reads the result of an authorization from the URL AniList redirected to, whichever it is: the token, or the
     * error AniList reported (`error=access_denied&error_description=...`). Null when [url] isn't a redirect.
     */
    fun parseCallback(url: String, nowMs: Long): Callback? {
        val params = urlParams(url)
        params["access_token"]?.takeIf { it.isNotBlank() }?.let { token ->
            val expiresIn = params["expires_in"]?.toLongOrNull()
            val expiresAt = expiresIn?.let { nowMs + it * 1000 } ?: jwtExpiryMs(token) ?: (nowMs + DEFAULT_LIFETIME_MS)
            return Callback.Success(Token(token, expiresAt))
        }
        val error = params["error"] ?: return null
        val description = params["error_description"] ?: params["message"]
        return Callback.Failure(explainError(error, description))
    }

    /**
     * A token pasted by the user: the token itself, or the whole address of AniList's token page (with
     * `#access_token=...`). Null when it can't be a token.
     */
    fun extractToken(text: String, nowMs: Long): Token? {
        val trimmed = text.trim().removeSurrounding("\"")
        if (trimmed.contains("access_token=")) return (parseCallback(trimmed, nowMs) as? Callback.Success)?.token
        val token = trimmed.removePrefix("Bearer ").trim()
        if (token.length < 40 || token.any { it.isWhitespace() }) return null
        return Token(token, jwtExpiryMs(token) ?: (nowMs + DEFAULT_LIFETIME_MS))
    }

    /** AniList tokens are JWTs; their `exp` claim says when they stop working. */
    fun jwtExpiryMs(token: String): Long? {
        val parts = token.split('.')
        if (parts.size != 3) return null
        val payload = runCatching { String(Base64.getUrlDecoder().decode(parts[1].trimEnd('='))) }.getOrNull() ?: return null
        val exp = Regex("\"exp\"\\s*:\\s*(\\d+(?:\\.\\d+)?)").find(payload)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        return (exp * 1000).toLong()
    }

    private fun explainError(error: String, description: String?): String = when (error) {
        "access_denied" -> "You declined the login on AniList"
        "invalid_client", "unauthorized_client" -> "AniList doesn't know this client ID. Check it in Settings → AniList."
        "invalid_request" -> "AniList rejected the request" + (description?.let { ": $it" } ?: ". Check the client's redirect URL.")
        else -> description ?: "AniList reported an error: $error"
    }

    internal fun urlParams(url: String): Map<String, String> {
        val parts = listOf(url.substringAfter('#', ""), url.substringAfter('?', "").substringBefore('#'))
        return parts.flatMap { it.split('&') }.mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i) to runCatching { URLDecoder.decode(it.substring(i + 1), "UTF-8") }.getOrDefault(it.substring(i + 1))
        }.toMap()
    }
}
