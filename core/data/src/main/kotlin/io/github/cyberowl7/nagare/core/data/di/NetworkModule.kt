package io.github.cyberowl7.nagare.core.data.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.cyberowl7.nagare.core.data.net.RequestPacer
import io.github.cyberowl7.nagare.core.net.UserAgentInterceptor
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

/** The HTTP client every network client uses. In its own module so tests can replace it with an offline one. */
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides @Singleton
    fun okHttp(@ApplicationContext context: Context, pacer: RequestPacer): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(UserAgentInterceptor)
        .addInterceptor(pacer)
        .cache(Cache(File(context.cacheDir, "http"), 50L shl 20))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
}
