package io.github.cyberowl7.nagare.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.cyberowl7.nagare.BuildConfig
import javax.inject.Named

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Named("buildAniListClientId")
    fun buildAniListClientId(): String = BuildConfig.ANILIST_CLIENT_ID
}
