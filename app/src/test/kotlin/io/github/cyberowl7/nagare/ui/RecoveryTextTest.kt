package io.github.cyberowl7.nagare.ui

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.data.DateStyle
import io.github.cyberowl7.nagare.core.data.backup.Recovery
import io.github.cyberowl7.nagare.ui.components.AppFormats
import org.junit.Test
import java.time.ZoneOffset
import java.util.Locale

class RecoveryTextTest {
    private val formats = AppFormats(use24h = true, dateStyle = DateStyle.ISO, locale = Locale.ENGLISH, zone = ZoneOffset.UTC)

    @Test
    fun `says what went back to which copy, and what may be missing`() {
        val text = recoveryText(listOf(Recovery("library, history and addons", 1_700_000_000_000)), formats)
        assertThat(text).contains("Your library, history and addons: damaged, now back to the automatic copy from 2023-11-14, 22:13.")
        assertThat(text).contains("Changes made after a copy may be missing")
    }

    @Test
    fun `says so when there was no copy`() {
        val text = recoveryText(listOf(Recovery("settings", null)), formats)
        assertThat(text).isEqualTo("Your settings: damaged, with no copy to go back to, so it starts empty.")
    }
}
