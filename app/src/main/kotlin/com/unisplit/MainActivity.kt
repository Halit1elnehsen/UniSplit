package com.unisplit

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.unisplit.presentation.auth.AuthScreen
import com.unisplit.presentation.auth.AuthScreenActions
import com.unisplit.presentation.auth.AuthViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val authViewModel: AuthViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state by authViewModel.state.collectAsState()
            val actions = AuthScreenActions(
                onModeChanged = authViewModel::onModeChanged,
                onEmailChanged = authViewModel::onEmailChanged,
                onPasswordChanged = authViewModel::onPasswordChanged,
                onSubmitEmailAuth = authViewModel::submitEmailAuth,
                onGoogleSignInRequested = { authViewModel.onGoogleIdTokenReceived("") },
                onRefreshSession = authViewModel::refreshSession,
                onSignOut = authViewModel::signOut
            )
            MaterialTheme {
                AuthScreen(state = state, actions = actions)
            }
        }
    }
}
