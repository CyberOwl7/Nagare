package io.github.cyberowl7.nagare.core.model

/**
 * Takes the secrets out of text that leaves the phone: a debug log or a crash report, made to be sent to someone.
 *
 * Addresses are the main carrier: a debrid addon's manifest and its links have the account's API key in the path, a
 * private tracker's announce address its passkey. So an address keeps only its scheme and host, whatever it is for.
 */
object Secrets {
    /** To its end by whitespace or a quote: brackets and commas can be part of the address, so they go with it. */
    private val ADDRESS = Regex("""\b(https?|wss?|udp|stremio|nagare)://[^\s"]+""", RegexOption.IGNORE_CASE)

    /** An address inside another one (a magnet's `tr=`, a proxy's `?url=`). */
    private val ENCODED_ADDRESS = Regex("""\b(https?|wss?|udp)%3A%2F%2F[^\s"&]+""", RegexOption.IGNORE_CASE)

    /** `access_token=…`, `"apiKey": "…"`, `Authorization: Bearer …`. */
    private val NAMED = Regex(
        """((?:access_?|auth_?|refresh_?)?token|api_?key|pass(?:word|key)|authorization)("?\s*[=:]\s*"?)(?:(?:Bearer|Basic)\s+)?[^\s"&,;)}\]]+""",
        RegexOption.IGNORE_CASE,
    )

    /** `Cookie: a=…; b=…`: all of them, so to the end of the line or the quote. */
    private val COOKIES = Regex("""(cookie"?\s*[=:]\s*"?)[^\r\n"]+""", RegexOption.IGNORE_CASE)
    private val BEARER = Regex("""\bBearer\s+[A-Za-z0-9._~+/=-]{8,}""", RegexOption.IGNORE_CASE)

    /** AniList's tokens, wherever they turn up. */
    private val JWT = Regex("""\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]+(?:\.[A-Za-z0-9_-]+)?""")

    private const val CUT = "…"

    /** [text] without the secrets it may carry. Meant for a line or a report at a time. */
    fun redact(text: String): String {
        var out = text
        // Most lines of a log have none of these: looked for first, as a log has tens of thousands of lines.
        if ("://" in out) out = ADDRESS.replace(out) { redactUrl(it.value) }
        if (out.contains("%3A%2F%2F", ignoreCase = true)) out = ENCODED_ADDRESS.replace(out) { it.groupValues[1] + "%3A%2F%2F" + CUT }
        if ('=' in out || ':' in out) out = NAMED.replace(out) { it.groupValues[1] + it.groupValues[2] + CUT }
        if (out.contains("cookie", ignoreCase = true)) out = COOKIES.replace(out) { it.groupValues[1] + CUT }
        if (out.contains("bearer", ignoreCase = true)) out = BEARER.replace(out, "Bearer $CUT")
        if ("eyJ" in out) out = JWT.replace(out, CUT)
        return out
    }

    /**
     * [url] down to its scheme and host, whatever follows them (an addon's link can have spaces in it, where [redact]
     * would take it to end). Nagare's own server on this phone keeps its whole address: it says which file is played,
     * and its token is worth nothing once the stream is closed.
     */
    fun redactUrl(url: String): String {
        val scheme = url.substringBefore("://", "")
        if (scheme.isEmpty()) return url
        val rest = url.substring(scheme.length + 3)
        val end = rest.indexOfAny(charArrayOf('/', '?', '#', '\\')).let { if (it < 0) rest.length else it }
        // A name and password can stand before the host.
        val host = rest.substring(0, end).substringAfterLast('@')
        if (host.substringBefore(':') == LOOPBACK) return url
        return "$scheme://$host" + if (end < rest.length) "/$CUT" else ""
    }

    private const val LOOPBACK = "127.0.0.1"
}
