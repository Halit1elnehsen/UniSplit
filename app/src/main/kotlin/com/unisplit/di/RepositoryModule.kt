package com.unisplit.di

import com.unisplit.data.StaticAppInfoRepository
import com.unisplit.domain.app.AppInfoRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object RepositoryModule {
    @Provides
    fun provideAppInfoRepository(): AppInfoRepository = StaticAppInfoRepository()
}
