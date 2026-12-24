@file:Suppress("LongMethod", "LongParameterList", "MaxLineLength")

package com.unisplit.presentation.account

import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthRepository
import com.unisplit.domain.auth.AuthResult
import com.unisplit.domain.auth.AuthSession
import com.unisplit.domain.auth.AuthState
import com.unisplit.domain.auth.AuthUser
import com.unisplit.domain.auth.CompletePasswordResetUseCase
import com.unisplit.domain.auth.DeleteAccountUseCase
import com.unisplit.domain.auth.EmailChangeVerificationOutcome
import com.unisplit.domain.auth.ObserveAuthStateUseCase
import com.unisplit.domain.auth.RefreshSessionUseCase
import com.unisplit.domain.auth.RequestEmailChangeUseCase
import com.unisplit.domain.auth.RequestPasswordResetUseCase
import com.unisplit.domain.auth.ResendSignupEmailOtpUseCase
import com.unisplit.domain.auth.SignInWithEmailUseCase
import com.unisplit.domain.auth.SignInWithGoogleUseCase
import com.unisplit.domain.auth.SignOutUseCase
import com.unisplit.domain.auth.SignUpWithEmailUseCase
import com.unisplit.domain.auth.UpdateDisplayNameUseCase
import com.unisplit.domain.auth.VerifyEmailChangeOtpUseCase
import com.unisplit.domain.auth.VerifyEmailOtpUseCase
import com.unisplit.domain.auth.VerifyPasswordResetOtpUseCase
import com.unisplit.presentation.auth.AuthFormMode
import com.unisplit.presentation.auth.AuthUseCases
import com.unisplit.presentation.auth.AuthViewModel
import com.unisplit.presentation.auth.InMemoryPasswordRecoverySessionStore
import com.unisplit.presentation.auth.PasswordRecoverySessionStore
import com.unisplit.presentation.auth.PasswordResetStep
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AccountManagementAndPasswordResetTest {
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun deleteAccountBlocksOnBalancePendingSettlementAndOwnerRole() = runTest(testDispatcher) {
        val repo = FakeT12AuthRepository()
        val vm = createAccountViewModel(repo)
        var deletedCalls = 0

        repo.deleteResult = AuthResult.Failure(AuthError.AccountDeleteHasBalance)
        vm.deleteAccount { deletedCalls++ }
        advanceUntilIdle()
        assertEquals(AuthError.AccountDeleteHasBalance, vm.state.value.deleteAccountError)
        assertEquals(0, deletedCalls)

        repo.deleteResult = AuthResult.Failure(AuthError.AccountDeletePendingSettlement)
        vm.deleteAccount { deletedCalls++ }
        advanceUntilIdle()
        assertEquals(AuthError.AccountDeletePendingSettlement, vm.state.value.deleteAccountError)
        assertEquals(0, deletedCalls)

        repo.deleteResult = AuthResult.Failure(AuthError.AccountDeleteOwnerMustTransfer)
        vm.deleteAccount { deletedCalls++ }
        advanceUntilIdle()
        assertEquals(AuthError.AccountDeleteOwnerMustTransfer, vm.state.value.deleteAccountError)
        assertEquals(0, deletedCalls)

        repo.deleteResult = AuthResult.Success(Unit)
        vm.deleteAccount { deletedCalls++ }
        advanceUntilIdle()
        assertNull(vm.state.value.deleteAccountError)
        assertEquals(1, deletedCalls)
    }

    @Test
    fun deleteAccountRetainsIdempotencyKeyAcrossNetworkRetry() = runTest(testDispatcher) {
        val repo = FakeT12AuthRepository(
            deleteResult = AuthResult.Failure(AuthError.NetworkUnavailable)
        )
        val vm = createAccountViewModel(repo)
        var deleted = false

        vm.deleteAccount { deleted = true }
        advanceUntilIdle()
        assertFalse(deleted)

        repo.deleteResult = AuthResult.Success(Unit)
        vm.deleteAccount { deleted = true }
        advanceUntilIdle()

        assertTrue(deleted)
        assertEquals(2, repo.deleteIdempotencyKeys.size)
        assertEquals(repo.deleteIdempotencyKeys[0], repo.deleteIdempotencyKeys[1])
    }

    @Test
    fun forgotPasswordCompletesThreeStepFlowAndHoldsRecoverySessionUntilNewPasswordSaved() =
        runTest(testDispatcher) {
            val repo = FakeT12AuthRepository()
            val vm = createAuthViewModel(repo)
            advanceUntilIdle()

            vm.openForgotPassword()
            assertEquals(PasswordResetStep.ENTER_EMAIL, vm.state.value.passwordResetStep)

            vm.onPasswordResetEmailChanged("student@example.edu")
            vm.submitPasswordResetEmail()
            advanceUntilIdle()
            assertEquals(PasswordResetStep.VERIFY_OTP, vm.state.value.passwordResetStep)
            assertEquals("student@example.edu", repo.lastPasswordResetEmail)

            // Expired code rejected clearly
            repo.verifyResetOtpResult = AuthResult.Failure(AuthError.VerificationCodeExpired)
            vm.onPasswordResetCodeChanged("123456")
            vm.verifyPasswordResetOtp()
            advanceUntilIdle()
            assertEquals(AuthError.VerificationCodeExpired, vm.state.value.error)
            assertEquals(PasswordResetStep.VERIFY_OTP, vm.state.value.passwordResetStep)

            // Valid code creates recovery session; observer must NOT jump to Authenticated
            val recoverySession = AuthSession(
                user = AuthUser(id = "u-1", email = "student@example.edu", emailVerified = true),
                expiresAtEpochSeconds = 9_999_999L
            )
            repo.verifyResetOtpResult = AuthResult.Success(recoverySession)
            repo.emitAuthenticatedOnResetVerify = true
            vm.onPasswordResetCodeChanged("654321")
            vm.verifyPasswordResetOtp()
            advanceUntilIdle()
            assertEquals(PasswordResetStep.NEW_PASSWORD, vm.state.value.passwordResetStep)
            assertTrue(vm.state.value.authState !is AuthState.Authenticated)

            // Mismatched passwords rejected locally without backend call
            vm.onNewPasswordChanged("NewSecure123")
            vm.onNewPasswordConfirmationChanged("Different123")
            vm.completePasswordReset()
            advanceUntilIdle()
            assertEquals(AuthError.PasswordConfirmationMismatch, vm.state.value.error)
            assertNull(repo.lastCompletedNewPassword)

            // Matching passwords succeed, sign out recovery session, return to SIGN_IN
            vm.onNewPasswordConfirmationChanged("NewSecure123")
            vm.completePasswordReset()
            advanceUntilIdle()
            assertEquals("NewSecure123", repo.lastCompletedNewPassword)
            assertEquals(1, repo.signOutCalls)
            assertEquals(PasswordResetStep.NONE, vm.state.value.passwordResetStep)
            assertEquals(AuthFormMode.SIGN_IN, vm.state.value.mode)
            assertTrue(vm.state.value.passwordResetSuccessNotice)
        }

    @Test
    fun cancellingPasswordResetAfterOtpSignsOutRecoverySession() = runTest(testDispatcher) {
        val repo = FakeT12AuthRepository(emitAuthenticatedOnResetVerify = true)
        val vm = createAuthViewModel(repo)
        advanceUntilIdle()

        vm.openForgotPassword()
        vm.onPasswordResetEmailChanged("student@example.edu")
        vm.submitPasswordResetEmail()
        advanceUntilIdle()
        vm.onPasswordResetCodeChanged("654321")
        vm.verifyPasswordResetOtp()
        advanceUntilIdle()
        assertEquals(PasswordResetStep.NEW_PASSWORD, vm.state.value.passwordResetStep)

        vm.cancelPasswordReset()
        advanceUntilIdle()
        assertEquals(PasswordResetStep.NONE, vm.state.value.passwordResetStep)
        assertEquals(1, repo.signOutCalls)
    }

    @Test
    fun emailChangeRequiresVerificationAndSupportsGoogleAccounts() = runTest(testDispatcher) {
        val repo = FakeT12AuthRepository()
        val vm = createAccountViewModel(repo)

        // Google-only account CAN request email change via OTP verification
        vm.requestEmailChange(
            newEmail = "other@example.edu",
            currentEmail = "google@example.edu",
            isGoogleOnlyAccount = true
        )
        advanceUntilIdle()
        assertNull(vm.state.value.emailChangeError)
        assertEquals("other@example.edu", vm.state.value.pendingEmailChange)
        vm.cancelPendingEmailChange()

        // Same email rejected locally
        vm.requestEmailChange(
            newEmail = "student@example.edu",
            currentEmail = "student@example.edu",
            isGoogleOnlyAccount = false
        )
        advanceUntilIdle()
        assertEquals(AuthError.SameEmail, vm.state.value.emailChangeError)

        // Request new email -> pending only, emailOverride remains null until verified!
        vm.requestEmailChange(
            newEmail = "new@example.edu",
            currentEmail = "student@example.edu",
            isGoogleOnlyAccount = false
        )
        advanceUntilIdle()
        assertEquals("new@example.edu", vm.state.value.pendingEmailChange)
        assertNull(vm.state.value.emailOverride)

        // Invalid OTP fails without changing email
        repo.verifyEmailChangeResult = AuthResult.Failure(AuthError.InvalidVerificationCode)
        vm.verifyEmailChangeOtp("000000")
        advanceUntilIdle()
        assertEquals(AuthError.InvalidVerificationCode, vm.state.value.emailChangeError)
        assertNull(vm.state.value.emailOverride)

        // Valid OTP for new email triggers secure double-confirm (current email confirmation required)
        repo.verifyEmailChangeResult = AuthResult.Success(
            EmailChangeVerificationOutcome.RequiresCurrentEmailConfirmation(
                currentEmail = "student@example.edu",
                newEmail = "new@example.edu"
            )
        )
        var verifiedCallback = false
        vm.verifyEmailChangeOtp("123456") { verifiedCallback = true }
        advanceUntilIdle()
        assertFalse(verifiedCallback)
        assertNull(vm.state.value.emailOverride)
        assertEquals("student@example.edu", vm.state.value.pendingCurrentEmailConfirmation)
        assertEquals("new@example.edu", repo.lastVerifiedEmailTarget)

        // Second OTP (sent to current/old email) completes the secure email change
        repo.verifyEmailChangeResult = AuthResult.Success(
            EmailChangeVerificationOutcome.Completed(
                AuthSession(
                    user = AuthUser(id = "u-1", email = "new@example.edu", emailVerified = true),
                    expiresAtEpochSeconds = 9_999_999L
                )
            )
        )
        vm.verifyEmailChangeOtp("654321") { verifiedCallback = true }
        advanceUntilIdle()
        assertTrue(verifiedCallback)
        assertEquals("student@example.edu", repo.lastVerifiedEmailTarget)
        assertEquals("new@example.edu", vm.state.value.emailOverride)
        assertNull(vm.state.value.pendingEmailChange)
        assertNull(vm.state.value.pendingCurrentEmailConfirmation)
        assertEquals(AccountFeedback.EMAIL_UPDATED, vm.state.value.feedback)
    }

    @Test
    fun appRestartMidPasswordRecoveryBlocksDashboardAndRevokesRecoverySession() =
        runTest(testDispatcher) {
            val recoveryStore = InMemoryPasswordRecoverySessionStore()
            val repo = FakeT12AuthRepository(emitAuthenticatedOnResetVerify = true)
            val firstVm = createAuthViewModel(repo, recoveryStore)
            advanceUntilIdle()

            // Reach NEW_PASSWORD step (recovery session is persisted on disk)
            firstVm.openForgotPassword()
            firstVm.onPasswordResetEmailChanged("student@example.edu")
            firstVm.submitPasswordResetEmail()
            advanceUntilIdle()
            firstVm.onPasswordResetCodeChanged("654321")
            firstVm.verifyPasswordResetOtp()
            advanceUntilIdle()
            assertTrue(recoveryStore.isRecoveryPending())

            // Simulate app process kill & restart: new ViewModel receives persisted Authenticated
            val restartedVm = createAuthViewModel(repo, recoveryStore)
            advanceUntilIdle()

            assertEquals(AuthState.Unauthenticated, restartedVm.state.value.authState)
            assertEquals(1, repo.signOutCalls)
            assertFalse(recoveryStore.isRecoveryPending())
        }

    @Test
    fun appRestartMidPasswordRecoveryWithDelayedSessionLoadNeverOpensDashboard() =
        runTest(testDispatcher) {
            val recoveryStore = InMemoryPasswordRecoverySessionStore(initialPending = true)
            val repo = FakeT12AuthRepository(initialAuthState = AuthState.Loading)
            val observedStates = mutableListOf<AuthState>()

            val restartedVm = createAuthViewModel(repo, recoveryStore)
            advanceUntilIdle()
            observedStates.add(restartedVm.state.value.authState)

            // Guard must remain armed while session is still Loading (must NOT sign out early and disarm!)
            assertEquals(AuthState.Loading, restartedVm.state.value.authState)
            assertEquals(0, repo.signOutCalls)
            assertTrue(recoveryStore.isRecoveryPending())

            // Persisted recovery session finishes loading from disk later
            val recoverySession = AuthSession(
                user = AuthUser(id = "u-1", email = "student@example.edu", emailVerified = true),
                expiresAtEpochSeconds = 9_999_999L
            )
            repo.emitAuthState(AuthState.Authenticated(recoverySession))
            advanceUntilIdle()
            observedStates.add(restartedVm.state.value.authState)

            assertTrue(observedStates.none { it is AuthState.Authenticated })
            assertEquals(AuthState.Unauthenticated, restartedVm.state.value.authState)
            assertEquals(1, repo.signOutCalls)
            assertFalse(recoveryStore.isRecoveryPending())
        }

    @Test
    fun delayedProfileOperationsFromPreviousAccountDoNotAffectNewAccount() =
        runTest(testDispatcher) {
            val nameGate = CompletableDeferred<AuthResult<String>>()
            val deleteGate = CompletableDeferred<AuthResult<Unit>>()
            val repo = FakeT12AuthRepository(
                updateDisplayNameGate = nameGate,
                deleteAccountGate = deleteGate
            )
            val vm = createAccountViewModel(repo)
            vm.syncUser("user-a")

            var accountADeleted = false
            var accountANameSaved = false
            vm.updateDisplayName("Slow User A") { accountANameSaved = true }
            vm.deleteAccount { accountADeleted = true }

            // Switch to User B before User A's requests finish
            vm.syncUser("user-b")
            nameGate.complete(AuthResult.Success("Slow User A"))
            deleteGate.complete(AuthResult.Success(Unit))
            advanceUntilIdle()

            assertFalse(accountANameSaved)
            assertFalse(accountADeleted)
            assertNull(vm.state.value.displayNameOverride)
            assertNull(vm.state.value.feedback)
            assertFalse(vm.state.value.isUpdatingDisplayName)
            assertFalse(vm.state.value.isDeletingAccount)
        }

    @Test
    fun displayNameEditValidatesAndUpdatesImmediately() = runTest(testDispatcher) {
        val repo = FakeT12AuthRepository()
        val vm = createAccountViewModel(repo)

        vm.updateDisplayName("bad@email.com")
        advanceUntilIdle()
        assertEquals(AuthError.InvalidDisplayName, vm.state.value.displayNameError)
        assertNull(vm.state.value.displayNameOverride)

        var savedCallback = false
        vm.updateDisplayName("  Zeynep   Kaya  ") { savedCallback = true }
        advanceUntilIdle()
        assertTrue(savedCallback)
        assertEquals("Zeynep Kaya", vm.state.value.displayNameOverride)
        assertEquals(AccountFeedback.DISPLAY_NAME_UPDATED, vm.state.value.feedback)
    }

    private fun createAccountViewModel(repo: FakeT12AuthRepository): AccountManagementViewModel =
        AccountManagementViewModel(
            AccountManagementUseCases(
                updateDisplayName = UpdateDisplayNameUseCase(repo),
                requestEmailChange = RequestEmailChangeUseCase(repo),
                verifyEmailChangeOtp = VerifyEmailChangeOtpUseCase(repo),
                deleteAccount = DeleteAccountUseCase(repo)
            )
        )

    private fun createAuthViewModel(
        repo: FakeT12AuthRepository,
        recoveryStore: PasswordRecoverySessionStore = InMemoryPasswordRecoverySessionStore()
    ): AuthViewModel = AuthViewModel(
        useCases = AuthUseCases(
            observeAuthState = ObserveAuthStateUseCase(repo),
            signUpWithEmail = SignUpWithEmailUseCase(repo),
            signInWithEmail = SignInWithEmailUseCase(repo),
            signInWithGoogle = SignInWithGoogleUseCase(repo),
            signOut = SignOutUseCase(repo),
            refreshSession = RefreshSessionUseCase(repo),
            verifyEmailOtp = VerifyEmailOtpUseCase(repo),
            resendSignupEmailOtp = ResendSignupEmailOtpUseCase(repo),
            requestPasswordReset = RequestPasswordResetUseCase(repo),
            verifyPasswordResetOtp = VerifyPasswordResetOtpUseCase(repo),
            completePasswordReset = CompletePasswordResetUseCase(repo)
        ),
        isGoogleSignInConfigured = true,
        recoverySessionStore = recoveryStore
    )
}

