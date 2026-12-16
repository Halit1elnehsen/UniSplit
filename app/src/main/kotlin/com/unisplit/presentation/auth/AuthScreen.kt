@file:Suppress("FunctionNaming", "ktlint:standard:function-naming")

package com.unisplit.presentation.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.unisplit.R
import com.unisplit.domain.auth.AuthState

@Composable
fun AuthScreen(state: AuthUiState, actions: AuthScreenActions) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineSmall
            )

            when (val authState = state.authState) {
                AuthState.Loading -> CircularProgressIndicator()
                AuthState.Unauthenticated -> AuthFormContent(state = state, actions = actions)
                is AuthState.AwaitingEmailVerification -> AuthVerificationContent(
                    email = authState.email,
                    onBackToSignIn = { actions.onModeChanged(AuthFormMode.SIGN_IN) }
                )
                is AuthState.Authenticated -> AuthAuthenticatedContent(
                    email = authState.session.user.email,
                    isLoading = state.isLoading,
                    onRefreshSession = actions.onRefreshSession,
                    onSignOut = actions.onSignOut
                )
            }

            state.error?.let { error ->
                Text(
                    text = stringResource(authErrorMessageRes(error)),
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun AuthFormContent(state: AuthUiState, actions: AuthScreenActions) {
    OutlinedTextField(
        value = state.email,
        onValueChange = actions.onEmailChanged,
        label = { Text(stringResource(R.string.auth_email_label)) },
        singleLine = true,
        enabled = !state.isLoading,
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = state.password,
        onValueChange = actions.onPasswordChanged,
        label = { Text(stringResource(R.string.auth_password_label)) },
        singleLine = true,
        enabled = !state.isLoading,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth()
    )
    Button(
        onClick = actions.onSubmitEmailAuth,
        enabled = !state.isLoading,
        modifier = Modifier.fillMaxWidth()
    ) {
        val labelRes = if (state.mode == AuthFormMode.SIGN_IN) {
            R.string.auth_sign_in_action
        } else {
            R.string.auth_sign_up_action
        }
        Text(stringResource(labelRes))
    }
    OutlinedButton(
        onClick = actions.onGoogleSignInRequested,
        enabled = !state.isLoading && state.isGoogleSignInConfigured,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(R.string.auth_google_action))
    }
    val toggleMode = if (state.mode == AuthFormMode.SIGN_IN) {
        AuthFormMode.SIGN_UP
    } else {
        AuthFormMode.SIGN_IN
    }
    val toggleLabelRes = if (state.mode == AuthFormMode.SIGN_IN) {
        R.string.auth_switch_to_sign_up
    } else {
        R.string.auth_switch_to_sign_in
    }
    TextButton(onClick = { actions.onModeChanged(toggleMode) }, enabled = !state.isLoading) {
        Text(stringResource(toggleLabelRes))
    }
}

@Composable
private fun AuthVerificationContent(email: String, onBackToSignIn: () -> Unit) {
    Text(text = stringResource(R.string.auth_verification_required, email))
    TextButton(onClick = onBackToSignIn) {
        Text(stringResource(R.string.auth_switch_to_sign_in))
    }
}

@Composable
private fun AuthAuthenticatedContent(
    email: String,
    isLoading: Boolean,
    onRefreshSession: () -> Unit,
    onSignOut: () -> Unit
) {
    Text(text = stringResource(R.string.auth_signed_in_as, email))
    OutlinedButton(
        onClick = onRefreshSession,
        enabled = !isLoading,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(R.string.auth_refresh_session_action))
    }
    Button(
        onClick = onSignOut,
        enabled = !isLoading,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(R.string.auth_sign_out_action))
    }
}
