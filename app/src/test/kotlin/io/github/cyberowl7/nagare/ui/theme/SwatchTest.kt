package io.github.cyberowl7.nagare.ui.theme

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.cyberowl7.nagare.core.data.ColourTheme
import io.github.cyberowl7.nagare.core.data.Hemisphere
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Material You stored on Android 11 (seeded from the old key, or restored from a newer phone's backup). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class SwatchTest {
    @Test
    fun `stored Material You shows Nagare's swatch below Android 12`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        for (dark in listOf(false, true)) {
            assertEquals(
                swatchOf(ColourTheme.NAGARE, Hemisphere.AUTO, dark, context),
                swatchOf(ColourTheme.DYNAMIC, Hemisphere.AUTO, dark, context),
            )
        }
    }
}
