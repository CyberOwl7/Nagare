package io.github.cyberowl7.nagare.core.anilist

/**
 * AniList OAuth with the implicit grant: the app opens [authorizeUrl] in a browser tab, AniList redirects to
 * the client's registered redirect URL ([REDIRECT_URI]) with the token in the URL fragment.
 * Tokens are valid for a year; there is no refresh token.
 */
object AniListAuth {
    const val REDIRECT_SCHEME = "nagare"
    const val REDIRECT_HOST = "anilist-auth"
    const val REDIRECT_URI = "$REDIRECT_SCHEME://$REDIRECT_HOST"

    data class Token(val accessToken: String, val expiresAtEpochMs: Long)

    fun authorizeUrl(clientId: String): String =
        "https://anilist.co/api/v2/oauth/authorize?client_id=$clientId&response_type=token"

    /** Parses `nagare://anilist-auth#access_token=...&token_type=Bearer&expires_in=31536000`. */
    fun parseRedirect(uri: String, nowMs: Long): Token? {
        if (!uri.startsWith(REDIRECT_URI)) return null
        val fragment = uri.substringAfter('#', "").ifEmpty { uri.substringAfter('?', "") }
        val params = fragment.split('&').mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i) to java.net.URLDecoder.decode(it.substring(i + 1), Charsets.UTF_8)
        }.toMap()
        val token = params["access_token"]?.takeIf { it.isNotBlank() } ?: return null
        val expiresIn = params["expires_in"]?.toLongOrNull() ?: (365L * 24 * 3600)
        return Token(token, nowMs + expiresIn * 1000)
    }
}
