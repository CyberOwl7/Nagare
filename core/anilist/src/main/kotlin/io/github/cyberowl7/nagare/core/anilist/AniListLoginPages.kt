package io.github.cyberowl7.nagare.core.anilist

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Follows the pages of one in-app login, started at [loginUrl], and decides which address ends it.
 *
 * The client can have any redirect URL, so the address alone doesn't say whether AniList sent the token: a link with
 * someone else's token in it, posted on AniList's own site, looks the same. A token is only taken when it carries this
 * login's `state` or comes straight from the authorization page of this client. The second is there because AniList
 * doesn't document whether it returns `state`; a token with another `state` is always refused.
 */
class AniListLoginPages(private val loginUrl: String) {
    enum class Step {
        /** One of AniList's pages: show it. */
        SHOW,

        /** Not AniList's page: don't show it. */
        LEAVE,

        /** AniList's answer to this login. */
        FINISH,

        /** A token that isn't AniList's answer to this login. */
        REFUSE,
    }

    private val state = AniListAuth.urlParams(loginUrl)["state"]
    private val clientId = loginUrl.toHttpUrlOrNull()?.queryParameter("client_id")

    /** The page on screen; null before the first one. */
    private var page: String? = null

    /** The address being loaded, which a server redirect comes from. */
    private var loading: String? = loginUrl

    /** The page is about to go to [target]: by a link, a script or a form, or a server's redirect ([isRedirect]). */
    fun onNavigate(target: String, isRedirect: Boolean): Step {
        // A link comes from the page on screen, even while another address is still loading.
        val step = decide(target, from = if (isRedirect) loading ?: page else page)
        if (step == Step.SHOW) loading = target
        return step
    }

    /** [url] is on screen now, or the page changed its own address to it (which [onNavigate] doesn't hear of). */
    fun onShown(url: String): Step {
        val step = decide(url, from = page ?: loginUrl)
        if (step == Step.SHOW) {
            page = url
            loading = null
        }
        return step
    }

    private fun decide(target: String, from: String?): Step {
        val callback = AniListAuth.parseCallback(target, nowMs = 0)
        val own = AniListAuth.isAniListPage(target)
        if (callback != null) {
            val returned = AniListAuth.urlParams(target)["state"]
            val answersThisLogin = if (returned != null) returned == state else from != null && isAuthorizationPage(from)
            when {
                callback is AniListAuth.Callback.Success -> return if (answersThisLogin) Step.FINISH else Step.REFUSE
                // AniList's own pages can carry "error=" for other reasons; only a redirect ends the login.
                answersThisLogin && (!own || target.startsWith(AniListAuth.PIN_REDIRECT_URI)) -> return Step.FINISH
            }
        }
        return if (own) Step.SHOW else Step.LEAVE
    }

    /** Another client's authorization page doesn't count: its owner chose where it redirects to. */
    private fun isAuthorizationPage(url: String): Boolean {
        val u = url.toHttpUrlOrNull() ?: return false
        return AniListAuth.isAniListPage(url) && u.encodedPath.trimEnd('/') == AUTHORIZE_PATH &&
            clientId != null && u.queryParameterValues("client_id") == listOf(clientId)
    }

    private companion object {
        val AUTHORIZE_PATH = AniListAuth.authorizeUrl("").toHttpUrlOrNull()!!.encodedPath
    }
}
