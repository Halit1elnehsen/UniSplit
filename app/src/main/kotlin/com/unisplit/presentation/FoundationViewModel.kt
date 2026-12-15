package com.unisplit.presentation

import androidx.lifecycle.ViewModel
import com.unisplit.domain.app.AppInfoRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class FoundationUiState(val appName: String)

@HiltViewModel
class FoundationViewModel @Inject constructor(
    appInfoRepository: AppInfoRepository
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        FoundationUiState(appName = appInfoRepository.getAppInfo().name)
    )
    val state: StateFlow<FoundationUiState> = mutableState.asStateFlow()
}
