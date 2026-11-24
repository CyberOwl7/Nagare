package io.github.cyberowl7.nagare.di

import dagger.Module
import dagger.Provides
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import io.github.cyberowl7.nagare.core.data.di.NetworkModule
import okhttp3.OkHttpClient
import javax.inject.Singleton

/**
 * App tests never touch the network: AniList and ani.zip answer from [FakeApis], every other request fails as it
 * would offline. Tests then behave the same on every machine, and never download real artwork (decoding it under
 * Robolectric's native graphics aborts the test JVM: "Using JNIEnv in the wrong thread" in ImageDecoder).
 */
@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [NetworkModule::class])
object FakeNetworkModule {
    @Provides @Singleton
    fun okHttp(): OkHttpClient = OkHttpClient.Builder().addInterceptor(FakeApis.interceptor).build()
}
