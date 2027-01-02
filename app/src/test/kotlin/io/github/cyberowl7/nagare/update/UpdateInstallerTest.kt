package io.github.cyberowl7.nagare.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.sources.GitHubReleaseClient
import io.github.cyberowl7.nagare.core.sources.LatestRelease
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** The update dialog: from Update to Android's installer, and what happens when the download fails. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class UpdateInstallerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var code = 200
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("")
            .body("hello".toResponseBody("application/octet-stream".toMediaType())).build()
    }.build()
    private val installer = UpdateInstaller(context, GitHubReleaseClient(http), scope).apply {
        // FileProvider compares paths by "/", so on Windows it finds none of them.
        if (File.separatorChar == '\\') shareUri = { "content://${context.packageName}.files/updates/${it.name}".toUri() }
    }
    private val update = UpdateCheck.Available(LatestRelease("v99.0.0", "https://x.test/r", "https://x.test/a.apk", "New things", 5, HELLO))

    /** What Android reads in the downloaded file. */
    private fun apkIs(packageName: String) = shadowOf(context.packageManager).setPackageArchiveInfo(
        File(context.cacheDir, "updates/nagare-99.0.0.apk").path, PackageInfo().apply { this.packageName = packageName },
    )

    @Before fun setUp() = apkIs("io.github.cyberowl7.nagare")

    @After fun tearDown() = scope.cancel()

    private fun show() = compose.setContent { UpdateDialog(update, installer, onDismiss = {}) }

    private fun waitFor(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun `update downloads the APK and opens the installer once`() {
        show()
        compose.onNodeWithText("Update").performClick()
        waitFor("Downloaded.")
        compose.waitForIdle()
        val intent = shadowOf(compose.activity).nextStartedActivity
        assertThat(intent.action).isEqualTo(Intent.ACTION_VIEW)
        assertThat(intent.type).isEqualTo("application/vnd.android.package-archive")
        assertThat(intent.data!!.authority).isEqualTo("${context.packageName}.files")
        assertThat(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION).isNotEqualTo(0)
        assertThat(shadowOf(compose.activity).nextStartedActivity).isNull()
        compose.onNodeWithText("Install").performClick()
        assertThat(shadowOf(compose.activity).nextStartedActivity.data).isEqualTo(intent.data)
    }

    @Test
    fun `an APK of another app never reaches the installer`() {
        apkIs("com.example.other")
        show()
        compose.onNodeWithText("Update").performClick()
        waitFor("isn't Nagare")
        compose.waitForIdle()
        assertThat(shadowOf(compose.activity).nextStartedActivity).isNull()
        assertThat(File(context.cacheDir, "updates").list()).isEmpty()
        compose.onNodeWithText("Open in browser").assertDoesNotExist()
    }

    @Test
    fun `a failed download can be tried again`() {
        code = 500
        show()
        compose.onNodeWithText("Update").performClick()
        waitFor("HTTP 500")
        assertThat(shadowOf(compose.activity).nextStartedActivity).isNull()
        code = 200
        compose.onNodeWithText("Try again").performClick()
        waitFor("Downloaded.")
    }

    @Test
    fun `release notes read as plain text`() {
        assertThat(plainNotes("### Changed\r\n- One **bold** - thing\n  more\n\n### Fixed\n- Issue #3\n"))
            .isEqualTo("Changed\r\n• One bold - thing\n  more\n\nFixed\n• Issue #3")
    }

    @Test
    fun `cleaning up keeps only a version newer than this one`() {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        listOf("nagare-0.0.1.apk", "nagare-99.0.0.apk", "update1.part").forEach { File(dir, it).writeText("x") }
        installer.cleanUp()
        assertThat(dir.list()).asList().containsExactly("nagare-99.0.0.apk")
    }

    private companion object {
        const val HELLO = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
    }
}
