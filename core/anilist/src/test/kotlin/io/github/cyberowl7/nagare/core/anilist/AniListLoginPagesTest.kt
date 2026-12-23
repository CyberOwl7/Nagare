package io.github.cyberowl7.nagare.core.anilist

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.anilist.AniListLoginPages.Step
import org.junit.Test

class AniListLoginPagesTest {
    private val login = AniListAuth.authorizeUrl("1234", "mine")
    private val pages = AniListLoginPages(login)
    private val forum = "https://anilist.co/forum/thread/1"
    private val token = "access_token=abc&token_type=Bearer&expires_in=100"
    private val redirects = listOf("nagare://anilist-auth", AniListAuth.PIN_REDIRECT_URI, "https://example.com/done", "http://localhost/")

    private fun show(vararg urls: String) = urls.forEach { assertThat(pages.onShown(it)).isEqualTo(Step.SHOW) }

    @Test
    fun `approving finishes the login with any redirect URL, with or without the state`() {
        for (redirect in redirects) for (state in listOf("", "&state=mine")) for (isRedirect in listOf(true, false)) {
            val p = AniListLoginPages(login)
            p.onShown(login)
            assertThat(p.onNavigate("$redirect#$token$state", isRedirect)).isEqualTo(Step.FINISH)
        }
    }

    @Test
    fun `declining finishes the login`() {
        show(login)
        assertThat(pages.onNavigate("nagare://anilist-auth?error=access_denied", true)).isEqualTo(Step.FINISH)
        assertThat(pages.onNavigate("${AniListAuth.PIN_REDIRECT_URI}?error=access_denied&state=mine", true)).isEqualTo(Step.FINISH)
    }

    @Test
    fun `an approved client is redirected without a page in between`() {
        assertThat(pages.onNavigate("nagare://anilist-auth#$token", true)).isEqualTo(Step.FINISH)
    }

    @Test
    fun `logging in first, then being sent on to the authorization page and back`() {
        assertThat(pages.onNavigate("https://anilist.co/login", true)).isEqualTo(Step.SHOW)
        show("https://anilist.co/login")
        assertThat(pages.onNavigate(AniListAuth.authorizeUrl("1234"), false)).isEqualTo(Step.SHOW)
        assertThat(pages.onNavigate("nagare://anilist-auth#$token", true)).isEqualTo(Step.FINISH)
    }

    @Test
    fun `the token page is recognized once it's shown, too`() {
        show(login)
        assertThat(pages.onShown("${AniListAuth.PIN_REDIRECT_URI}#$token")).isEqualTo(Step.FINISH)
    }

    @Test
    fun `a link with someone's token on AniList's own pages is refused`() {
        show(login, "https://anilist.co/login", forum)
        for (redirect in redirects + forum + AniListAuth.authorizeUrl("1234")) for (state in listOf("", "&state=", "&state=guess")) {
            assertThat(pages.onNavigate("$redirect#$token$state", false)).isEqualTo(Step.REFUSE)
            assertThat(pages.onNavigate("$redirect#$token$state", true)).isEqualTo(Step.REFUSE)
            assertThat(pages.onShown("$redirect#$token$state")).isEqualTo(Step.REFUSE)
        }
    }

    @Test
    fun `a link tapped while the authorization page is still loading is refused`() {
        show(login, forum)
        assertThat(pages.onNavigate(login, false)).isEqualTo(Step.SHOW)
        assertThat(pages.onNavigate("nagare://anilist-auth#$token", false)).isEqualTo(Step.REFUSE)
        assertThat(pages.onShown("$forum#$token")).isEqualTo(Step.REFUSE)
    }

    @Test
    fun `another client's authorization page can't finish the login`() {
        for (other in listOf(AniListAuth.authorizeUrl("999"), AniListAuth.authorizeUrl("999") + "&client_id=1234", "https://anilist.co/api/v2/oauth/authorize")) {
            show(other)
            assertThat(pages.onNavigate("nagare://anilist-auth#$token", true)).isEqualTo(Step.REFUSE)
        }
    }

    @Test
    fun `the wrong state is refused even from the authorization page`() {
        show(login)
        assertThat(pages.onNavigate("nagare://anilist-auth#$token&state=other", true)).isEqualTo(Step.REFUSE)
    }

    @Test
    fun `other pages are shown or left, and an error in a link doesn't end the login`() {
        show(login, "https://anilist.co/login?error=1", forum)
        assertThat(pages.onNavigate("https://anilist.co/anime/1", false)).isEqualTo(Step.SHOW)
        assertThat(pages.onNavigate("https://example.com/", false)).isEqualTo(Step.LEAVE)
        assertThat(pages.onNavigate("https://example.com/?error=Your+account+is+locked", false)).isEqualTo(Step.LEAVE)
    }

    @Test
    fun `each login has a state of its own, safe in an address`() {
        val states = List(50) { AniListAuth.newState() }
        assertThat(states.toSet()).hasSize(50)
        states.forEach { assertThat(it).matches("[A-Za-z0-9_-]{22}") }
    }
}