private class FakeT12AuthRepository(
    var deleteResult: AuthResult<Unit> = AuthResult.Success(Unit),
    var verifyResetOtpResult: AuthResult<AuthSession> = AuthResult.Success(
        AuthSession(
            user = AuthUser(id = "u-1", email = "student@example.edu", emailVerified = true),
            expiresAtEpochSeconds = 9_999_999L
        )
    ),
    var verifyEmailChangeResult: AuthResult<EmailChangeVerificationOutcome> = AuthResult.Success(
        EmailChangeVerificationOutcome.Completed(
            AuthSession(
                user = AuthUser(id = "u-1", email = "new@example.edu", emailVerified = true),
                expiresAtEpochSeconds = 9_999_999L
            )
        )
    ),
    var emitAuthenticatedOnResetVerify: Boolean = false,
    initialAuthState: AuthState = AuthState.Unauthenticated,
    private val updateDisplayNameGate: CompletableDeferred<AuthResult<String>>? = null,
    private val deleteAccountGate: CompletableDeferred<AuthResult<Unit>>? = null
) : AuthRepository {
    private val stateFlow = MutableStateFlow<AuthState>(initialAuthState)
    override val authState: Flow<AuthState> = stateFlow

    fun emitAuthState(next: AuthState) {
        stateFlow.value = next
    }

    val deleteIdempotencyKeys = mutableListOf<String>()
    var lastPasswordResetEmail: String? = null
    var lastCompletedNewPassword: String? = null
    var lastVerifiedEmailTarget: String? = null
    var signOutCalls = 0

    override suspend fun signUpWithEmail(
        email: String,
        password: String,
        displayName: String
    ): AuthResult<AuthState> = AuthResult.Failure(AuthError.Unknown)

    override suspend fun signInWithEmail(email: String, password: String): AuthResult<AuthSession> =
        AuthResult.Failure(AuthError.Unknown)

    override suspend fun verifyEmailOtp(email: String, token: String): AuthResult<AuthSession> =
        AuthResult.Failure(AuthError.Unknown)

    override suspend fun resendSignupEmailOtp(email: String): AuthResult<Unit> =
        AuthResult.Success(Unit)

    override suspend fun signInWithGoogleIdToken(
        idToken: String,
        rawNonce: String?
    ): AuthResult<AuthSession> = AuthResult.Failure(AuthError.Unknown)

    override suspend fun refreshSession(): AuthResult<AuthSession> =
        AuthResult.Failure(AuthError.Unknown)

    override suspend fun signOut(): AuthResult<Unit> {
        signOutCalls++
        stateFlow.value = AuthState.Unauthenticated
        return AuthResult.Success(Unit)
    }

    override suspend fun requestPasswordReset(email: String): AuthResult<Unit> {
        lastPasswordResetEmail = email
        return AuthResult.Success(Unit)
    }

    override suspend fun verifyPasswordResetOtp(
        email: String,
        token: String
    ): AuthResult<AuthSession> {
        val result = verifyResetOtpResult
        if (result is AuthResult.Success && emitAuthenticatedOnResetVerify) {
            stateFlow.value = AuthState.Authenticated(result.value)
        }
        return result
    }

    override suspend fun completePasswordReset(newPassword: String): AuthResult<Unit> {
        lastCompletedNewPassword = newPassword
        return AuthResult.Success(Unit)
    }

    override suspend fun updateDisplayName(displayName: String): AuthResult<String> =
        updateDisplayNameGate?.await() ?: AuthResult.Success(displayName)

    override suspend fun requestEmailChange(newEmail: String): AuthResult<String> =
        AuthResult.Success(newEmail)

    override suspend fun verifyEmailChangeOtp(
        emailToVerify: String,
        token: String,
        expectedNewEmail: String
    ): AuthResult<EmailChangeVerificationOutcome> {
        lastVerifiedEmailTarget = emailToVerify
        return verifyEmailChangeResult
    }

    override suspend fun deleteAccount(idempotencyKey: String): AuthResult<Unit> {
        deleteIdempotencyKeys.add(idempotencyKey)
        return deleteAccountGate?.await() ?: deleteResult
    }
}
