package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AppVersionTest {
    @Test
    fun `a higher number in any place is newer`() {
        assertThat(AppVersion.isNewer("v0.7.20", "0.7.19")).isTrue()
        assertThat(AppVersion.isNewer("0.8.0", "0.7.19")).isTrue()
        assertThat(AppVersion.isNewer("1.0", "0.99.99")).isTrue()
        assertThat(AppVersion.isNewer("0.7.10", "0.7.9")).isTrue()
    }

    @Test
    fun `the same or an older release isn't newer`() {
        assertThat(AppVersion.isNewer("v0.7.19", "0.7.19")).isFalse()
        assertThat(AppVersion.isNewer("0.7.18", "0.7.19")).isFalse()
        assertThat(AppVersion.isNewer("0.7", "0.7.0")).isFalse()
    }

    @Test
    fun `a pre-release comes before its release`() {
        assertThat(AppVersion.isNewer("1.0.0", "1.0.0-beta2")).isTrue()
        assertThat(AppVersion.isNewer("1.0.0-beta2", "1.0.0")).isFalse()
    }

    @Test
    fun `what isn't a version is never newer`() {
        assertThat(AppVersion.isNewer("nightly", "0.7.19")).isFalse()
        assertThat(AppVersion.isNewer("0.8.0", "dev")).isFalse()
        assertThat(AppVersion.parse("")).isNull()
    }
}
