package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SecretsTest {
    @Test
    fun `an address keeps its scheme and host only`() {
        assertThat(Secrets.redact("load failed: https://debrid.example/dl/SECRETKEY/ep1.mkv?auth=SECRET, retrying"))
            .isEqualTo("load failed: https://debrid.example/… retrying")
        // The stream list's key for a direct link, in the brackets the player logs it in.
        assertThat(Secrets.redact("playing 1080p [http:https://user:SECRET@addon.example:8443/realdebrid=SECRET/x]"))
            .isEqualTo("playing 1080p [http:https://addon.example:8443/…")
        assertThat(Secrets.redact("stremio://addon.example/apikey=SECRET/manifest.json")).isEqualTo("stremio://addon.example/…")
        assertThat(Secrets.redact("two: https://a.example/SECRET http://b.example?k=SECRET")).isEqualTo("two: https://a.example/… http://b.example/…")
        assertThat(Secrets.redact("host only: https://graphql.anilist.co")).isEqualTo("host only: https://graphql.anilist.co")
    }

    @Test
    fun `an address with spaces is cut whole when it's known to be one`() {
        assertThat(Secrets.redactUrl("http:https://debrid.example/dl/My Show 01.mkv?key=SECRET")).isEqualTo("http:https://debrid.example/…")
        assertThat(Secrets.redactUrl("torrent:abcdef")).isEqualTo("torrent:abcdef")
    }

    @Test
    fun `addresses inside another one go too`() {
        assertThat(Secrets.redact("magnet:?xt=urn:btih:abc&tr=https%3A%2F%2Ftracker.example%2FSECRET%2Fannounce&dn=Show"))
            .isEqualTo("magnet:?xt=urn:btih:abc&tr=https%3A%2F%2F…&dn=Show")
    }

    @Test
    fun `the phone's own stream server stays readable`() {
        val line = "GET http://127.0.0.1:41234/abc123/Show%2001.mkv"
        assertThat(Secrets.redact(line)).isEqualTo(line)
        // Only the address itself, not a host that starts like it.
        assertThat(Secrets.redact("http://127.0.0.1.evil.example/SECRET")).isEqualTo("http://127.0.0.1.evil.example/…")
        assertThat(Secrets.redact("http://127.0.0.1@evil.example/SECRET")).isEqualTo("http://evil.example/…")
    }

    @Test
    fun `named keys, bearer tokens and AniList's tokens are cut`() {
        val jwt = "eyJ0eXAiOiJKV1QiLCJhbGciOiJSUzI1NiJ9.eyJhdWQiOiIxIn0.c2lnbmF0dXJl"
        for (text in listOf(
            "nagare://anilist-auth#access_token=$jwt&token_type=Bearer",
            "Authorization: Bearer $jwt",
            "headers={Authorization=Bearer $jwt, Accept=*/*}",
            "sent Bearer $jwt",
            "token $jwt was refused",
            """{"apiKey":"$jwt","x":1}""",
            "api_key=$jwt&language=en",
            "passkey=$jwt",
        )) {
            assertThat(Secrets.redact(text)).doesNotContain("eyJ")
            assertThat(Secrets.redact(text)).doesNotContain("c2lnbmF0dXJl")
        }
        assertThat(Secrets.redact("headers={Authorization=Bearer abc, Accept=*/*}")).isEqualTo("headers={Authorization=…, Accept=*/*}")
    }

    @Test
    fun `every cookie goes, not only the first`() {
        assertThat(Secrets.redact("Cookie: a=1; session=SECRET")).isEqualTo("Cookie: …")
        assertThat(Secrets.redact("set-cookie: a=1; Path=/; session=SECRET\nnext line")).isEqualTo("set-cookie: …\nnext line")
        assertThat(Secrets.redact("""{"Cookie":"a=1; b=SECRET","x":1}""")).isEqualTo("""{"Cookie":"…","x":1}""")
    }

    @Test
    fun `a UDP tracker's address is cut like any other`() {
        assertThat(Secrets.redact("announce udp://tracker.example:80/SECRET/announce failed")).isEqualTo("announce udp://tracker.example:80/… failed")
        assertThat(Secrets.redact("tr=udp%3A%2F%2Ftracker.example%3A80%2FSECRET&dn=Show")).isEqualTo("tr=udp%3A%2F%2F…&dn=Show")
    }

    @Test
    fun `an ordinary log line stays as it is`() {
        for (line in listOf(
            "2026-12-23 10:00:00.123 [nagare-torrent] torrent: open 0123456789abcdef: file 3 \"Show - 01.mkv\", 1799844604 bytes at offset 0",
            "java.lang.IllegalStateException: Unexpected JSON token at offset 12: expected ':'",
            "\tat io.github.cyberowl7.nagare.player.PlayerViewModel.start(PlayerViewModel.kt:269)",
            "stats: state=BUFFERING, downloadRate=1234, peers=12",
        )) {
            assertThat(Secrets.redact(line)).isEqualTo(line)
        }
    }

    @Test
    fun `a long line doesn't take long`() {
        val line = "https:".repeat(20_000) + " token".repeat(20_000) + "eyJ" + "a".repeat(100_000)
        val start = System.nanoTime()
        Secrets.redact(line)
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(5_000)
    }
}
