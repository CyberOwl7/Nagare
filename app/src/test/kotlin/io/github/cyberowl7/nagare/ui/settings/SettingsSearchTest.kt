package io.github.cyberowl7.nagare.ui.settings

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

class SettingsSearchTest {
    @Test
    fun `finds settings by any part, sections first, ignoring case and accents`() {
        assertThat(SettingsSearch.find("THEME").first().section.key).isEqualTo("Theme")
        assertThat(SettingsSearch.find("pictúre").map { it.label }).contains("Back goes to picture-in-picture")
        assertThat(SettingsSearch.find("amoled").single().section.key).isEqualTo("Theme")
        assertThat(SettingsSearch.find("  ")).isEmpty()
    }

    @Test
    fun `every section is a list item, each once, in the order the search and Go to section scroll by`() {
        val sections = SETTINGS_LAYOUT.flatMap { g -> g.sections.map { it.key } }
        assertThat(sections).containsNoDuplicates()
        // Jumps scroll to an item's index in SETTINGS_ITEM_KEYS, so the page must list exactly those, in that order.
        val page = File("src/main/kotlin/io/github/cyberowl7/nagare/ui/settings/SettingsScreen.kt").readText()
        val pageKeys = Regex("""\bitem\(key = "([^"]+)"""").findAll(page).map { it.groupValues[1] }.toList()
        assertThat(pageKeys).containsExactlyElementsIn(SETTINGS_ITEM_KEYS).inOrder()
    }
}
