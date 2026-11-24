package io.github.cyberowl7.nagare.di

import dagger.Module
import dagger.Provides
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import io.github.cyberowl7.nagare.core.data.di.NetworkModule
import okhttp3.OkHttpClient
import java.io.IOException
import javax.inject.Singleton

/**
 * App tests run offline: every request fails as it would without a connection. Tests then behave the same on every
 * machine, and never download real artwork (decoding it under Robolectric's native graphics aborts the test JVM:
 * "Using JNIEnv in the wrong thread" in ImageDecoder).
 */
@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [NetworkModule::class])
object OfflineNetworkModule {
    @Provides @Singleton
    fun okHttp(): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain -> throw IOException("No network in tests: ${chain.request().url}") }
        .build()
}
