package com.unisplit.presentation.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthResult
import com.unisplit.domain.auth.AuthState
import com.unisplit.domain.auth.CompletePasswordResetUseCase
import com.unisplit.domain.auth.ObserveAuthStateUseCase
import com.unisplit.domain.auth.RefreshSessionUseCase
import com.unisplit.domain.auth.RequestPasswordResetUseCase
import com.unisplit.domain.auth.ResendSignupEmailOtpUseCase
import com.unisplit.domain.auth.SignInWithEmailUseCase
import com.unisplit.domain.auth.SignInWithGoogleUseCase
import com.unisplit.domain.auth.SignOutUseCase
import com.unisplit.domain.auth.SignUpWithEmailUseCase
import com.unisplit.domain.auth.VerifyEmailOtpUseCase
import com.unisplit.domain.auth.VerifyPasswordResetOtpUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AuthFormMode {
    SIGN_IN,
    SIGN_UP
}

enum class PasswordResetStep {
    NONE,
    ENTER_EMAIL,
    VERIFY_OTP,
    NEW_PASSWORD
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
    val verificationCode: String = "",
    val resendCooldownSeconds: Int = 0,
    val isResendingVerification: Boolean = false,
    val resendConfirmationVisible: Boolean = false,
    val verificationErrorSequence: Int = 0,
    val verificationSuccess: Boolean = false,
    val failedPasswordLength: Int = 0,
    val passwordSuccess: Boolean = false,
    val isGoogleSignInConfigured: Boolean = false,
    val passwordResetStep: PasswordResetStep = PasswordResetStep.NONE,
    val passwordResetEmail: String = "",
    val passwordResetCode: String = "",
    val newPassword: String = "",
    val newPasswordConfirmation: String = "",
    val passwordResetSuccessNotice: Boolean = false
)

data class AuthUseCases(
    val observeAuthState: ObserveAuthStateUseCase,
    val signUpWithEmail: SignUpWithEmailUseCase,
    val signInWithEmail: SignInWithEmailUseCase,
    val signInWithGoogle: SignInWithGoogleUseCase,
    val signOut: SignOutUseCase,
    val refreshSession: RefreshSessionUseCase,
    val verifyEmailOtp: VerifyEmailOtpUseCase,
    val resendSignupEmailOtp: ResendSignupEmailOtpUseCase,
    val requestPasswordReset: RequestPasswordResetUseCase,
    val verifyPasswordResetOtp: VerifyPasswordResetOtpUseCase,
    val completePasswordReset: CompletePasswordResetUseCase
)

