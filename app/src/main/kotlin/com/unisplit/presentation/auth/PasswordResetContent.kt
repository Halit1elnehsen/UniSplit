@file:Suppress("FunctionNaming", "LongMethod", "MagicNumber", "ktlint:standard:function-naming")

package com.unisplit.presentation.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.unisplit.R
import kotlinx.coroutines.launch

private val ResetAmber = Color(0xFFE5A93C)
private val ResetEspresso = Color(0xFF1E1713)

@Composable
internal fun PasswordResetContent(
    state: AuthUiState,
    actions: AuthScreenActions,
    isDarkTheme: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .testTag("auth.reset.container"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when (state.passwordResetStep) {
            PasswordResetStep.ENTER_EMAIL -> PasswordResetEmailStep(state, actions, isDarkTheme)
            PasswordResetStep.VERIFY_OTP -> PasswordResetOtpStep(state, actions, isDarkTheme)
            PasswordResetStep.NEW_PASSWORD -> PasswordResetNewPasswordStep(
                state,
                actions,
                isDarkTheme
            )
            PasswordResetStep.NONE -> Unit
        }
        state.error?.let { error ->
            Text(
                text = stringResource(authErrorMessageRes(error)),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().testTag("auth.reset.error")
            )
        }
        OutlinedButton(
            onClick = actions.onCancelPasswordReset,
            enabled = !state.isLoading,
            modifier = Modifier.fillMaxWidth().testTag("auth.reset.cancel"),
            shape = RoundedCornerShape(if (isDarkTheme) 20.dp else 26.dp)
        ) {
            Text(stringResource(R.string.auth_switch_to_sign_in))
        }
    }
}

