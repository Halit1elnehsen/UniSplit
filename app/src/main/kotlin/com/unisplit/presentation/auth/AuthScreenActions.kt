package com.unisplit.presentation.auth

data class AuthScreenActions(
    val onModeChanged: (AuthFormMode) -> Unit,
    val onDisplayNameChanged: (String) -> Unit,
    val onEmailChanged: (String) -> Unit,
    val onPasswordChanged: (String) -> Unit,
    val onPasswordErrorAnimationComplete: () -> Unit,
    val onPasswordConfirmationChanged: (String) -> Unit,
    val onSubmitEmailAuth: () -> Unit,
    val onVerificationCodeChanged: (String) -> Unit,
    val onVerifyEmailOtp: () -> Unit,
    val onResendVerification: () -> Unit,
    val onReturnToSignIn: () -> Unit,
    val onGoogleSignInRequested: () -> Unit,
    val onRefreshSession: () -> Unit,
    val onSignOut: () -> Unit,
    val onForgotPasswordClicked: () -> Unit = {},
    val onPasswordResetEmailChanged: (String) -> Unit = {},
    val onRequestPasswordReset: () -> Unit = {},
    val onPasswordResetCodeChanged: (String) -> Unit = {},
    val onVerifyPasswordResetOtp: () -> Unit = {},
    val onResendPasswordResetCode: () -> Unit = {},
    val onNewPasswordChanged: (String) -> Unit = {},
    val onNewPasswordConfirmationChanged: (String) -> Unit = {},
    val onCompletePasswordReset: () -> Unit = {},
    val onCancelPasswordReset: () -> Unit = {}
)
