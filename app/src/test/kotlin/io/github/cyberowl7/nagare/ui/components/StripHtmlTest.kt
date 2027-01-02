package io.github.cyberowl7.nagare.ui.components

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class StripHtmlTest {
    @Test
    fun `a description ends without its source, other brackets stay`() {
        assertThat(stripHtml("A <i>story</i> (of sorts).<br><br>\n(Source: Crunchyroll)")).isEqualTo("A story (of sorts).")
        assertThat(stripHtml("A story.<br>[Source: MAL Rewrite]<br><br>Notes: two parts.")).isEqualTo("A story.\n\nNotes: two parts.")
        assertThat(stripHtml(null)).isEmpty()
    }
}