@Composable
private fun PasswordResetEmailStep(
    state: AuthUiState,
    actions: AuthScreenActions,
    isDarkTheme: Boolean
) {
    Text(
        text = stringResource(R.string.auth_reset_title),
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onBackground
    )
    Text(
        text = stringResource(R.string.auth_reset_email_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val emailBringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    OutlinedTextField(
        value = state.passwordResetEmail,
        onValueChange = actions.onPasswordResetEmailChanged,
        label = { Text(stringResource(R.string.auth_email_label)) },
        placeholder = { Text(stringResource(R.string.auth_email_placeholder)) },
        enabled = !state.isLoading,
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Email,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done
        ),
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(emailBringIntoView)
            .onFocusEvent { if (it.isFocused) scope.launch { emailBringIntoView.bringIntoView() } }
            .semantics { contentType = ContentType.EmailAddress }
            .testTag("auth.reset.email")
    )
    Button(
        onClick = actions.onRequestPasswordReset,
        enabled = !state.isLoading,
        modifier = Modifier
            .fillMaxWidth()
            .height(if (isDarkTheme) 44.dp else 52.dp)
            .testTag("auth.reset.sendCode"),
        shape = RoundedCornerShape(if (isDarkTheme) 20.dp else 26.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = ResetAmber,
            contentColor = ResetEspresso
        )
    ) {
        Text(
            text = stringResource(R.string.auth_reset_send_code),
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun PasswordResetOtpStep(
    state: AuthUiState,
    actions: AuthScreenActions,
    isDarkTheme: Boolean
) {
    Text(
        text = stringResource(R.string.auth_reset_otp_title),
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onBackground
    )
    Text(
        text = stringResource(R.string.auth_reset_otp_subtitle, state.passwordResetEmail),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val otpBringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    OutlinedTextField(
        value = state.passwordResetCode,
        onValueChange = actions.onPasswordResetCodeChanged,
        label = { Text(stringResource(R.string.profile_change_email_otp_label)) },
        enabled = !state.isLoading,
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Number,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done
        ),
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(otpBringIntoView)
            .onFocusEvent { if (it.isFocused) scope.launch { otpBringIntoView.bringIntoView() } }
            .semantics { contentType = ContentType.SmsOtpCode }
            .testTag("auth.reset.otp")
    )
    Button(
        onClick = actions.onVerifyPasswordResetOtp,
        enabled = !state.isLoading && state.passwordResetCode.length == 6,
        modifier = Modifier
            .fillMaxWidth()
            .height(if (isDarkTheme) 44.dp else 52.dp)
            .testTag("auth.reset.verifyOtp"),
        shape = RoundedCornerShape(if (isDarkTheme) 20.dp else 26.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = ResetAmber,
            contentColor = ResetEspresso
        )
    ) {
        Text(
            text = stringResource(R.string.auth_reset_verify_code),
            fontWeight = FontWeight.Bold
        )
    }
    TextButton(
        onClick = actions.onResendPasswordResetCode,
        enabled = !state.isLoading &&
            !state.isResendingVerification &&
            state.resendCooldownSeconds == 0,
        modifier = Modifier.fillMaxWidth().testTag("auth.reset.resend")
    ) {
        val label = if (state.resendCooldownSeconds > 0) {
            stringResource(R.string.auth_otp_resend_countdown, state.resendCooldownSeconds)
        } else {
            stringResource(R.string.auth_otp_resend)
        }
        Text(label)
    }
}

@Composable
private fun PasswordResetNewPasswordStep(
    state: AuthUiState,
    actions: AuthScreenActions,
    isDarkTheme: Boolean
) {
    var showNewPassword by remember { mutableStateOf(false) }
    var showConfirmPassword by remember { mutableStateOf(false) }
    Text(
        text = stringResource(R.string.auth_reset_new_password_title),
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onBackground
    )
    Text(
        text = stringResource(R.string.auth_reset_new_password_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val newPwdBringIntoView = remember { BringIntoViewRequester() }
    val confirmPwdBringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    OutlinedTextField(
        value = state.newPassword,
        onValueChange = actions.onNewPasswordChanged,
        label = { Text(stringResource(R.string.auth_reset_new_password_label)) },
        enabled = !state.isLoading,
        singleLine = true,
        visualTransformation = if (showNewPassword) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        trailingIcon = {
            TextButton(onClick = { showNewPassword = !showNewPassword }) {
                Text(stringResource(R.string.auth_password_visibility))
            }
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Next
        ),
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(newPwdBringIntoView)
            .onFocusEvent {
                if (it.isFocused) scope.launch { newPwdBringIntoView.bringIntoView() }
            }
            .semantics { contentType = ContentType.NewPassword }
            .testTag("auth.reset.newPassword")
    )
    OutlinedTextField(
        value = state.newPasswordConfirmation,
        onValueChange = actions.onNewPasswordConfirmationChanged,
        label = { Text(stringResource(R.string.auth_reset_confirm_password_label)) },
        enabled = !state.isLoading,
        singleLine = true,
        visualTransformation = if (showConfirmPassword) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        trailingIcon = {
            TextButton(onClick = { showConfirmPassword = !showConfirmPassword }) {
                Text(stringResource(R.string.auth_password_visibility))
            }
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done
        ),
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(confirmPwdBringIntoView)
            .onFocusEvent {
                if (it.isFocused) scope.launch { confirmPwdBringIntoView.bringIntoView() }
            }
            .semantics { contentType = ContentType.NewPassword }
            .testTag("auth.reset.confirmPassword")
    )
    Button(
        onClick = actions.onCompletePasswordReset,
        enabled = !state.isLoading,
        modifier = Modifier
            .fillMaxWidth()
            .height(if (isDarkTheme) 44.dp else 52.dp)
            .testTag("auth.reset.savePassword"),
        shape = RoundedCornerShape(if (isDarkTheme) 20.dp else 26.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = ResetAmber,
            contentColor = ResetEspresso
        )
    ) {
        Text(
            text = stringResource(R.string.auth_reset_save_password),
            fontWeight = FontWeight.Bold
        )
    }
}
