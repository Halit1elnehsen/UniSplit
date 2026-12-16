package com.unisplit.di

import com.unisplit.data.auth.SupabaseServices
import com.unisplit.data.expense.RemoteExpenseRepository
import com.unisplit.data.expense.UnconfiguredExpenseRepository
import com.unisplit.domain.expense.ExpenseRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ExpenseModule {
    @Provides
    @Singleton
    fun provideExpenseRepository(services: SupabaseServices): ExpenseRepository =
        services.expenseGateway()?.let(::RemoteExpenseRepository)
            ?: UnconfiguredExpenseRepository()
}
