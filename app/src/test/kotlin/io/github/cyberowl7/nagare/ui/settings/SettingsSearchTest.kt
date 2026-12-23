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
    fun `every page is in Settings' list, each once`() {
        assertThat(SETTINGS_LAYOUT.flatMap { it.pages }).containsExactlyElementsIn(SettingsPage.entries)
    }

    @Test
    fun `every section is an item of its page, each once, in the order the search scrolls by`() {
        // A found setting's page scrolls to its section's index, so the pages must list exactly these, in this order.
        val sections = SettingsPage.entries.filterNot { it.hasOwnScreen }.flatMap { p -> p.sections.map { it.key } }
        val pages = File("src/main/kotlin/io/github/cyberowl7/nagare/ui/settings/SettingsPages.kt").readText()
        val keys = Regex("""\bitem\(key = "([^"]+)"""").findAll(pages).map { it.groupValues[1] }.toList()
        assertThat(keys).containsNoDuplicates()
        assertThat(keys).containsExactlyElementsIn(sections).inOrder()
    }
}
