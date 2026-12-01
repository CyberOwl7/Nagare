package io.github.cyberowl7.nagare.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.cyberowl7.nagare.core.data.ColourTheme
import io.github.cyberowl7.nagare.core.data.Hemisphere
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class PalettesTest {
    @Test
    fun `every Slimstream theme has a palette`() {
        val needed = ColourTheme.entries - listOf(ColourTheme.NAGARE, ColourTheme.DYNAMIC, ColourTheme.SEASONAL)
        assertEquals(needed.toSet(), PALETTES.keys)
    }

    @Test
    fun `seasons are meteorological and swap in the south`() {
        assertEquals(ColourTheme.WINTER, Seasons.of(12, south = false))
        assertEquals(ColourTheme.SPRING, Seasons.of(3, south = false))
        assertEquals(ColourTheme.AUTUMN, Seasons.of(11, south = false))
        assertEquals(ColourTheme.SUMMER, Seasons.of(1, south = true))
        assertTrue(Seasons.guessSouth(TimeZone.getTimeZone("Australia/Sydney"), 2026))
        assertFalse(Seasons.guessSouth(TimeZone.getTimeZone("Europe/Amsterdam"), 2026))
    }

    @Test
    fun `seasonal resolves to the month's season, Material You falls back before Android 12`() {
        assertEquals(ColourTheme.AUTUMN, resolvedColour(ColourTheme.SEASONAL, Hemisphere.NORTH, month = 11))
        assertEquals(ColourTheme.OCEAN, resolvedColour(ColourTheme.OCEAN, Hemisphere.NORTH, month = 11))
        assertEquals(ColourTheme.NAGARE, resolvedColour(ColourTheme.DYNAMIC, Hemisphere.AUTO, sdk = 30))
        assertEquals(ColourTheme.DYNAMIC, resolvedColour(ColourTheme.DYNAMIC, Hemisphere.AUTO, sdk = 31))
    }

    @Test
    fun `schemes keep text readable`() {
        PALETTES.forEach { (name, palette) ->
            listOf(palette.scheme(dark = false), palette.scheme(dark = true)).forEach { s ->
                listOf(s.background, s.surfaceContainer, s.surfaceContainerHighest).forEach { bg ->
                    assertTrue("$name text on $bg", contrast(s.onSurface, bg) >= 7f)
                }
                assertTrue("$name on primary", contrast(s.onPrimary, s.primary) >= 4.5f)
            }
        }
    }

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }
}
