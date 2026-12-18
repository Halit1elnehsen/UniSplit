package com.unisplit

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.unisplit.domain.auth.AuthState
import com.unisplit.presentation.auth.AuthScreen
import com.unisplit.presentation.auth.AuthScreenActions
import com.unisplit.presentation.auth.AuthViewModel
import com.unisplit.presentation.dashboard.DashboardActions
import com.unisplit.presentation.dashboard.DashboardScreen
import com.unisplit.presentation.dashboard.DashboardViewModel
import com.unisplit.presentation.designsystem.UniSplitTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val authViewModel: AuthViewModel by viewModels()
    private val dashboardViewModel: DashboardViewModel by viewModels()

    @Suppress("LongMethod")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var darkThemeOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
            val isDarkTheme = darkThemeOverride ?: isSystemInDarkTheme()
            val authState by authViewModel.state.collectAsState()
            val dashboardState by dashboardViewModel.state.collectAsState()
            LaunchedEffect(authState.authState) {
                val current = authState.authState
                if (current is AuthState.Authenticated) {
                    dashboardViewModel.start(current.session.user.id, current.session.user.email)
                } else {
                    dashboardViewModel.clear()
                }
            }
            val authActions = AuthScreenActions(
                onModeChanged = authViewModel::onModeChanged,
                onDisplayNameChanged = authViewModel::onDisplayNameChanged,
                onEmailChanged = authViewModel::onEmailChanged,
                onPasswordChanged = authViewModel::onPasswordChanged,
                onPasswordConfirmationChanged = authViewModel::onPasswordConfirmationChanged,
                onSubmitEmailAuth = authViewModel::submitEmailAuth,
                onVerificationCodeChanged = authViewModel::onVerificationCodeChanged,
                onVerifyEmailOtp = authViewModel::verifyEmailOtp,
                onResendVerification = authViewModel::resendVerificationEmail,
                onReturnToSignIn = authViewModel::onReturnToSignIn,
                onGoogleSignInRequested = { authViewModel.onGoogleIdTokenReceived("") },
                onRefreshSession = authViewModel::refreshSession,
                onSignOut = authViewModel::signOut
            )
            val dashboardActions = DashboardActions(
                onNavigate = dashboardViewModel::navigate,
                onRefresh = dashboardViewModel::refresh,
                onFeedbackShown = dashboardViewModel::clearFeedback,
                onHouseholdNameChanged = dashboardViewModel::onHouseholdNameChanged,
                onInvitationTokenChanged = dashboardViewModel::onInvitationTokenChanged,
                onCreateHousehold = dashboardViewModel::createHousehold,
                onJoinHousehold = dashboardViewModel::joinHousehold,
                onExpenseAmountChanged = dashboardViewModel::onExpenseAmountChanged,
                onExpenseDescriptionChanged = dashboardViewModel::onExpenseDescriptionChanged,
                onExpenseCategoryChanged = dashboardViewModel::onExpenseCategoryChanged,
                onExpensePayerChanged = dashboardViewModel::onExpensePayerChanged,
                onExpenseModeChanged = dashboardViewModel::onExpenseModeChanged,
                onParticipantToggled = dashboardViewModel::onParticipantToggled,
                onCustomAmountChanged = dashboardViewModel::onCustomAmountChanged,
                onCreateExpense = dashboardViewModel::createExpense,
                onPreparePayment = dashboardViewModel::preparePayment,
                onPaymentAmountChanged = dashboardViewModel::onPaymentAmountChanged,
                onPaymentReasonChanged = dashboardViewModel::onPaymentReasonChanged,
                onRequestPayment = dashboardViewModel::requestPayment,
                onConfirmPayment = dashboardViewModel::confirmPayment,
                onRejectPayment = dashboardViewModel::rejectPayment,
                onCancelPayment = dashboardViewModel::cancelPayment
            )
            UniSplitTheme(darkTheme = isDarkTheme) {
                when (authState.authState) {
                    is AuthState.Authenticated -> DashboardScreen(
                        state = dashboardState,
                        actions = dashboardActions,
                        onSignOut = authViewModel::signOut
                    )
                    else -> AuthScreen(
                        state = authState,
                        actions = authActions,
                        isDarkTheme = isDarkTheme,
                        onToggleTheme = { darkThemeOverride = !isDarkTheme }
                    )
                }
            }
        }
    }
}
