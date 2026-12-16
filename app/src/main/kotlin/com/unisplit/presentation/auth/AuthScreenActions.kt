package com.unisplit.presentation.auth

data class AuthScreenActions(
    val onModeChanged: (AuthFormMode) -> Unit,
    val onEmailChanged: (String) -> Unit,
    val onPasswordChanged: (String) -> Unit,
    val onSubmitEmailAuth: () -> Unit,
    val onGoogleSignInRequested: () -> Unit,
    val onRefreshSession: () -> Unit,
    val onSignOut: () -> Unit
)
