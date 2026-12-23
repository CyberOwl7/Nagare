package io.github.cyberowl7.nagare.ui.settings

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LicencesTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `the app contains its own licence and those of what it's made of`() {
        val text = readLicences(ApplicationProvider.getApplicationContext<Context>()).joinToString("\n\n")
        for (part in listOf("FFmpeg", "libtorrent,", "OpenSSL", "libass", "FriBidi", "Apache License", "Mozilla Public License", "GNU GENERAL PUBLIC LICENSE")) {
            assertThat(text).contains(part)
        }
    }

    @Test
    fun `the sheet shows them`() {
        compose.setContent { LicencesSheet(visible = true, onDismiss = {}) }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("FFmpeg", substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }
}
