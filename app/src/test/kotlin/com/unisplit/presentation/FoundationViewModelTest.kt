package com.unisplit.presentation

import com.unisplit.domain.app.AppInfo
import com.unisplit.domain.app.AppInfoRepository
import org.junit.Assert.assertEquals
import org.junit.Test

class FoundationViewModelTest {
    @Test
    fun exposesRepositoryInfoAsState() {
        val repository = object : AppInfoRepository {
            override fun getAppInfo(): AppInfo = AppInfo("Test")
        }
        assertEquals(FoundationUiState("Test"), FoundationViewModel(repository).state.value)
    }
}
