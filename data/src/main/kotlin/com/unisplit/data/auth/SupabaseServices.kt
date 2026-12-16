package com.unisplit.data.auth

import com.unisplit.data.balance.BalanceGateway
import com.unisplit.data.balance.SupabaseKtBalanceGateway
import com.unisplit.data.expense.ExpenseGateway
import com.unisplit.data.expense.SupabaseKtExpenseGateway
import com.unisplit.data.household.HouseholdGateway
import com.unisplit.data.household.SupabaseKtHouseholdGateway
import com.unisplit.data.settlement.SettlementGateway
import com.unisplit.data.settlement.SupabaseKtSettlementGateway
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest

// All features share one client so RPC requests use the current Auth session.
class SupabaseServices(config: SupabaseAuthConfig) {
    private val client = if (config.isConfigured) {
        createSupabaseClient(config.supabaseUrl.trim(), config.supabaseAnonKey.trim()) {
            install(Auth)
            install(Postgrest)
        }
    } else {
        null
    }

    fun authDataSource(): SupabaseAuthDataSource? = client?.let(::SupabaseKtAuthDataSource)

    fun householdGateway(): HouseholdGateway? = client?.let(::SupabaseKtHouseholdGateway)

    fun expenseGateway(): ExpenseGateway? = client?.let(::SupabaseKtExpenseGateway)

    fun balanceGateway(): BalanceGateway? = client?.let(::SupabaseKtBalanceGateway)

    fun settlementGateway(): SettlementGateway? = client?.let(::SupabaseKtSettlementGateway)
}
