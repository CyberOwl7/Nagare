package io.github.cyberowl7.nagare.ui.settings

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SettingsSearchTest {
    @Test
    fun `finds settings by any part, sections first, ignoring case and accents`() {
        assertThat(SettingsSearch.find("THEME").first().section.key).isEqualTo("Theme")
        assertThat(SettingsSearch.find("pictúre").map { it.label }).contains("Back goes to picture-in-picture")
        assertThat(SettingsSearch.find("amoled").single().section.key).isEqualTo("Theme")
        assertThat(SettingsSearch.find("  ")).isEmpty()
    }

    @Test
    fun `every section is a list item, each once`() {
        val sections = SETTINGS_LAYOUT.flatMap { g -> g.sections.map { it.key } }
        assertThat(sections).containsNoDuplicates()
        assertThat(SETTINGS_ITEM_KEYS).containsAtLeastElementsIn(sections)
    }
}
