package com.unisplit.data.auth

import com.unisplit.data.balance.BalanceGateway
import com.unisplit.data.balance.SupabaseKtBalanceGateway
import com.unisplit.data.expense.ExpenseGateway
import com.unisplit.data.expense.SupabaseKtExpenseGateway
import com.unisplit.data.household.HouseholdGateway
import com.unisplit.data.household.SupabaseKtHouseholdGateway
import com.unisplit.data.notification.NotificationGateway
import com.unisplit.data.notification.SupabaseKtNotificationGateway
import com.unisplit.data.realtime.SupabaseKtHouseholdRealtimeRepository
import com.unisplit.data.settlement.SettlementGateway
import com.unisplit.data.settlement.SupabaseKtSettlementGateway
import com.unisplit.domain.realtime.HouseholdRealtimeRepository
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.realtime.Realtime

// All features share one client so RPC requests use the current Auth session.
class SupabaseServices(config: SupabaseAuthConfig) {
    private val client = if (config.isConfigured) {
        createSupabaseClient(config.supabaseUrl.trim(), config.supabaseAnonKey.trim()) {
            install(Auth)
            install(Postgrest)
            install(Realtime)
        }
    } else {
        null
    }

    private val url = config.supabaseUrl.trim()
    private val anonKey = config.supabaseAnonKey.trim()

    fun authDataSource(): SupabaseAuthDataSource? = client?.let(::SupabaseKtAuthDataSource)

    fun householdGateway(): HouseholdGateway? = client?.let(::SupabaseKtHouseholdGateway)

    fun expenseGateway(): ExpenseGateway? = client?.let {
        SupabaseKtExpenseGateway(it, url, anonKey)
    }

    fun balanceGateway(): BalanceGateway? = client?.let(::SupabaseKtBalanceGateway)

    fun settlementGateway(): SettlementGateway? = client?.let {
        SupabaseKtSettlementGateway(it, url, anonKey)
    }

    fun notificationGateway(): NotificationGateway? = client?.let(::SupabaseKtNotificationGateway)

    fun realtimeRepository(): HouseholdRealtimeRepository? =
        client?.let(::SupabaseKtHouseholdRealtimeRepository)
}
