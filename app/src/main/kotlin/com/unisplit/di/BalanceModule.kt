package com.unisplit.di

import com.unisplit.data.auth.SupabaseServices
import com.unisplit.data.balance.RemoteHouseholdBalanceRepository
import com.unisplit.data.balance.UnconfiguredHouseholdBalanceRepository
import com.unisplit.domain.balance.HouseholdBalanceRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object BalanceModule {
    @Provides
    @Singleton
    fun provideBalanceRepository(services: SupabaseServices): HouseholdBalanceRepository =
        services.balanceGateway()?.let(::RemoteHouseholdBalanceRepository)
            ?: UnconfiguredHouseholdBalanceRepository()
}
