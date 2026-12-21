package com.unisplit.di

import com.unisplit.data.auth.SupabaseServices
import com.unisplit.data.household.RemoteHouseholdRepository
import com.unisplit.data.household.SecureInvitationTokens
import com.unisplit.data.household.UnconfiguredHouseholdRepository
import com.unisplit.data.notification.RemoteNotificationRepository
import com.unisplit.data.notification.UnconfiguredNotificationRepository
import com.unisplit.data.realtime.UnconfiguredHouseholdRealtimeRepository
import com.unisplit.domain.household.HouseholdRepository
import com.unisplit.domain.household.InvitationTokenGenerator
import com.unisplit.domain.notification.NotificationRepository
import com.unisplit.domain.realtime.HouseholdRealtimeRepository
import com.unisplit.presentation.notifications.NotificationSessionStore
import com.unisplit.presentation.notifications.SharedPrefsNotificationSessionStore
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

    @Provides
    @Singleton
    fun provideHouseholdRealtimeRepository(
        services: SupabaseServices
    ): HouseholdRealtimeRepository =
        services.realtimeRepository() ?: UnconfiguredHouseholdRealtimeRepository()

    @Provides
    @Singleton
    fun provideNotificationRepository(services: SupabaseServices): NotificationRepository =
        services.notificationGateway()?.let(::RemoteNotificationRepository)
            ?: UnconfiguredNotificationRepository()

    @Provides
    @Singleton
    fun provideNotificationSessionStore(
        impl: SharedPrefsNotificationSessionStore
    ): NotificationSessionStore = impl
}
