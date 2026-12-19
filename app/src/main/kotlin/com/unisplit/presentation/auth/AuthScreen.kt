@file:Suppress(
    "FunctionNaming",
    "LongMethod",
    "MagicNumber",
    "MaxLineLength",
    "TooManyFunctions",
    "ktlint:standard:function-naming"
)

package com.unisplit.presentation.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.unisplit.R
import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthState

private val Espresso = Color(0xFF2E1E16)
private val Cream = Color(0xFFFDF7EE)
private val Amber = Color(0xFFE89B4F)
private val Terracotta = Color(0xFFB84B1E)
private val FieldOutline = Color(0xFFDFCBB2)

internal fun authCursorBrush(
    isPassword: Boolean,
    hasText: Boolean,
    passwordVisible: Boolean,
    passwordSuccess: Boolean,
    cursorColor: Color
): Brush {
    val usesCustomMask = isPassword && hasText && !passwordVisible
    val isAnimatingSuccess = isPassword && passwordSuccess
    return SolidColor(
        if (usesCustomMask || isAnimatingSuccess) Color.Transparent else cursorColor
    )
}

@Composable
fun AuthScreen(
    state: AuthUiState,
    actions: AuthScreenActions,
    isDarkTheme: Boolean = false,
    onToggleTheme: () -> Unit = {}
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AuthHeroHeader(isDarkTheme, onToggleTheme)
            when (val authState = state.authState) {
                AuthState.Loading -> Box(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator() }
                AuthState.Unauthenticated -> Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                        .padding(top = 16.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AuthFormContent(state, actions)
                    state.error?.let { error ->
                        Text(
                            text = stringResource(authErrorMessageRes(error)),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    PrivacyFooter()
                }
                is AuthState.AwaitingEmailVerification -> EmailVerificationContent(
                    email = authState.email,
                    state = state,
                    actions = actions
                )
                is AuthState.Authenticated -> Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(stringResource(R.string.auth_signed_in_as, authState.session.user.email))
                    OutlinedButton(
                        onClick = actions.onRefreshSession,
                        enabled = !state.isLoading,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.auth_refresh_session_action)) }
                    Button(
                        onClick = actions.onSignOut,
                        enabled = !state.isLoading,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.auth_sign_out_action)) }
                    state.error?.let { Text(stringResource(authErrorMessageRes(it))) }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.EmailVerificationContent(
    email: String,
    state: AuthUiState,
    actions: AuthScreenActions
) {
    val shake = remember { Animatable(0f) }
    LaunchedEffect(state.verificationErrorSequence) {
        if (state.verificationErrorSequence > 0) {
            listOf(12f, -12f, 8f, -8f, 0f).forEach { value ->
                shake.animateTo(value, animationSpec = tween(45))
            }
        }
    }
    val pulse = rememberInfiniteTransition(label = "otp-envelope-pulse")
        .animateFloat(
            initialValue = 0.96f,
            targetValue = 1.04f,
            animationSpec = infiniteRepeatable(tween(1_000), RepeatMode.Reverse),
            label = "otp-envelope-scale"
        )
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(top = 24.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier.size(
                82.dp
            ).scale(if (state.verificationSuccess) 1.08f else pulse.value)
                .clip(CircleShape).background(Color(0xFFFFE7CA)),
            contentAlignment = Alignment.Center
        ) {
            Text("✉", color = Terracotta, fontSize = 38.sp)
        }
        Text(
            stringResource(R.string.auth_otp_title),
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("auth.otp.title")
        )
        Text(
            stringResource(R.string.auth_otp_sent_to, email),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
        OtpCodeInput(state, actions.onVerificationCodeChanged, shake)
        OtpStatusMessages(state)
        OtpActionButtons(state, actions)
        TextButton(onClick = actions.onReturnToSignIn, enabled = !state.isLoading) {
            Text(
                stringResource(R.string.auth_switch_to_sign_in),
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (state.verificationSuccess) {
            Text("✦  ✓  ✦", color = MaterialTheme.colorScheme.secondary, fontSize = 28.sp)
            Text(
                stringResource(R.string.auth_otp_verified),
                color = MaterialTheme.colorScheme.secondary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun OtpCodeInput(
    state: AuthUiState,
    onCodeChanged: (String) -> Unit,
    shake: Animatable<Float, *>
) {
    val codeDescription = stringResource(R.string.auth_otp_code_label)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BasicTextField(
            value = state.verificationCode,
            onValueChange = onCodeChanged,
            enabled = !state.isLoading && !state.verificationSuccess,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            cursorBrush = SolidColor(Color.Transparent),
            textStyle = TextStyle(color = Color.Transparent),
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .offset(x = shake.value.dp)
                .testTag("auth.otp.input")
                .semantics { contentDescription = codeDescription },
            decorationBox = { innerTextField ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        repeat(OTP_DIGIT_COUNT) { index -> OtpDigitCell(state, index) }
                    }
                    Box(Modifier.size(1.dp).background(Color.Transparent)) { innerTextField() }
                }
            }
        )
    }
}

@Composable
private fun OtpDigitCell(state: AuthUiState, index: Int) {
    val hasDigit = index < state.verificationCode.length
    val boxScale by animateFloatAsState(
        targetValue = if (hasDigit) 1.04f else 1f,
        animationSpec = tween(150),
        label = "otp-digit-pop-$index"
    )
    val borderColor = when {
        state.verificationSuccess -> MaterialTheme.colorScheme.secondary
        state.error == AuthError.InvalidVerificationCode -> MaterialTheme.colorScheme.error
        index == state.verificationCode.length -> Amber
        else -> MaterialTheme.colorScheme.outline
    }
    val value = state.verificationCode.getOrNull(index)?.toString().orEmpty()
        .ifEmpty { if (index == state.verificationCode.length) "•" else "" }
    Box(
        modifier = Modifier
            .size(width = 40.dp, height = 58.dp)
            .scale(boxScale)
            .clip(RoundedCornerShape(13.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.5.dp, borderColor, RoundedCornerShape(13.dp))
            .testTag("auth.otp.digit.$index"),
        contentAlignment = Alignment.Center
    ) {
        Text(
            value,
            color = if (hasDigit) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            fontWeight = FontWeight.Bold,
            fontSize = 21.sp
        )
    }
}

@Composable
private fun OtpStatusMessages(state: AuthUiState) {
    state.error?.let { error ->
        Text(
            stringResource(authErrorMessageRes(error)),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().testTag("auth.otp.error")
        )
    }
    if (state.resendConfirmationVisible) {
        Text(
            stringResource(R.string.auth_otp_resend_sent),
            color = MaterialTheme.colorScheme.secondary,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun OtpActionButtons(state: AuthUiState, actions: AuthScreenActions) {
    Button(
        onClick = actions.onVerifyEmailOtp,
        enabled = !state.isLoading && !state.verificationSuccess,
        modifier = Modifier.fillMaxWidth().height(54.dp),
        shape = RoundedCornerShape(28.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = Espresso)
    ) {
        if (state.isLoading) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
        } else if (state.verificationSuccess) {
            Text("✓", fontSize = 23.sp, fontWeight = FontWeight.Bold)
        } else {
            Text(stringResource(R.string.auth_otp_verify), fontWeight = FontWeight.Bold)
        }
    }
    TextButton(
        onClick = actions.onResendVerification,
        enabled = state.resendCooldownSeconds == 0 && !state.isLoading &&
            !state.isResendingVerification && !state.verificationSuccess,
        modifier = Modifier.testTag("auth.otp.resend")
    ) {
        val label = when {
            state.isResendingVerification -> stringResource(R.string.auth_otp_resending)
            state.resendCooldownSeconds > 0 -> stringResource(
                R.string.auth_otp_resend_countdown,
                state.resendCooldownSeconds
            )
            else -> stringResource(R.string.auth_otp_resend)
        }
        Text(label, color = MaterialTheme.colorScheme.primary)
    }
}

private const val OTP_DIGIT_COUNT = 6

@Composable
private fun AuthHeroHeader(isDarkTheme: Boolean, onToggleTheme: () -> Unit) {
    val themeToggleDescription = stringResource(R.string.auth_theme_toggle) + ": " + stringResource(
        if (isDarkTheme) R.string.auth_theme_light else R.string.auth_theme_dark
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Espresso,
        shape = RoundedCornerShape(bottomStart = 30.dp, bottomEnd = 30.dp),
        shadowElevation = 5.dp
    ) {
        Column(
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(color = Amber, shape = CircleShape, modifier = Modifier.size(34.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            "US",
                            color = Espresso,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
                Spacer(Modifier.width(9.dp))
                Text(
                    stringResource(R.string.app_name),
                    color = Cream,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.weight(1f))
                Surface(
                    color = Color.Transparent,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, Color(0xFF654A38)),
                    modifier = Modifier
                        .size(38.dp)
                        .clickable(onClick = onToggleTheme)
                        .semantics {
                            contentDescription = themeToggleDescription
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(if (isDarkTheme) "☼" else "☾", color = Amber, fontSize = 19.sp)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                stringResource(R.string.auth_headline_first),
                color = Cream,
                fontFamily = MaterialTheme.typography.headlineSmall.fontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                modifier = Modifier.testTag("auth.headline.first")
            )
            Text(
                stringResource(R.string.auth_headline_second),
                color = Amber,
                fontFamily = MaterialTheme.typography.headlineSmall.fontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                modifier = Modifier.testTag("auth.headline.second")
            )
            Spacer(Modifier.height(13.dp))
            Image(
                painter = painterResource(R.drawable.login_hero),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(144.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, Color(0xFF523B2E), RoundedCornerShape(16.dp))
                    .testTag("auth.hero.image"),
                contentScale = ContentScale.Crop
            )
        }
    }
}

@Composable
private fun AuthFormContent(state: AuthUiState, actions: AuthScreenActions) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        AuthModeTabs(state.mode, actions.onModeChanged, !state.isLoading)
        if (state.mode == AuthFormMode.SIGN_UP) {
            AuthInputField(
                state = state,
                actions = actions,
                label = stringResource(R.string.auth_name_label),
                value = state.displayName,
                placeholder = stringResource(R.string.auth_name_placeholder),
                onValueChange = actions.onDisplayNameChanged,
                enabled = !state.isLoading,
                keyboardType = KeyboardType.Text,
                testTag = "auth.name"
            )
        }
        AuthInputField(
            state = state,
            actions = actions,
            label = stringResource(R.string.auth_email_label),
            value = state.email,
            placeholder = stringResource(R.string.auth_email_placeholder),
            onValueChange = actions.onEmailChanged,
            enabled = !state.isLoading,
            keyboardType = KeyboardType.Email
        )
        AuthInputField(
            state = state,
            actions = actions,
            label = stringResource(R.string.auth_password_label),
            value = state.password,
            placeholder = stringResource(R.string.auth_password_placeholder),
            onValueChange = actions.onPasswordChanged,
            enabled = !state.isLoading,
            isPassword = true,
            trailingText = stringResource(R.string.auth_password_visibility),
            keyboardType = KeyboardType.Password,
            headerAction = if (state.mode == AuthFormMode.SIGN_IN) {
                stringResource(R.string.auth_forgot_password)
            } else {
                null
            },
            testTag = "auth.password"
        )
        if (state.mode == AuthFormMode.SIGN_UP) {
            AuthInputField(
                state = state,
                actions = actions,
                label = stringResource(R.string.auth_password_confirm_label),
                value = state.passwordConfirmation,
                placeholder = stringResource(R.string.auth_password_confirm_placeholder),
                onValueChange = actions.onPasswordConfirmationChanged,
                enabled = !state.isLoading,
                isPassword = true,
                trailingText = stringResource(R.string.auth_password_visibility),
                keyboardType = KeyboardType.Password,
                testTag = "auth.password.confirm"
            )
        }
        Button(
            onClick = actions.onSubmitEmailAuth,
            enabled = !state.isLoading,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(28.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = Espresso)
        ) {
            Text(
                text = stringResource(
                    if (state.mode == AuthFormMode.SIGN_IN) {
                        R.string.auth_sign_in_action
                    } else {
                        R.string.auth_sign_up_action
                    }
                ),
                modifier = Modifier.weight(1f),
                fontWeight = FontWeight.Bold
            )
            Text("→", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        OutlinedButton(
            onClick = actions.onGoogleSignInRequested,
            enabled = false,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, FieldOutline)
        ) { Text(stringResource(R.string.auth_google_action)) }
    }
}

@Composable
private fun AuthModeTabs(
    mode: AuthFormMode,
    onModeChanged: (AuthFormMode) -> Unit,
    enabled: Boolean
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(4.dp)) {
            AuthModeTab(
                text = stringResource(R.string.auth_switch_to_sign_in_tab),
                selected = mode == AuthFormMode.SIGN_IN,
                enabled = enabled,
                modifier = Modifier.weight(1f).testTag("auth.tab.signIn"),
                onClick = { onModeChanged(AuthFormMode.SIGN_IN) }
            )
            AuthModeTab(
                text = stringResource(R.string.auth_switch_to_sign_up_tab),
                selected = mode == AuthFormMode.SIGN_UP,
                enabled = enabled,
                modifier = Modifier.weight(1f).testTag("auth.tab.signUp"),
                onClick = { onModeChanged(AuthFormMode.SIGN_UP) }
            )
        }
    }
}

@Composable
private fun AuthModeTab(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val color by animateColorAsState(
        if (selected) {
            MaterialTheme.colorScheme.surface
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        label = "auth-tab-color"
    )
    Surface(
        modifier = modifier.height(42.dp).clickable(enabled = enabled, onClick = onClick),
        color = color,
        shape = RoundedCornerShape(24.dp),
        shadowElevation = if (selected) 1.dp else 0.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
@Suppress("LongParameterList", "CyclomaticComplexMethod")
private fun AuthInputField(
    state: AuthUiState,
    actions: AuthScreenActions,
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    keyboardType: KeyboardType,
    isPassword: Boolean = false,
    trailingText: String? = null,
    headerAction: String? = null,
    testTag: String? = null
) {
    var passwordVisible by remember(value.isEmpty(), isPassword) { mutableStateOf(false) }
    val passwordBorderColor by animateColorAsState(
        targetValue = when {
            isPassword && state.passwordSuccess -> Color(0xFF4E7A51)
            isPassword && state.error == AuthError.InvalidCredentials && value.isNotEmpty() ->
                MaterialTheme.colorScheme.error
            isPassword && value.isNotEmpty() -> Amber
            else -> MaterialTheme.colorScheme.outline
        },
        animationSpec = tween(180),
        label = "password-field-border"
    )
    val showPasswordVisibility =
        isPassword && trailingText != null && value.isNotEmpty() && !state.passwordSuccess
    val showPlainPassword = isPassword && passwordVisible && !state.passwordSuccess
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.weight(1f))
            if (headerAction != null) {
                Text(
                    headerAction,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.testTag("auth.password.recovery.unavailable")
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    1.dp,
                    if (isPassword) passwordBorderColor else MaterialTheme.colorScheme.outline,
                    RoundedCornerShape(18.dp)
                )
                .padding(horizontal = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                visualTransformation = if (isPassword && !showPlainPassword) {
                    PasswordVisualTransformation()
                } else {
                    VisualTransformation.None
                },
                cursorBrush = authCursorBrush(
                    isPassword = isPassword,
                    hasText = value.isNotEmpty(),
                    passwordVisible = showPlainPassword,
                    passwordSuccess = state.passwordSuccess,
                    cursorColor = MaterialTheme.colorScheme.onSurface
                ),
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = if (isPassword && !showPlainPassword) {
                        Color.Transparent
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                ),
                modifier = Modifier.weight(1f).then(
                    if (testTag != null) Modifier.testTag(testTag) else Modifier
                ),
                decorationBox = { innerTextField ->
                    if (isPassword) {
                        PasswordFieldDecoration(
                            field = PasswordFieldData(
                                value = value,
                                passwordVisible = showPlainPassword,
                                state = state,
                                tagPrefix = testTag ?: "auth.password",
                                placeholder = placeholder
                            ),
                            innerTextField = innerTextField,
                            onFailureAnimationComplete = actions.onPasswordErrorAnimationComplete
                        )
                    } else {
                        Box(Modifier.fillMaxSize()) {
                            if (value.isEmpty()) {
                                Text(
                                    placeholder,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            innerTextField()
                        }
                    }
                }
            )
            if (isPassword && trailingText != null) {
                AnimatedVisibility(
                    visible = showPasswordVisibility,
                    enter = fadeIn(tween(140)) + scaleIn(tween(140)),
                    modifier = Modifier.padding(start = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("${testTag ?: "auth.password"}.visibility")
                            .clickable { passwordVisible = !passwordVisible }
                            .semantics { contentDescription = trailingText.orEmpty() },
                        contentAlignment = Alignment.Center
                    ) {
                        PasswordVisibilityIcon(
                            isVisible = passwordVisible,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PasswordVisibilityIcon(isVisible: Boolean, tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        val scale = size.minDimension / 24f
        val eye = Path().apply {
            moveTo(2.5f * scale, 12f * scale)
            cubicTo(5f * scale, 7.5f * scale, 8.3f * scale, 5f * scale, 12f * scale, 5f * scale)
            cubicTo(
                15.7f * scale,
                5f * scale,
                19f * scale,
                7.5f * scale,
                21.5f * scale,
                12f * scale
            )
            cubicTo(
                19f * scale,
                16.5f * scale,
                15.7f * scale,
                19f * scale,
                12f * scale,
                19f * scale
            )
            cubicTo(8.3f * scale, 19f * scale, 5f * scale, 16.5f * scale, 2.5f * scale, 12f * scale)
            close()
        }
        drawPath(
            path = eye,
            color = tint,
            style = Stroke(width = 1.8f * scale, cap = StrokeCap.Round)
        )
        if (isVisible) {
            drawCircle(
                color = tint,
                radius = 2.3f * scale,
                center = Offset(12f * scale, 12f * scale)
            )
        } else {
            drawLine(
                color = tint,
                start = Offset(4f * scale, 4f * scale),
                end = Offset(20f * scale, 20f * scale),
                strokeWidth = 1.8f * scale,
                cap = StrokeCap.Round
            )
        }
    }
}

private data class PasswordFieldData(
    val value: String,
    val passwordVisible: Boolean,
    val state: AuthUiState,
    val tagPrefix: String,
    val placeholder: String
)

@Composable
private fun PasswordFieldDecoration(
    field: PasswordFieldData,
    innerTextField: @Composable () -> Unit,
    onFailureAnimationComplete: () -> Unit
) {
    val value = field.value
    val passwordVisible = field.passwordVisible
    val state = field.state
    val tagPrefix = field.tagPrefix
    val placeholder = field.placeholder
    val failureProgress = remember { Animatable(0f) }
    LaunchedEffect(state.passwordErrorSequence, value) {
        if (shouldAnimatePasswordFailure(field)) {
            failureProgress.snapTo(0f)
            failureProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(380, easing = FastOutSlowInEasing)
            )
            onFailureAnimationComplete()
        } else {
            failureProgress.snapTo(0f)
        }
    }
    val mergeProgress by animateFloatAsState(
        targetValue = if (state.passwordSuccess) 1f else 0f,
        animationSpec = tween(360, easing = FastOutSlowInEasing),
        label = "password-balls-merge"
    )
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val ballColors = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) {
        listOf(
            MaterialTheme.colorScheme.onSurface,
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
    } else {
        listOf(Color(0xFF6D4C38), Espresso, Color(0xFF1A0F0A))
    }
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().height(28.dp).testTag("$tagPrefix.balls"),
        contentAlignment = Alignment.CenterStart
    ) {
        if (passwordVisible && !state.passwordSuccess) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = failureProgress.value * 18.dp.toPx()
                        alpha = 1f - failureProgress.value
                    }
                    .testTag("$tagPrefix.visible.text"),
                contentAlignment = Alignment.CenterStart
            ) {
                innerTextField()
            }
        } else {
            if (value.isEmpty()) {
                Text(
                    placeholder,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (value.isNotEmpty()) {
                val dotSize = 8.dp
                val dotGap = 4.dp
                val fieldWidthPx = constraints.maxWidth.toFloat()
                val density = LocalDensity.current
                Row(
                    modifier = Modifier.padding(start = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(dotGap),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    value.forEachIndexed { index, _ ->
                        val initialCenter = with(density) {
                            (4.dp + (dotSize + dotGap) * index + dotSize / 2).toPx()
                        }
                        val targetX = fieldWidthPx / 2f - initialCenter
                        val successFade = if (mergeProgress > 0.82f) {
                            ((1f - mergeProgress) / 0.18f).coerceIn(0f, 1f)
                        } else {
                            1f
                        }
                        val pulse = 1f + 0.28f * kotlin.math.sin(mergeProgress * Math.PI).toFloat()
                        Box(
                            modifier = Modifier
                                .size(dotSize)
                                .graphicsLayer {
                                    translationX = targetX * mergeProgress * if (isRtl) -1f else 1f
                                    translationY = failureProgress.value * 18.dp.toPx()
                                    scaleX = pulse
                                    scaleY = pulse
                                    alpha = (1f - failureProgress.value) * successFade
                                }
                                .background(
                                    brush = Brush.radialGradient(
                                        colors = ballColors
                                    ),
                                    shape = CircleShape
                                )
                                .testTag("$tagPrefix.ball.$index")
                        )
                    }
                }
            }
            Box(Modifier.fillMaxSize()) { innerTextField() }
        }
        if (state.passwordSuccess) {
            AnimatedVisibility(
                visible = mergeProgress >= 0.78f,
                modifier = Modifier.align(Alignment.Center).testTag("auth.password.success"),
                enter = fadeIn(tween(120)) + scaleIn(tween(220))
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .background(Color(0xFF4E7A51), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text("✓", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private fun shouldAnimatePasswordFailure(field: PasswordFieldData): Boolean =
    field.value.isNotEmpty() && field.state.passwordErrorSequence > 0 &&
        field.state.error == AuthError.InvalidCredentials

@Composable
private fun PrivacyFooter() {
    Text(
        stringResource(R.string.auth_privacy_footer),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelSmall,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp)
    )
}
