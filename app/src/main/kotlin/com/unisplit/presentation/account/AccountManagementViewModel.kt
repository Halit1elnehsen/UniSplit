package com.unisplit.presentation.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthResult
import com.unisplit.domain.auth.DeleteAccountUseCase
import com.unisplit.domain.auth.RequestEmailChangeUseCase
import com.unisplit.domain.auth.UpdateDisplayNameUseCase
import com.unisplit.domain.auth.VerifyEmailChangeOtpUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AccountFeedback {
    DISPLAY_NAME_UPDATED,
    EMAIL_UPDATED
}

data class AccountManagementUiState(
    val displayNameOverride: String? = null,
    val emailOverride: String? = null,
    val isUpdatingDisplayName: Boolean = false,
    val displayNameError: AuthError? = null,
    val isEmailChangeInFlight: Boolean = false,
    val pendingEmailChange: String? = null,
    val emailChangeError: AuthError? = null,
    val isDeletingAccount: Boolean = false,
    val deleteAccountError: AuthError? = null,
    val feedback: AccountFeedback? = null
)

data class AccountManagementUseCases(
    val updateDisplayName: UpdateDisplayNameUseCase,
    val requestEmailChange: RequestEmailChangeUseCase,
    val verifyEmailChangeOtp: VerifyEmailChangeOtpUseCase,
    val deleteAccount: DeleteAccountUseCase
)

data class ProfileAccountActions(
    val onUpdateDisplayName: (String, () -> Unit) -> Unit = { _, _ -> },
    val onRequestEmailChange: (String) -> Unit = {},
    val onVerifyEmailChangeOtp: (String, () -> Unit) -> Unit = { _, _ -> },
    val onCancelEmailChange: () -> Unit = {},
    val onDeleteAccount: () -> Unit = {},
    val onClearErrors: () -> Unit = {},
    val onFeedbackShown: () -> Unit = {}
)

@HiltViewModel
@Suppress("TooManyFunctions")
class AccountManagementViewModel @Inject constructor(
    private val useCases: AccountManagementUseCases
) : ViewModel() {
    private val mutableState = MutableStateFlow(AccountManagementUiState())
    val state: StateFlow<AccountManagementUiState> = mutableState.asStateFlow()

    private var deleteIdempotencyKey: String? = null
    private var activeUserId: String? = null

    fun syncUser(userId: String) {
        if (activeUserId != userId) {
            activeUserId = userId
            deleteIdempotencyKey = null
            mutableState.value = AccountManagementUiState()
        }
    }

    fun clear() {
        activeUserId = null
        deleteIdempotencyKey = null
        mutableState.value = AccountManagementUiState()
    }

    fun clearErrors() {
        mutableState.update {
            it.copy(
                displayNameError = null,
                emailChangeError = null,
                deleteAccountError = null
            )
        }
    }

    fun consumeFeedback() {
        mutableState.update { it.copy(feedback = null) }
    }

    fun updateDisplayName(rawName: String, onSuccess: () -> Unit = {}) {
        if (mutableState.value.isUpdatingDisplayName) return
        mutableState.update {
            it.copy(isUpdatingDisplayName = true, displayNameError = null, feedback = null)
        }
        viewModelScope.launch {
            try {
                when (val result = useCases.updateDisplayName(rawName)) {
                    is AuthResult.Success -> {
                        mutableState.update {
                            it.copy(
                                isUpdatingDisplayName = false,
                                displayNameOverride = result.value,
                                displayNameError = null,
                                feedback = AccountFeedback.DISPLAY_NAME_UPDATED
                            )
                        }
                        onSuccess()
                    }
                    is AuthResult.Failure -> {
                        mutableState.update {
                            it.copy(
                                isUpdatingDisplayName = false,
                                displayNameError = result.error
                            )
                        }
                    }
                }
            } finally {
                mutableState.update { current ->
                    if (current.isUpdatingDisplayName) {
                        current.copy(isUpdatingDisplayName = false)
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun requestEmailChange(newEmail: String, currentEmail: String, isGoogleOnlyAccount: Boolean) {
        if (mutableState.value.isEmailChangeInFlight) return
        mutableState.update {
            it.copy(isEmailChangeInFlight = true, emailChangeError = null, feedback = null)
        }
        viewModelScope.launch {
            try {
                when (
                    val result = useCases.requestEmailChange(
                        newEmail = newEmail,
                        currentEmail = currentEmail,
                        isGoogleOnlyAccount = isGoogleOnlyAccount
                    )
                ) {
                    is AuthResult.Success -> {
                        mutableState.update {
                            it.copy(
                                isEmailChangeInFlight = false,
                                pendingEmailChange = result.value,
                                emailChangeError = null
                            )
                        }
                    }
                    is AuthResult.Failure -> {
                        mutableState.update {
                            it.copy(
                                isEmailChangeInFlight = false,
                                emailChangeError = result.error
                            )
                        }
                    }
                }
            } finally {
                mutableState.update { current ->
                    if (current.isEmailChangeInFlight) {
                        current.copy(isEmailChangeInFlight = false)
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun verifyEmailChangeOtp(rawCode: String, onSuccess: () -> Unit = {}) {
        val pendingEmail = mutableState.value.pendingEmailChange ?: return
        if (mutableState.value.isEmailChangeInFlight) return
        mutableState.update { it.copy(isEmailChangeInFlight = true, emailChangeError = null) }
        viewModelScope.launch {
            try {
                when (val result = useCases.verifyEmailChangeOtp(pendingEmail, rawCode)) {
                    is AuthResult.Success -> {
                        mutableState.update {
                            it.copy(
                                isEmailChangeInFlight = false,
                                pendingEmailChange = null,
                                emailOverride = result.value.user.email.ifBlank { pendingEmail },
                                emailChangeError = null,
                                feedback = AccountFeedback.EMAIL_UPDATED
                            )
                        }
                        onSuccess()
                    }
                    is AuthResult.Failure -> {
                        mutableState.update {
                            it.copy(
                                isEmailChangeInFlight = false,
                                emailChangeError = result.error
                            )
                        }
                    }
                }
            } finally {
                mutableState.update { current ->
                    if (current.isEmailChangeInFlight) {
                        current.copy(isEmailChangeInFlight = false)
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun cancelPendingEmailChange() {
        mutableState.update {
            it.copy(
                pendingEmailChange = null,
                emailChangeError = null,
                isEmailChangeInFlight = false
            )
        }
    }

    fun deleteAccount(onDeleted: () -> Unit) {
        if (mutableState.value.isDeletingAccount) return
        val key = deleteIdempotencyKey ?: "del-${UUID.randomUUID()}".also {
            deleteIdempotencyKey = it
        }
        mutableState.update { it.copy(isDeletingAccount = true, deleteAccountError = null) }
        viewModelScope.launch {
            try {
                when (val result = useCases.deleteAccount(key)) {
                    is AuthResult.Success -> {
                        deleteIdempotencyKey = null
                        mutableState.update {
                            it.copy(isDeletingAccount = false, deleteAccountError = null)
                        }
                        onDeleted()
                    }
                    is AuthResult.Failure -> {
                        if (result.error != AuthError.NetworkUnavailable) {
                            deleteIdempotencyKey = null
                        }
                        mutableState.update {
                            it.copy(
                                isDeletingAccount = false,
                                deleteAccountError = result.error
                            )
                        }
                    }
                }
            } finally {
                mutableState.update { current ->
                    if (current.isDeletingAccount) {
                        current.copy(isDeletingAccount = false)
                    } else {
                        current
                    }
                }
            }
        }
    }
}
