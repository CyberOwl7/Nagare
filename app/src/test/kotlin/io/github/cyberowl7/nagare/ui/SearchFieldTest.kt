package io.github.cyberowl7.nagare.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.cyberowl7.nagare.ui.components.SearchField
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SearchFieldTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `it can be typed in as soon as it opens`() {
        compose.setContent { SearchField("", {}, focusWhenOpened = true) }
        compose.onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test
    fun `it leaves the keyboard alone when it opens with a search in it`() {
        var query by mutableStateOf("frieren")
        compose.setContent { SearchField(query, { query = it }, focusWhenOpened = true) }
        compose.onNode(hasSetTextAction()).assertIsNotFocused()
    }
}
