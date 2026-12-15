package com.unisplit.presentation

import app.cash.turbine.test
import com.unisplit.domain.app.AppInfo
import com.unisplit.domain.app.AppInfoRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FoundationStateFlowTest {
    @Test
    fun emitsInitialRepositoryState() = runTest {
        val repository = object : AppInfoRepository {
            override fun getAppInfo(): AppInfo = AppInfo("Test")
        }
        FoundationViewModel(repository).state.test {
            assertEquals(FoundationUiState("Test"), awaitItem())
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
    }
}
