package io.github.cyberowl7.nagare.di

import android.content.Context
import androidx.work.WorkManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.cyberowl7.nagare.BuildConfig
import io.github.cyberowl7.nagare.notify.ReleaseScheduler
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Named("buildAniListClientId")
    fun buildAniListClientId(): String = BuildConfig.ANILIST_CLIENT_ID

    @Provides @Singleton
    fun releaseScheduler(@ApplicationContext context: Context) = ReleaseScheduler { WorkManager.getInstance(context) }
}
