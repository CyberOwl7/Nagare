package io.github.cyberowl7.nagare.ui.settings

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LanguageNameTest {
    @Test
    fun `languages show by name, unknown codes as they are`() {
        assertThat(languageName("")).isEqualTo("No preference")
        assertThat(languageName("ja")).isEqualTo("Japanese")
        assertThat(languageName("pt-BR")).isEqualTo("Portuguese (Brazil)")
        assertThat(languageName("qqx")).isEqualTo("qqx")
    }
}
