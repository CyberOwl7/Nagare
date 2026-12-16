package io.github.cyberowl7.nagare.core.sources

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test

class GitHubReleaseClientTest {
    private val server = MockWebServer()
    private lateinit var client: GitHubReleaseClient

    @Before fun setUp() {
        server.start()
        client = GitHubReleaseClient(OkHttpClient(), server.url("/"), "owner/app")
    }

    @After fun tearDown() = server.close()

    @Test
    fun `reads the tag, the page and the APK`() = runTest {
        server.enqueue(
            MockResponse(
                body = """{"tag_name":"v0.7.20","html_url":"https://github.com/owner/app/releases/tag/v0.7.20",
                    "draft":false,"prerelease":false,"body":"Fixes",
                    "assets":[{"name":"notes.txt","browser_download_url":"https://x/notes.txt"},
                              {"name":"Nagare-0.7.20.apk","browser_download_url":"https://x/Nagare-0.7.20.apk"}]}""",
            ),
        )
        val release = client.latest()
        assertThat(release).isEqualTo(
            LatestRelease("v0.7.20", "https://github.com/owner/app/releases/tag/v0.7.20", "https://x/Nagare-0.7.20.apk", "Fixes"),
        )
        assertThat(server.takeRequest().url.encodedPath).isEqualTo("/repos/owner/app/releases/latest")
    }

    @Test
    fun `no release yet is null`() = runTest {
        server.enqueue(MockResponse(code = 404))
        assertThat(client.latest()).isNull()
    }
}
