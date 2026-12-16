package com.unisplit.di

import com.unisplit.data.auth.SupabaseServices
import com.unisplit.data.settlement.RemoteSettlementRepository
import com.unisplit.data.settlement.UnconfiguredSettlementRepository
import com.unisplit.domain.settlement.SettlementRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SettlementModule {
    @Provides
    @Singleton
    fun provideSettlementRepository(services: SupabaseServices): SettlementRepository =
        services.settlementGateway()?.let(::RemoteSettlementRepository)
            ?: UnconfiguredSettlementRepository()
}
