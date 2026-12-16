package com.unisplit.di

import com.unisplit.data.auth.SupabaseServices
import com.unisplit.data.household.RemoteHouseholdRepository
import com.unisplit.data.household.SecureInvitationTokens
import com.unisplit.data.household.UnconfiguredHouseholdRepository
import com.unisplit.domain.household.HouseholdRepository
import com.unisplit.domain.household.InvitationTokenGenerator
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object HouseholdModule {
    @Provides
    @Singleton
    fun provideHouseholdRepository(services: SupabaseServices): HouseholdRepository =
        services.householdGateway()?.let(::RemoteHouseholdRepository)
            ?: UnconfiguredHouseholdRepository()

    @Provides
    fun provideInvitationTokens(): InvitationTokenGenerator = SecureInvitationTokens()
}
