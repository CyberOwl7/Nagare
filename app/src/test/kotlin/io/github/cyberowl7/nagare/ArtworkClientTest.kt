package io.github.cyberowl7.nagare

import com.google.common.truth.Truth.assertThat
import okhttp3.Cache
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.junit.Test
import kotlin.io.path.createTempDirectory

class ArtworkClientTest {
    @Test
    fun `artwork is paced like the app's requests but kept out of its HTTP cache, with its own download limit`() {
        val pacer = Interceptor { it.proceed(it.request()) }
        val dir = createTempDirectory("http").toFile()
        try {
            val app = OkHttpClient.Builder().addInterceptor(pacer).cache(Cache(dir, 1L shl 20)).build()
            val dispatcher = Dispatcher()
            val artwork = NagareApp.artworkClient(app, dispatcher)
            assertThat(artwork.cache).isNull()
            assertThat(artwork.interceptors).contains(pacer)
            assertThat(artwork.dispatcher).isSameInstanceAs(dispatcher)
            assertThat(artwork.connectionPool).isSameInstanceAs(app.connectionPool)

            NagareApp.limitArtwork(dispatcher, 2)
            assertThat(dispatcher.maxRequests to dispatcher.maxRequestsPerHost).isEqualTo(2 to 2)
            NagareApp.limitArtwork(dispatcher, 99)
            assertThat(dispatcher.maxRequests to dispatcher.maxRequestsPerHost).isEqualTo(16 to 16)
        } finally {
            dir.deleteRecursively()
        }
    }
}
