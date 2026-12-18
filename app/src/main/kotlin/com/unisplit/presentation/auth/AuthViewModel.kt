package com.unisplit.presentation.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthResult
import com.unisplit.domain.auth.AuthState
import com.unisplit.domain.auth.ObserveAuthStateUseCase
import com.unisplit.domain.auth.RefreshSessionUseCase
import com.unisplit.domain.auth.SignInWithEmailUseCase
import com.unisplit.domain.auth.SignInWithGoogleUseCase
import com.unisplit.domain.auth.SignOutUseCase
import com.unisplit.domain.auth.SignUpWithEmailUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AuthFormMode {
    SIGN_IN,
    SIGN_UP
}

data class AuthUiState(
    val mode: AuthFormMode = AuthFormMode.SIGN_IN,
    val displayName: String = "",
    val email: String = "",
    val password: String = "",
    val passwordConfirmation: String = "",
    val isLoading: Boolean = false,
    val authState: AuthState = AuthState.Loading,
    val error: AuthError? = null,
    val isGoogleSignInConfigured: Boolean = false
)

data class AuthUseCases(
    val observeAuthState: ObserveAuthStateUseCase,
    val signUpWithEmail: SignUpWithEmailUseCase,
    val signInWithEmail: SignInWithEmailUseCase,
    val signInWithGoogle: SignInWithGoogleUseCase,
    val signOut: SignOutUseCase,
    val refreshSession: RefreshSessionUseCase
)

@HiltViewModel
@Suppress("TooManyFunctions")
class AuthViewModel @Inject constructor(
    private val useCases: AuthUseCases,
    @Named(GOOGLE_SIGN_IN_CONFIGURED_QUALIFIER)
    isGoogleSignInConfigured: Boolean
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        AuthUiState(isGoogleSignInConfigured = isGoogleSignInConfigured)
    )
    val state: StateFlow<AuthUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            useCases.observeAuthState().collect { nextAuthState ->
                mutableState.update { current ->
                    current.copy(authState = nextAuthState)
                }
            }
        }
    }

    fun onModeChanged(mode: AuthFormMode) {
        mutableState.update {
            it.copy(mode = mode, passwordConfirmation = "", error = null)
        }
    }

    fun onEmailChanged(email: String) {
        mutableState.update { it.copy(email = email, error = null) }
    }

    fun onDisplayNameChanged(displayName: String) {
        mutableState.update { it.copy(displayName = displayName, error = null) }
    }

    fun onPasswordChanged(password: String) {
        mutableState.update { it.copy(password = password, error = null) }
    }

    fun onPasswordConfirmationChanged(password: String) {
        mutableState.update { it.copy(passwordConfirmation = password, error = null) }
    }

    fun clearError() {
        mutableState.update { it.copy(error = null) }
    }

    fun submitEmailAuth() {
        val snapshot = mutableState.value
        if (snapshot.isLoading) return
        if (snapshot.mode == AuthFormMode.SIGN_UP &&
            snapshot.password != snapshot.passwordConfirmation
        ) {
            mutableState.update { it.copy(error = AuthError.PasswordConfirmationMismatch) }
            return
        }

        mutableState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            when (snapshot.mode) {
                AuthFormMode.SIGN_IN -> handleSignIn(snapshot.email, snapshot.password)
                AuthFormMode.SIGN_UP -> handleSignUp(
                    snapshot.displayName,
                    snapshot.email,
                    snapshot.password
                )
            }
        }
    }

    fun onGoogleIdTokenReceived(idToken: String, rawNonce: String? = null) {
        if (mutableState.value.isLoading) return
        if (!mutableState.value.isGoogleSignInConfigured) {
            mutableState.update { it.copy(error = AuthError.GoogleSignInNotConfigured) }
            return
        }

        mutableState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            when (val result = useCases.signInWithGoogle(idToken, rawNonce)) {
                is AuthResult.Success -> mutableState.update {
                    it.copy(
                        isLoading = false,
                        password = "",
                        error = null,
                        authState = AuthState.Authenticated(result.value)
                    )
                }
                is AuthResult.Failure -> mutableState.update {
                    it.copy(isLoading = false, error = result.error)
                }
            }
        }
    }

    fun refreshSession() {
        if (mutableState.value.isLoading) return

        mutableState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            when (val result = useCases.refreshSession()) {
                is AuthResult.Success -> mutableState.update {
                    it.copy(
                        isLoading = false,
                        error = null,
                        authState = AuthState.Authenticated(result.value)
                    )
                }
                is AuthResult.Failure -> mutableState.update {
                    it.copy(isLoading = false, error = result.error)
                }
            }
        }
    }

    fun signOut() {
        if (mutableState.value.isLoading) return

        mutableState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            when (val result = useCases.signOut()) {
                is AuthResult.Success -> mutableState.update {
                    it.copy(
                        mode = AuthFormMode.SIGN_IN,
                        displayName = "",
                        email = "",
                        password = "",
                        passwordConfirmation = "",
                        isLoading = false,
                        error = null,
                        authState = AuthState.Unauthenticated
                    )
                }
                is AuthResult.Failure -> mutableState.update {
                    it.copy(isLoading = false, error = result.error)
                }
            }
        }
    }

    private suspend fun handleSignIn(email: String, password: String) {
        when (val result = useCases.signInWithEmail(email, password)) {
            is AuthResult.Success -> mutableState.update {
                it.copy(
                    isLoading = false,
                    password = "",
                    error = null,
                    authState = AuthState.Authenticated(result.value)
                )
            }
            is AuthResult.Failure -> mutableState.update {
                it.copy(isLoading = false, error = result.error)
            }
        }
    }

    private suspend fun handleSignUp(displayName: String, email: String, password: String) {
        when (val result = useCases.signUpWithEmail(displayName, email, password)) {
            is AuthResult.Success -> mutableState.update {
                it.copy(
                    isLoading = false,
                    password = "",
                    passwordConfirmation = "",
                    displayName = "",
                    error = null,
                    authState = result.value
                )
            }
            is AuthResult.Failure -> mutableState.update {
                it.copy(isLoading = false, error = result.error)
            }
        }
    }

    companion object {
        const val GOOGLE_SIGN_IN_CONFIGURED_QUALIFIER = "googleSignInConfigured"
    }
}
