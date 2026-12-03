package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

class AttemptTest {
    @Test
    fun `success and failure become a Result`() {
        assertThat(attempt { 42 }.getOrNull()).isEqualTo(42)
        assertThat(attempt { throw IOException("offline") }.exceptionOrNull()).isInstanceOf(IOException::class.java)
    }

    @Test
    fun `cancellation is rethrown, not swallowed`() {
        assertThrows(CancellationException::class.java) { attempt { throw CancellationException("stop") } }
    }
}