@HiltViewModel
@Suppress("TooManyFunctions", "LargeClass")
class AuthViewModel @Inject constructor(
    private val useCases: AuthUseCases,
    @Named(GOOGLE_SIGN_IN_CONFIGURED_QUALIFIER)
    isGoogleSignInConfigured: Boolean,
    private val recoverySessionStore: PasswordRecoverySessionStore =
        InMemoryPasswordRecoverySessionStore()
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        AuthUiState(isGoogleSignInConfigured = isGoogleSignInConfigured)
    )
    val state: StateFlow<AuthUiState> = mutableState.asStateFlow()
    private var resendCountdownJob: Job? = null
    private var resendRequestJob: Job? = null
    private var verificationStateGeneration = 0L
    private var verificationInFlight = false
    private var signInInFlight = false
    private var signOutInFlight = false
    private var passwordRecoveryInFlight = recoverySessionStore.isRecoveryPending()
    private var recoverySessionActive = recoverySessionStore.isRecoveryPending()
    private var recoveryRevocationInFlight = false
    private var activeAuthJob: Job? = null
    private var authOperationGeneration = 0L
    private var activeGoogleSignInRequestId: Long? = null
    private var nextGoogleSignInRequestId = 0L

    init {
        viewModelScope.launch {
            useCases.observeAuthState().collect { nextAuthState ->
                val recoveryBlocked =
                    passwordRecoveryInFlight || recoverySessionStore.isRecoveryPending()
                if (recoveryBlocked) {
                    handleRecoveryGuardedAuthEmission(nextAuthState)
                    return@collect
                }
                val authTransitionInFlight = verificationInFlight || signInInFlight
                if (!(authTransitionInFlight && nextAuthState is AuthState.Authenticated)) {
                    val previousAuthState = mutableState.value.authState
                    val isDifferentUser = previousAuthState !is AuthState.Authenticated ||
                        (
                            nextAuthState is AuthState.Authenticated &&
                                previousAuthState.session.user.id != nextAuthState.session.user.id
                            )
                    if (signOutInFlight && nextAuthState is AuthState.Authenticated &&
                        isDifferentUser
                    ) {
                        authOperationGeneration++
                    }
                    mutableState.update { current ->
                        current.copy(
                            authState = nextAuthState,
                            isLoading = if (nextAuthState is AuthState.Authenticated &&
                                !signOutInFlight &&
                                activeGoogleSignInRequestId == null
                            ) {
                                false
                            } else {
                                current.isLoading
                            }
                        )
                    }
                }
            }
        }
    }

    fun onModeChanged(mode: AuthFormMode) {
        mutableState.update {
            it.copy(mode = mode, passwordConfirmation = "", error = null, failedPasswordLength = 0)
        }
    }

    fun onEmailChanged(email: String) {
        mutableState.update { it.copy(email = email, error = null, failedPasswordLength = 0) }
    }

    fun onDisplayNameChanged(displayName: String) {
        mutableState.update { it.copy(displayName = displayName, error = null) }
    }

    fun onPasswordChanged(password: String) {
        mutableState.update {
            it.copy(
                password = password,
                error = null,
                failedPasswordLength = 0,
                passwordSuccess = false
            )
        }
    }

    fun onPasswordErrorAnimationComplete() {
        mutableState.update { it.copy(failedPasswordLength = 0) }
    }

    fun onPasswordConfirmationChanged(password: String) {
        mutableState.update { it.copy(passwordConfirmation = password, error = null) }
    }

    fun onVerificationCodeChanged(code: String) {
        val digits = code.filter { it in '0'..'9' }.take(EMAIL_OTP_LENGTH)
        mutableState.update {
            it.copy(verificationCode = digits, error = null, verificationSuccess = false)
        }
    }

    fun onReturnToSignIn() {
        if (mutableState.value.isLoading) return
        activeGoogleSignInRequestId = null
        clearVerificationState()
        mutableState.update {
            it.copy(
                mode = AuthFormMode.SIGN_IN,
                password = "",
                passwordConfirmation = "",
                verificationCode = "",
                resendCooldownSeconds = 0,
                isResendingVerification = false,
                resendConfirmationVisible = false,
                verificationErrorSequence = 0,
                verificationSuccess = false,
                error = null,
                authState = AuthState.Unauthenticated
            )
        }
    }

    @Suppress("ReturnCount")
    fun verifyEmailOtp() {
        val snapshot = mutableState.value
        val waiting = snapshot.authState as? AuthState.AwaitingEmailVerification ?: return
        if (snapshot.isLoading) return
        if (snapshot.verificationCode.length != EMAIL_OTP_LENGTH) {
            mutableState.update {
                it.copy(
                    error = AuthError.InvalidVerificationCode,
                    verificationErrorSequence = it.verificationErrorSequence + 1,
                    verificationSuccess = false
                )
            }
            return
        }
        verificationInFlight = true
        mutableState.update { it.copy(isLoading = true, error = null, verificationSuccess = false) }
        viewModelScope.launch {
            try {
                completeEmailOtpVerification(waiting.email, snapshot.verificationCode)
            } finally {
                verificationInFlight = false
                mutableState.update { current ->
                    if (current.isLoading) {
                        current.copy(isLoading = false, verificationSuccess = false)
                    } else {
                        current
                    }
                }
            }
        }
    }

    private suspend fun completeEmailOtpVerification(email: String, token: String) {
        when (val result = useCases.verifyEmailOtp(email, token)) {
            is AuthResult.Success -> {
                mutableState.update {
                    it.copy(verificationCode = "", error = null, verificationSuccess = true)
                }
                delay(VERIFICATION_SUCCESS_ANIMATION_MS)
                mutableState.update {
                    it.copy(
                        isLoading = false,
                        verificationSuccess = false,
                        authState = AuthState.Authenticated(result.value)
                    )
                }
            }
            is AuthResult.Failure -> {
                mutableState.update {
                    it.copy(
                        isLoading = false,
                        error = result.error,
                        verificationErrorSequence = if (
                            result.error == AuthError.InvalidVerificationCode
                        ) {
                            it.verificationErrorSequence + 1
                        } else {
                            it.verificationErrorSequence
                        }
                    )
                }
            }
        }
    }

    fun resendVerificationEmail() {
        val snapshot = mutableState.value
        val waiting = snapshot.authState as? AuthState.AwaitingEmailVerification ?: return
        if (snapshot.isLoading || snapshot.isResendingVerification ||
            snapshot.resendCooldownSeconds > 0
        ) {
            return
        }
        mutableState.update {
            it.copy(isResendingVerification = true, error = null, resendConfirmationVisible = false)
        }
        val requestGeneration = verificationStateGeneration
        resendRequestJob = viewModelScope.launch {
            when (val result = useCases.resendSignupEmailOtp(waiting.email)) {
                is AuthResult.Success -> {
                    if (requestGeneration != verificationStateGeneration) return@launch
                    mutableState.update {
                        it.copy(
                            verificationCode = "",
                            isResendingVerification = false,
                            resendConfirmationVisible = true
                        )
                    }
                    startResendCountdown()
                }
                is AuthResult.Failure -> {
                    if (requestGeneration != verificationStateGeneration) return@launch
                    mutableState.update {
                        it.copy(isResendingVerification = false, error = result.error)
                    }
                }
            }
        }
    }

    private fun clearVerificationState() {
        verificationStateGeneration++
        resendCountdownJob?.cancel()
        resendCountdownJob = null
        resendRequestJob?.cancel()
        resendRequestJob = null
        verificationInFlight = false
        mutableState.update {
            it.copy(
                verificationCode = "",
                resendCooldownSeconds = 0,
                isResendingVerification = false,
                resendConfirmationVisible = false,
                verificationErrorSequence = 0,
                verificationSuccess = false
            )
        }
    }

    private fun startResendCountdown() {
        resendCountdownJob?.cancel()
        mutableState.update { it.copy(resendCooldownSeconds = RESEND_COOLDOWN_SECONDS) }
        resendCountdownJob = viewModelScope.launch {
            while (mutableState.value.resendCooldownSeconds > 0) {
                delay(ONE_SECOND_MS)
                mutableState.update {
                    it.copy(resendCooldownSeconds = (it.resendCooldownSeconds - 1).coerceAtLeast(0))
                }
            }
        }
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

        if (snapshot.mode == AuthFormMode.SIGN_IN) signInInFlight = true
        authOperationGeneration++
        mutableState.update {
            it.copy(
                isLoading = true,
                error = null,
                failedPasswordLength = 0,
                passwordSuccess = false
            )
        }
        activeAuthJob = viewModelScope.launch {
            try {
                when (snapshot.mode) {
                    AuthFormMode.SIGN_IN -> handleSignIn(snapshot.email, snapshot.password)
                    AuthFormMode.SIGN_UP -> handleSignUp(
                        snapshot.displayName,
                        snapshot.email,
                        snapshot.password
                    )
                }
            } finally {
                if (snapshot.mode == AuthFormMode.SIGN_IN) signInInFlight = false
                mutableState.update { current ->
                    if (current.isLoading) {
                        current.copy(isLoading = false, passwordSuccess = false)
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun beginGoogleSignIn(): Long? = when {
        mutableState.value.isLoading || signOutInFlight || activeGoogleSignInRequestId != null ->
            null
        !mutableState.value.isGoogleSignInConfigured -> {
            mutableState.update { it.copy(error = AuthError.GoogleSignInNotConfigured) }
            null
        }
        else -> {
            authOperationGeneration++
            val requestId = ++nextGoogleSignInRequestId
            activeGoogleSignInRequestId = requestId
            mutableState.update { it.copy(isLoading = true, error = null) }
            requestId
        }
    }

    fun onGoogleCredentialResult(requestId: Long, result: GoogleCredentialResult) {
        if (activeGoogleSignInRequestId == null || activeGoogleSignInRequestId != requestId) {
            return
        }
        activeGoogleSignInRequestId = null
        when (result) {
            is GoogleCredentialResult.Success -> completeGoogleSignIn(
                result.idToken,
                result.rawNonce
            )
            GoogleCredentialResult.Cancelled -> mutableState.update {
                it.copy(isLoading = false, error = AuthError.GoogleSignInCancelled)
            }
            GoogleCredentialResult.NotConfigured -> mutableState.update {
                it.copy(isLoading = false, error = AuthError.GoogleSignInNotConfigured)
            }
            GoogleCredentialResult.NetworkError -> mutableState.update {
                it.copy(isLoading = false, error = AuthError.NetworkUnavailable)
            }
            GoogleCredentialResult.Failed -> mutableState.update {
                it.copy(isLoading = false, error = AuthError.Unknown)
            }
        }
    }

    private fun completeGoogleSignIn(idToken: String, rawNonce: String) {
        val nonce = rawNonce.trim()
        if (nonce.isEmpty()) {
            mutableState.update {
                it.copy(isLoading = false, error = AuthError.InvalidCredentials)
            }
            return
        }
        val opGeneration = authOperationGeneration
        activeAuthJob = viewModelScope.launch {
            try {
                when (val authResult = useCases.signInWithGoogle(idToken, nonce)) {
                    is AuthResult.Success -> if (opGeneration == authOperationGeneration) {
                        mutableState.update {
                            it.copy(
                                isLoading = false,
                                password = "",
                                error = null,
                                authState = AuthState.Authenticated(authResult.value)
                            )
                        }
                    }
                    is AuthResult.Failure -> if (opGeneration == authOperationGeneration) {
                        mutableState.update {
                            it.copy(isLoading = false, error = authResult.error)
                        }
                    }
                }
            } finally {
                if (opGeneration == authOperationGeneration ||
                    (!signOutInFlight && activeGoogleSignInRequestId == null)
                ) {
                    mutableState.update { current ->
                        if (current.isLoading) current.copy(isLoading = false) else current
                    }
                }
            }
        }
    }

    fun onGoogleIdTokenReceived(idToken: String, rawNonce: String? = null) {
        val requestId = beginGoogleSignIn() ?: return
        val nonce = rawNonce?.trim().orEmpty()
        if (nonce.isEmpty()) {
            activeGoogleSignInRequestId = null
            mutableState.update {
                it.copy(isLoading = false, error = AuthError.InvalidCredentials)
            }
            return
        }
        onGoogleCredentialResult(
            requestId,
            GoogleCredentialResult.Success(idToken = idToken, rawNonce = nonce)
        )
    }

    fun refreshSession() {
        if (mutableState.value.isLoading || signOutInFlight) return

        val opGeneration = ++authOperationGeneration
        mutableState.update { it.copy(isLoading = true, error = null) }
        activeAuthJob = viewModelScope.launch {
            try {
                when (val result = useCases.refreshSession()) {
                    is AuthResult.Success -> if (opGeneration == authOperationGeneration) {
                        mutableState.update {
                            it.copy(
                                isLoading = false,
                                error = null,
                                authState = AuthState.Authenticated(result.value)
                            )
                        }
                    }
                    is AuthResult.Failure -> if (opGeneration == authOperationGeneration) {
                        mutableState.update {
                            it.copy(isLoading = false, error = result.error)
                        }
                    }
                }
            } finally {
                if (opGeneration == authOperationGeneration ||
                    (!signOutInFlight && activeGoogleSignInRequestId == null)
                ) {
                    mutableState.update { current ->
                        if (current.isLoading) current.copy(isLoading = false) else current
                    }
                }
            }
        }
    }

    fun signOut() {
        launchSignOut()
    }

    suspend fun signOutAndAwait() {
        launchSignOut()?.join()
    }

    private fun launchSignOut(): Job? {
        if (signOutInFlight) return null

        signOutInFlight = true
        val signOutGeneration = ++authOperationGeneration
        activeAuthJob?.cancel()
        activeAuthJob = null
        activeGoogleSignInRequestId = null
        signInInFlight = false
        clearVerificationState()
        mutableState.update { it.copy(isLoading = true, error = null) }
        return viewModelScope.launch {
            try {
                when (val result = useCases.signOut()) {
                    is AuthResult.Success -> if (signOutGeneration == authOperationGeneration) {
                        mutableState.update {
                            it.copy(
                                mode = AuthFormMode.SIGN_IN,
                                displayName = "",
                                email = "",
                                password = "",
                                passwordConfirmation = "",
                                verificationCode = "",
                                resendCooldownSeconds = 0,
                                isResendingVerification = false,
                                resendConfirmationVisible = false,
                                verificationErrorSequence = 0,
                                verificationSuccess = false,
                                isLoading = false,
                                error = null,
                                authState = AuthState.Unauthenticated
                            )
                        }
                    }
                    is AuthResult.Failure -> if (signOutGeneration == authOperationGeneration) {
                        mutableState.update {
                            it.copy(isLoading = false, error = result.error)
                        }
                    }
                }
            } finally {
                signOutInFlight = false
                if (signOutGeneration == authOperationGeneration) {
                    mutableState.update { current ->
                        if (current.isLoading) current.copy(isLoading = false) else current
                    }
                }
            }
        }
    }

    private suspend fun handleSignIn(email: String, password: String) {
        when (val result = useCases.signInWithEmail(email, password)) {
            is AuthResult.Success -> {
                mutableState.update { it.copy(error = null, passwordSuccess = true) }
                delay(PASSWORD_SUCCESS_ANIMATION_MS)
                mutableState.update {
                    it.copy(
                        isLoading = false,
                        password = "",
                        passwordSuccess = false,
                        error = null,
                        authState = AuthState.Authenticated(result.value)
                    )
                }
            }
            is AuthResult.Failure -> {
                val invalidCredentials = result.error == AuthError.InvalidCredentials
                mutableState.update {
                    it.copy(
                        isLoading = false,
                        error = result.error,
                        password = if (invalidCredentials) "" else it.password,
                        failedPasswordLength = if (invalidCredentials) password.length else 0
                    )
                }
            }
        }
    }

    private suspend fun handleSignUp(displayName: String, email: String, password: String) {
        when (val result = useCases.signUpWithEmail(displayName, email, password)) {
            is AuthResult.Success -> {
                mutableState.update {
                    it.copy(
                        isLoading = false,
                        password = "",
                        passwordConfirmation = "",
                        displayName = "",
                        verificationCode = "",
                        error = null,
                        authState = result.value
                    )
                }
                if (result.value is AuthState.AwaitingEmailVerification) {
                    startResendCountdown()
                }
            }
            is AuthResult.Failure -> mutableState.update {
                it.copy(isLoading = false, error = result.error)
            }
        }
    }

    fun openForgotPassword() {
        if (mutableState.value.isLoading) return
        mutableState.update { current ->
            current.copy(
                passwordResetStep = PasswordResetStep.ENTER_EMAIL,
                passwordResetEmail = current.email,
                passwordResetCode = "",
                newPassword = "",
                newPasswordConfirmation = "",
                passwordResetSuccessNotice = false,
                error = null
            )
        }
    }

    fun onPasswordResetEmailChanged(value: String) {
        mutableState.update { it.copy(passwordResetEmail = value, error = null) }
    }

    fun onPasswordResetCodeChanged(value: String) {
        val digits = value.filter { it in '0'..'9' }.take(EMAIL_OTP_LENGTH)
        mutableState.update { it.copy(passwordResetCode = digits, error = null) }
    }

    fun onNewPasswordChanged(value: String) {
        mutableState.update { it.copy(newPassword = value, error = null) }
    }

    fun onNewPasswordConfirmationChanged(value: String) {
        mutableState.update { it.copy(newPasswordConfirmation = value, error = null) }
    }

    fun submitPasswordResetEmail() {
        val current = mutableState.value
        if (current.isLoading) return
        mutableState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                when (val result = useCases.requestPasswordReset(current.passwordResetEmail)) {
                    is AuthResult.Success -> {
                        mutableState.update {
                            it.copy(
                                isLoading = false,
                                passwordResetStep = PasswordResetStep.VERIFY_OTP,
                                passwordResetCode = "",
                                error = null
                            )
                        }
                        startResendCountdown()
                    }
                    is AuthResult.Failure -> {
                        mutableState.update { it.copy(isLoading = false, error = result.error) }
                    }
                }
            } finally {
                mutableState.update { if (it.isLoading) it.copy(isLoading = false) else it }
            }
        }
    }

    fun resendPasswordResetCode() {
        val current = mutableState.value
        if (current.isLoading || current.isResendingVerification ||
            current.resendCooldownSeconds > 0
        ) {
            return
        }
        mutableState.update {
            it.copy(isResendingVerification = true, resendConfirmationVisible = false, error = null)
        }
        viewModelScope.launch {
            try {
                when (val result = useCases.requestPasswordReset(current.passwordResetEmail)) {
                    is AuthResult.Success -> {
                        mutableState.update {
                            it.copy(
                                isResendingVerification = false,
                                resendConfirmationVisible = true,
                                error = null
                            )
                        }
                        startResendCountdown()
                    }
                    is AuthResult.Failure -> {
                        mutableState.update {
                            it.copy(isResendingVerification = false, error = result.error)
                        }
                    }
                }
            } finally {
                mutableState.update {
                    if (it.isResendingVerification) {
                        it.copy(isResendingVerification = false)
                    } else {
                        it
                    }
                }
            }
        }
    }

    fun verifyPasswordResetOtp() {
        val current = mutableState.value
        if (current.isLoading) return
        passwordRecoveryInFlight = true
        recoverySessionStore.setRecoveryPending(true)
        mutableState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                when (
                    val result = useCases.verifyPasswordResetOtp(
                        current.passwordResetEmail,
                        current.passwordResetCode
                    )
                ) {
                    is AuthResult.Success -> {
                        recoverySessionActive = true
                        clearVerificationState()
                        mutableState.update {
                            it.copy(
                                isLoading = false,
                                passwordResetStep = PasswordResetStep.NEW_PASSWORD,
                                passwordResetCode = "",
                                newPassword = "",
                                newPasswordConfirmation = "",
                                error = null
                            )
                        }
                    }
                    is AuthResult.Failure -> {
                        passwordRecoveryInFlight = false
                        recoverySessionStore.setRecoveryPending(false)
                        mutableState.update {
                            it.copy(
                                isLoading = false,
                                error = result.error,
                                verificationErrorSequence = it.verificationErrorSequence + 1
                            )
                        }
                    }
                }
            } finally {
                mutableState.update { if (it.isLoading) it.copy(isLoading = false) else it }
            }
        }
    }

    fun completePasswordReset() {
        val current = mutableState.value
        if (current.isLoading) return
        mutableState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                when (
                    val result = useCases.completePasswordReset(
                        current.newPassword,
                        current.newPasswordConfirmation
                    )
                ) {
                    is AuthResult.Success -> {
                        val signOutResult = useCases.signOut()
                        val revoked = signOutResult is AuthResult.Success
                        if (revoked) {
                            recoverySessionStore.setRecoveryPending(false)
                            recoverySessionActive = false
                            passwordRecoveryInFlight = false
                        }
                        clearVerificationState()
                        mutableState.update {
                            it.copy(
                                isLoading = false,
                                mode = AuthFormMode.SIGN_IN,
                                email = it.passwordResetEmail.trim(),
                                password = "",
                                passwordResetStep = PasswordResetStep.NONE,
                                passwordResetCode = "",
                                newPassword = "",
                                newPasswordConfirmation = "",
                                passwordResetSuccessNotice = true,
                                authState = AuthState.Unauthenticated,
                                error = null
                            )
                        }
                    }
                    is AuthResult.Failure -> {
                        mutableState.update { it.copy(isLoading = false, error = result.error) }
                    }
                }
            } finally {
                mutableState.update { if (it.isLoading) it.copy(isLoading = false) else it }
            }
        }
    }

    fun cancelPasswordReset() {
        val hadRecoverySession =
            recoverySessionActive || recoverySessionStore.isRecoveryPending()
        clearVerificationState()
        mutableState.update {
            it.copy(
                isLoading = false,
                passwordResetStep = PasswordResetStep.NONE,
                passwordResetCode = "",
                newPassword = "",
                newPasswordConfirmation = "",
                passwordResetSuccessNotice = false,
                authState = AuthState.Unauthenticated,
                error = null
            )
        }
        if (hadRecoverySession) {
            revokeAbandonedRecoverySession()
        } else {
            recoverySessionActive = false
            passwordRecoveryInFlight = false
        }
    }

    private fun handleRecoveryGuardedAuthEmission(nextAuthState: AuthState) {
        when (nextAuthState) {
            AuthState.Loading -> {
                // Keep recovery guard armed while SDK is still loading persisted session from disk.
                if (mutableState.value.passwordResetStep == PasswordResetStep.NONE) {
                    mutableState.update { it.copy(authState = AuthState.Loading) }
                }
            }
            is AuthState.Authenticated -> {
                if (mutableState.value.passwordResetStep == PasswordResetStep.NONE) {
                    mutableState.update {
                        it.copy(authState = AuthState.Unauthenticated, isLoading = false)
                    }
                    revokeAbandonedRecoverySession()
                }
            }
            AuthState.Unauthenticated -> {
                if (mutableState.value.passwordResetStep == PasswordResetStep.NONE &&
                    !recoveryRevocationInFlight
                ) {
                    recoverySessionStore.setRecoveryPending(false)
                    recoverySessionActive = false
                    passwordRecoveryInFlight = false
                    mutableState.update {
                        it.copy(authState = AuthState.Unauthenticated, isLoading = false)
                    }
                }
            }
            is AuthState.AwaitingEmailVerification -> Unit
        }
    }

    private fun revokeAbandonedRecoverySession() {
        if (recoveryRevocationInFlight) return
        recoveryRevocationInFlight = true
        passwordRecoveryInFlight = true
        viewModelScope.launch {
            try {
                val signOutResult = useCases.signOut()
                if (signOutResult is AuthResult.Success) {
                    recoverySessionStore.setRecoveryPending(false)
                    recoverySessionActive = false
                    passwordRecoveryInFlight = false
                }
                mutableState.update { current ->
                    if (current.authState is AuthState.Authenticated) {
                        current.copy(authState = AuthState.Unauthenticated, isLoading = false)
                    } else {
                        current
                    }
                }
            } finally {
                recoveryRevocationInFlight = false
            }
        }
    }

    companion object {
        const val GOOGLE_SIGN_IN_CONFIGURED_QUALIFIER = "googleSignInConfigured"
        private const val EMAIL_OTP_LENGTH = 6
        private const val RESEND_COOLDOWN_SECONDS = 60
        private const val ONE_SECOND_MS = 1_000L
        private const val VERIFICATION_SUCCESS_ANIMATION_MS = 850L
        private const val PASSWORD_SUCCESS_ANIMATION_MS = 850L
    }
}
