package com.unisplit

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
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
                onEmailChanged = authViewModel::onEmailChanged,
                onPasswordChanged = authViewModel::onPasswordChanged,
                onSubmitEmailAuth = authViewModel::submitEmailAuth,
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
            UniSplitTheme {
                when (authState.authState) {
                    is AuthState.Authenticated -> DashboardScreen(
                        state = dashboardState,
                        actions = dashboardActions,
                        onSignOut = authViewModel::signOut
                    )
                    else -> AuthScreen(state = authState, actions = authActions)
                }
            }
        }
    }
}
