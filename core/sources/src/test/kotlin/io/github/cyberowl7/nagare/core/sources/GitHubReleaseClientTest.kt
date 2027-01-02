package io.github.cyberowl7.nagare.core.sources

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.attempt
import io.github.cyberowl7.nagare.core.net.HttpException
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

class GitHubReleaseClientTest {
    @get:Rule val folder = TemporaryFolder()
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
                              {"name":"Nagare-0.7.20.apk","browser_download_url":"https://x/Nagare-0.7.20.apk",
                               "size":34,"digest":"sha256:AB12"}]}""",
            ),
        )
        val release = client.latest()
        assertThat(release).isEqualTo(
            LatestRelease("v0.7.20", "https://github.com/owner/app/releases/tag/v0.7.20", "https://x/Nagare-0.7.20.apk", "Fixes", 34, "ab12"),
        )
        assertThat(server.takeRequest().url.encodedPath).isEqualTo("/repos/owner/app/releases/latest")
    }

    @Test
    fun `no release yet is null`() = runTest {
        server.enqueue(MockResponse(code = 404))
        assertThat(client.latest()).isNull()
    }

    private fun release(size: Long? = 5, sha256: String? = HELLO) =
        LatestRelease("v1", "https://x", server.url("/a.apk").toString(), "", size, sha256)

    @Test
    fun `downloads the APK and checks it`() = runTest {
        server.enqueue(MockResponse(body = "hello"))
        val target = File(folder.root, "updates/a.apk")
        val progress = CopyOnWriteArrayList<Float?>()
        client.download(release(), target) { progress += it }
        assertThat(target.readText()).isEqualTo("hello")
        assertThat(progress.last()).isEqualTo(1f)
        assertThat(target.parentFile!!.list()).asList().containsExactly("a.apk")
        assertThat(client.isComplete(target, release())).isTrue()
        target.writeText("jello")
        assertThat(client.isComplete(target, release())).isFalse()
        assertThat(client.isComplete(target, release(sha256 = null))).isFalse()
    }

    @Test
    fun `a download that isn't what GitHub said leaves nothing behind`() = runTest {
        val target = File(folder.root, "updates/a.apk")
        for ((body, release) in listOf("jello" to release(), "hell" to release(), "hello!" to release(), "hi" to release(size = null))) {
            server.enqueue(MockResponse(body = body))
            assertThat(attempt { client.download(release, target) }.exceptionOrNull()).isInstanceOf(IOException::class.java)
            assertThat(target.parentFile!!.list()).isEmpty()
        }
        server.enqueue(MockResponse(code = 404))
        assertThat(attempt { client.download(release(), target) }.exceptionOrNull()).isInstanceOf(HttpException::class.java)
    }

    @Test
    fun `without a checksum nothing is downloaded`() = runTest {
        val target = File(folder.root, "updates/a.apk")
        assertThat(attempt { client.download(release(sha256 = null), target) }.exceptionOrNull()).isInstanceOf(IOException::class.java)
        assertThat(server.requestCount).isEqualTo(0)
        assertThat(target.exists()).isFalse()
    }

    private companion object {
        const val HELLO = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
    }
}
