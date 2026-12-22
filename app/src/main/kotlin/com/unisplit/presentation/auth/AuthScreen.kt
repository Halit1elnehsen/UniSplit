@file:Suppress(
    "FunctionNaming",
    "LongMethod",
    "MagicNumber",
    "MaxLineLength",
    "TooManyFunctions",
    "ktlint:standard:function-naming"
)

package com.unisplit.presentation.auth

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusEvent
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.unisplit.R
import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthState
import com.unisplit.presentation.uifidelity.components.UniSplitIcons
import com.unisplit.presentation.uifidelity.theme.DarkExtendedColors
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val Espresso = Color(0xFF2E1E16)
private val DarkPageBg = Color(0xFF231711)
private val WarmHeroLight = Color(0xFFF3E8D8)
private val PillSurfaceLight = Color(0xFFFEFCF9)
private val Cream = Color(0xFFFDF7EE)
private val Amber = Color(0xFFE89B4F)
private val WarmRust = Color(0xFFB85A21)
private val Terracotta = Color(0xFFB84B1E)
private val FieldOutline = Color(0xFFDFCBB2)
private val DarkOutline = Color(0xFF5E4436)
private val OtpHaloOuterLight = Color(0xFFFBEEDE)
private val OtpHaloInnerLight = Color(0xFFF6DEC1)
private val OtpHaloOuterDark = Color(0xFF352216)
private val OtpHaloInnerDark = Color(0xFF583A21)
private const val PASSWORD_PLACEHOLDER_REVEAL_FRACTION = 0.36f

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
    val resolvedDarkTheme = isDarkTheme || MaterialTheme.colorScheme.background.luminance() < 0.5f
    AuthBackHandler(state = state, actions = actions)
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when (val authState = state.authState) {
                AuthState.Loading -> {
                    AuthHeroHeader(resolvedDarkTheme, onToggleTheme)
                    Box(
                        Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator() }
                }
                AuthState.Unauthenticated -> Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AuthHeroHeader(resolvedDarkTheme, onToggleTheme)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .padding(top = if (resolvedDarkTheme) 20.dp else 14.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (state.passwordResetStep != PasswordResetStep.NONE) {
                            PasswordResetContent(state, actions, resolvedDarkTheme)
                        } else {
                            AuthFormContent(state, actions, resolvedDarkTheme)
                        }
                        PrivacyFooter()
                    }
                }
                is AuthState.AwaitingEmailVerification -> EmailVerificationContent(
                    email = authState.email,
                    state = state,
                    actions = actions,
                    isDarkTheme = resolvedDarkTheme,
                    onToggleTheme = onToggleTheme
                )
                is AuthState.Authenticated -> {
                    AuthHeroHeader(resolvedDarkTheme, onToggleTheme)
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            stringResource(R.string.auth_signed_in_as, authState.session.user.email)
                        )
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
}

@Composable
private fun AuthBackHandler(state: AuthUiState, actions: AuthScreenActions) {
    val handleBack = state.authState is AuthState.AwaitingEmailVerification ||
        (
            state.authState is AuthState.Unauthenticated &&
                (
                    state.mode == AuthFormMode.SIGN_UP ||
                        state.passwordResetStep != PasswordResetStep.NONE
                    )
            )
    BackHandler(enabled = handleBack) {
        if (!state.isLoading) {
            when (state.authState) {
                is AuthState.AwaitingEmailVerification -> actions.onReturnToSignIn()
                AuthState.Unauthenticated -> {
                    when {
                        state.passwordResetStep != PasswordResetStep.NONE ->
                            actions.onCancelPasswordReset()
                        state.mode == AuthFormMode.SIGN_UP ->
                            actions.onModeChanged(AuthFormMode.SIGN_IN)
                    }
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun ColumnScope.EmailVerificationContent(
    email: String,
    state: AuthUiState,
    actions: AuthScreenActions,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit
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
    val outerHalo = if (isDarkTheme) OtpHaloOuterDark else OtpHaloOuterLight
    val innerHalo = if (isDarkTheme) OtpHaloInnerDark else OtpHaloInnerLight
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(top = 12.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = !state.isLoading, onClick = actions.onReturnToSignIn)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "←",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    stringResource(R.string.auth_switch_to_sign_in),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge
                )
            }
            Spacer(Modifier.weight(1f))
            AuthThemeTogglePill(isDarkTheme = isDarkTheme, onToggleTheme = onToggleTheme)
        }
        Spacer(Modifier.height(if (isDarkTheme) 142.dp else 48.dp))
        Box(
            modifier = Modifier
                .size(if (isDarkTheme) 152.dp else 124.dp)
                .scale(if (state.verificationSuccess) 1.08f else pulse.value)
                .clip(CircleShape)
                .background(outerHalo),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(if (isDarkTheme) 96.dp else 82.dp)
                    .clip(CircleShape)
                    .background(innerHalo),
                contentAlignment = Alignment.Center
            ) {
                OtpEnvelopeIcon(
                    flapColor = if (isDarkTheme) Cream else Espresso
                )
            }
        }
        Spacer(Modifier.height(if (isDarkTheme) 0.dp else 20.dp))
        Text(
            stringResource(R.string.auth_otp_title),
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.headlineSmall,
            fontSize = if (isDarkTheme) 20.sp else 24.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("auth.otp.title")
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.auth_otp_sent_to, email),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        OtpCodeInput(state, actions.onVerificationCodeChanged, shake)
        Spacer(Modifier.height(12.dp))
        OtpStatusMessages(state)
        Spacer(Modifier.height(16.dp))
        OtpActionButtons(state, actions, isDarkTheme)
        if (state.verificationSuccess) {
            Spacer(Modifier.height(14.dp))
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
private fun OtpEnvelopeIcon(flapColor: Color) {
    Canvas(modifier = Modifier.size(width = 42.dp, height = 32.dp)) {
        val corner = 6.dp.toPx()
        drawRoundRect(
            color = Amber,
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner, corner)
        )
        val flap = Path().apply {
            moveTo(2.dp.toPx(), 4.dp.toPx())
            lineTo(size.width / 2f, size.height * 0.56f)
            lineTo(size.width - 2.dp.toPx(), 4.dp.toPx())
        }
        drawPath(
            path = flap,
            color = flapColor,
            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
        )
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
                .semantics {
                    contentDescription = codeDescription
                    contentType = ContentType.SmsOtpCode
                },
            decorationBox = { innerTextField ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(
                            8.dp,
                            Alignment.CenterHorizontally
                        )
                    ) {
                        repeat(OTP_DIGIT_COUNT) { index ->
                            OtpDigitCell(
                                state = state,
                                index = index,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .widthIn(min = 38.dp, max = 52.dp)
                            )
                        }
                    }
                    Box(Modifier.size(1.dp).background(Color.Transparent)) { innerTextField() }
                }
            }
        )
    }
}

@Composable
private fun OtpDigitCell(state: AuthUiState, index: Int, modifier: Modifier = Modifier) {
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
        modifier = modifier
            .fillMaxWidth()
            .height(58.dp)
            .scale(boxScale)
            .clip(RoundedCornerShape(15.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.5.dp, borderColor, RoundedCornerShape(15.dp))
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
private fun OtpActionButtons(state: AuthUiState, actions: AuthScreenActions, isDarkTheme: Boolean) {
    Button(
        onClick = actions.onVerifyEmailOtp,
        enabled = !state.isLoading && !state.verificationSuccess,
        modifier = Modifier.fillMaxWidth().height(if (isDarkTheme) 44.dp else 52.dp),
        shape = RoundedCornerShape(if (isDarkTheme) 16.dp else 26.dp),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 3.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = Espresso)
    ) {
        if (state.isLoading) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
        } else if (state.verificationSuccess) {
            Text("✓", fontSize = 23.sp, fontWeight = FontWeight.Bold)
        } else {
            Text(stringResource(R.string.auth_otp_verify), fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Text("→", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
    Spacer(Modifier.height(10.dp))
    val resendEnabled = state.resendCooldownSeconds == 0 && !state.isLoading &&
        !state.isResendingVerification && !state.verificationSuccess
    OutlinedButton(
        onClick = actions.onResendVerification,
        enabled = resendEnabled,
        modifier = Modifier.fillMaxWidth()
            .height(if (isDarkTheme) 38.dp else 48.dp)
            .testTag("auth.otp.resend"),
        shape = RoundedCornerShape(if (isDarkTheme) 14.dp else 24.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = MaterialTheme.colorScheme.surface,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    ) {
        val label = when {
            state.isResendingVerification -> stringResource(R.string.auth_otp_resending)
            state.resendCooldownSeconds > 0 -> stringResource(
                R.string.auth_otp_resend_countdown,
                state.resendCooldownSeconds
            )
            else -> stringResource(R.string.auth_otp_resend)
        }
        Text(
            label,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private const val OTP_DIGIT_COUNT = 6

private data class AuthHeroPalette(
    val heroBg: Color,
    val headlinePrimary: Color,
    val headlineAccent: Color,
    val pillBg: Color,
    val pillBorder: Color,
    val pillText: Color,
    val heroBorder: Color,
    val logoBadgeBg: Color,
    val themeLabelRes: Int
)

private fun authHeroPalette(isDarkTheme: Boolean): AuthHeroPalette = if (isDarkTheme) {
    AuthHeroPalette(
        heroBg = DarkExtendedColors.espressoHero,
        headlinePrimary = Cream,
        headlineAccent = Amber,
        pillBg = Color(0xFF412E24),
        pillBorder = DarkOutline,
        pillText = Cream,
        heroBorder = DarkOutline,
        logoBadgeBg = DarkPageBg,
        themeLabelRes = R.string.auth_theme_light
    )
} else {
    AuthHeroPalette(
        heroBg = WarmHeroLight,
        headlinePrimary = Espresso,
        headlineAccent = WarmRust,
        pillBg = PillSurfaceLight,
        pillBorder = FieldOutline,
        pillText = Espresso,
        heroBorder = FieldOutline,
        logoBadgeBg = Espresso,
        themeLabelRes = R.string.auth_theme_dark
    )
}

private data class AuthHeroMetrics(
    val top: Dp,
    val bottom: Dp,
    val badge: Dp,
    val logo: Dp,
    val brandGap: Dp,
    val togglePadding: Dp,
    val headlineLineHeight: TextUnit,
    val imageHeight: Dp,
    val imageRadius: Dp
)

private val DarkAuthHeroMetrics = AuthHeroMetrics(
    top = 16.dp,
    bottom = 20.dp,
    badge = 28.dp,
    logo = 24.dp,
    brandGap = 8.dp,
    togglePadding = 4.dp,
    headlineLineHeight = 28.sp,
    imageHeight = 144.dp,
    imageRadius = 16.dp
)

private val LightAuthHeroMetrics = AuthHeroMetrics(
    top = 12.dp,
    bottom = 18.dp,
    badge = 38.dp,
    logo = 28.dp,
    brandGap = 10.dp,
    togglePadding = 7.dp,
    headlineLineHeight = 29.sp,
    imageHeight = 140.dp,
    imageRadius = 18.dp
)

@Composable
private fun AuthThemeTogglePill(isDarkTheme: Boolean, onToggleTheme: () -> Unit) {
    val palette = authHeroPalette(isDarkTheme)
    val metrics = if (isDarkTheme) DarkAuthHeroMetrics else LightAuthHeroMetrics
    val themeToggleDescription = stringResource(R.string.auth_theme_toggle) + ": " +
        stringResource(palette.themeLabelRes)
    Surface(
        color = palette.pillBg,
        shape = CircleShape,
        border = BorderStroke(1.dp, palette.pillBorder),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onToggleTheme)
            .testTag("auth.theme.toggle")
            .semantics {
                contentDescription = themeToggleDescription
            }
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = 12.dp,
                vertical = metrics.togglePadding
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (isDarkTheme) {
                Icon(
                    UniSplitIcons.Sun,
                    contentDescription = null,
                    tint = palette.pillText,
                    modifier = Modifier.size(13.dp).testTag("auth.theme.sun")
                )
            } else {
                Text("☾", color = palette.pillText, fontSize = 14.sp)
            }
            Text(
                text = stringResource(palette.themeLabelRes),
                color = palette.pillText,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun AuthHeroHeader(isDarkTheme: Boolean, onToggleTheme: () -> Unit) {
    val palette = authHeroPalette(isDarkTheme)
    val metrics = if (isDarkTheme) DarkAuthHeroMetrics else LightAuthHeroMetrics
    val imageShape = RoundedCornerShape(metrics.imageRadius)
    val appName = stringResource(R.string.app_name)
    val styledBrandName = buildAnnotatedString {
        if (appName == "UniSplit") {
            withStyle(SpanStyle(color = palette.headlinePrimary, fontWeight = FontWeight.Bold)) {
                append("Uni")
            }
            withStyle(SpanStyle(color = palette.headlineAccent, fontWeight = FontWeight.Bold)) {
                append("Split")
            }
        } else {
            withStyle(SpanStyle(color = palette.headlinePrimary, fontWeight = FontWeight.Bold)) {
                append(appName)
            }
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("auth.hero.header"),
        color = palette.heroBg,
        shape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp),
        shadowElevation = if (isDarkTheme) 0.dp else 3.dp
    ) {
        Column(
            modifier = Modifier
                .statusBarsPadding()
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = metrics.top,
                    bottom = metrics.bottom
                )
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(metrics.badge)
                        .clip(CircleShape)
                        .background(palette.logoBadgeBg)
                        .then(
                            if (isDarkTheme) {
                                Modifier.border(1.dp, DarkOutline, CircleShape)
                            } else {
                                Modifier
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.unisplit_mark_dark),
                        contentDescription = null,
                        modifier = Modifier.size(metrics.logo).testTag("auth.brand.logo")
                    )
                }
                Spacer(Modifier.width(metrics.brandGap))
                Text(
                    text = styledBrandName,
                    style = if (isDarkTheme) {
                        MaterialTheme.typography.labelLarge
                    } else {
                        MaterialTheme.typography.titleLarge
                    },
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.weight(1f))
                AuthThemeTogglePill(isDarkTheme = isDarkTheme, onToggleTheme = onToggleTheme)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.auth_headline_first),
                color = palette.headlinePrimary,
                fontFamily = MaterialTheme.typography.headlineSmall.fontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                lineHeight = metrics.headlineLineHeight,
                modifier = Modifier.testTag("auth.headline.first")
            )
            Text(
                stringResource(R.string.auth_headline_second),
                color = palette.headlineAccent,
                fontFamily = MaterialTheme.typography.headlineSmall.fontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                lineHeight = metrics.headlineLineHeight,
                modifier = Modifier.testTag("auth.headline.second")
            )
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(metrics.imageHeight)
                    .clip(imageShape)
                    .border(1.dp, palette.heroBorder, imageShape)
            ) {
                Image(
                    painter = painterResource(R.drawable.login_hero),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("auth.hero.image"),
                    contentScale = ContentScale.Crop
                )
            }
        }
    }
}

@Composable
@Suppress("CyclomaticComplexMethod")
private fun AuthFormContent(state: AuthUiState, actions: AuthScreenActions, isDarkTheme: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AuthModeTabs(state.mode, actions.onModeChanged, !state.isLoading, isDarkTheme)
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
                imeAction = ImeAction.Next,
                autofillContentType = ContentType.PersonFullName,
                isDarkTheme = isDarkTheme,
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
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Next,
            autofillContentType = ContentType.EmailAddress,
            isDarkTheme = isDarkTheme,
            testTag = "auth.email"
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
            imeAction = if (state.mode == AuthFormMode.SIGN_UP) ImeAction.Next else ImeAction.Done,
            autofillContentType = if (state.mode == AuthFormMode.SIGN_UP) {
                ContentType.NewPassword
            } else {
                ContentType.Password
            },
            headerAction = if (state.mode == AuthFormMode.SIGN_IN) {
                stringResource(R.string.auth_forgot_password)
            } else {
                null
            },
            onHeaderActionClick = if (state.mode == AuthFormMode.SIGN_IN) {
                actions.onForgotPasswordClicked
            } else {
                null
            },
            isDarkTheme = isDarkTheme,
            testTag = "auth.password"
        )
        if (state.passwordResetSuccessNotice && state.mode == AuthFormMode.SIGN_IN) {
            Text(
                text = stringResource(R.string.auth_reset_success_notice),
                color = Color(0xFF4E7A51),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().testTag("auth.reset.successNotice")
            )
        }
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
                imeAction = ImeAction.Done,
                autofillContentType = ContentType.NewPassword,
                isDarkTheme = isDarkTheme,
                testTag = "auth.password.confirm"
            )
        }
        AuthFormMessage(state.error, state.mode == AuthFormMode.SIGN_IN)
        Button(
            onClick = actions.onSubmitEmailAuth,
            enabled = !state.isLoading,
            modifier = Modifier.fillMaxWidth().height(if (isDarkTheme) 40.dp else 52.dp)
                .testTag("auth.submit"),
            shape = RoundedCornerShape(if (isDarkTheme) 20.dp else 26.dp),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 3.dp),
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
                modifier = Modifier.weight(1f).padding(start = 4.dp),
                fontWeight = FontWeight.Bold
            )
            Text("→", fontSize = 19.sp, fontWeight = FontWeight.Bold)
        }
        OutlinedButton(
            onClick = actions.onGoogleSignInRequested,
            enabled = !state.isLoading && state.isGoogleSignInConfigured,
            modifier = Modifier.fillMaxWidth().height(if (isDarkTheme) 38.dp else 48.dp),
            shape = RoundedCornerShape(if (isDarkTheme) 19.dp else 24.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                disabledContainerColor = MaterialTheme.colorScheme.surface,
                disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
            )
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "G",
                    color = MaterialTheme.colorScheme.surface,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.auth_google_action),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AuthFormMessage(error: AuthError?, reserveSpace: Boolean) {
    if (error == null && !reserveSpace) return
    Text(
        text = stringResource(authErrorMessageRes(error ?: AuthError.InvalidCredentials)),
        color = if (error != null) MaterialTheme.colorScheme.error else Color.Transparent,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.fillMaxWidth().then(
            if (error != null) Modifier else Modifier.clearAndSetSemantics {}
        )
    )
}

@Composable
private fun AuthModeTabs(
    mode: AuthFormMode,
    onModeChanged: (AuthFormMode) -> Unit,
    enabled: Boolean,
    isDarkTheme: Boolean
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(if (isDarkTheme) 20.dp else 28.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        val tabHeight = if (isDarkTheme) 32.dp else 42.dp
        Row(Modifier.padding(4.dp)) {
            AuthModeTab(
                text = stringResource(R.string.auth_switch_to_sign_in_tab),
                selected = mode == AuthFormMode.SIGN_IN,
                enabled = enabled,
                modifier = Modifier.weight(1f).height(tabHeight).testTag("auth.tab.signIn"),
                onClick = { onModeChanged(AuthFormMode.SIGN_IN) }
            )
            AuthModeTab(
                text = stringResource(R.string.auth_switch_to_sign_up_tab),
                selected = mode == AuthFormMode.SIGN_UP,
                enabled = enabled,
                modifier = Modifier.weight(1f).height(tabHeight).testTag("auth.tab.signUp"),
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
            Color.Transparent
        },
        label = "auth-tab-color"
    )
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .clickable(enabled = enabled, onClick = onClick),
        color = color,
        shape = RoundedCornerShape(22.dp),
        shadowElevation = if (selected) 1.dp else 0.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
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
    imeAction: ImeAction = ImeAction.Next,
    autofillContentType: ContentType? = null,
    isPassword: Boolean = false,
    trailingText: String? = null,
    headerAction: String? = null,
    onHeaderActionClick: (() -> Unit)? = null,
    isDarkTheme: Boolean = false,
    testTag: String? = null
) {
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val focusScope = rememberCoroutineScope()
    var passwordVisible by remember(value.isEmpty(), isPassword) { mutableStateOf(false) }
    val passwordBorderColor by animateColorAsState(
        targetValue = when {
            isPassword && state.passwordSuccess -> Color(0xFF4E7A51)
            isPassword && value.isNotEmpty() -> Amber
            else -> MaterialTheme.colorScheme.outline
        },
        animationSpec = tween(180),
        label = "password-field-border"
    )
    val showPasswordVisibility =
        isPassword && trailingText != null && value.isNotEmpty() && !state.passwordSuccess
    val showPlainPassword = isPassword && passwordVisible && !state.passwordSuccess
    val failureProgress = if (testTag == "auth.password" && state.failedPasswordLength > 0) {
        val progress = remember { Animatable(0f) }
        LaunchedEffect(state.failedPasswordLength) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(durationMillis = 880, easing = LinearEasing))
            actions.onPasswordErrorAnimationComplete()
        }
        progress.asState()
    } else {
        null
    }
    val showPasswordPlaceholder by remember(failureProgress) {
        derivedStateOf {
            (failureProgress?.value ?: 1f) >= PASSWORD_PLACEHOLDER_REVEAL_FRACTION
        }
    }
    val fieldHeight = if (isDarkTheme) 38.dp else 50.dp
    val fieldShape = RoundedCornerShape(fieldHeight / 2)
    Column(
        modifier = Modifier.bringIntoViewRequester(bringIntoViewRequester),
        verticalArrangement = Arrangement.spacedBy(if (isDarkTheme) 4.dp else 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = if (isDarkTheme) {
                    MaterialTheme.typography.labelMedium
                } else {
                    MaterialTheme.typography.labelLarge
                },
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.weight(1f))
            if (headerAction != null) {
                Text(
                    headerAction,
                    color = if (isDarkTheme) MaterialTheme.colorScheme.primary else Terracotta,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(
                            enabled = enabled && onHeaderActionClick != null,
                            onClick = { onHeaderActionClick?.invoke() }
                        )
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                        .testTag("auth.forgotPassword")
                )
            }
        }
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(fieldHeight)
                    .background(MaterialTheme.colorScheme.surface, fieldShape)
                    .border(
                        1.dp,
                        if (isPassword) passwordBorderColor else MaterialTheme.colorScheme.outline,
                        fieldShape
                    )
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = keyboardType,
                        autoCorrectEnabled = keyboardType == KeyboardType.Text,
                        imeAction = imeAction
                    ),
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
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .onFocusEvent { focusState ->
                            if (focusState.isFocused) {
                                focusScope.launch { bringIntoViewRequester.bringIntoView() }
                            }
                        }
                        .semantics {
                            autofillContentType?.let { contentType = it }
                        }
                        .then(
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
                                    placeholder = placeholder.takeIf { showPasswordPlaceholder }
                                ),
                                innerTextField = innerTextField
                            )
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (value.isEmpty()) {
                                    Text(
                                        placeholder,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                            alpha = 0.72f
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                innerTextField()
                            }
                        }
                    }
                )
                if (showPasswordVisibility) {
                    AnimatedVisibility(
                        visible = true,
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
            if (failureProgress != null) {
                PasswordFailureMotion(
                    state.failedPasswordLength,
                    testTag.orEmpty(),
                    failureProgress,
                    Modifier.matchParentSize().padding(horizontal = 10.dp)
                )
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
    val placeholder: String?
)

@Composable
private fun PasswordFieldDecoration(
    field: PasswordFieldData,
    innerTextField: @Composable () -> Unit
) {
    val value = field.value
    val passwordVisible = field.passwordVisible
    val state = field.state
    val tagPrefix = field.tagPrefix
    val placeholder = field.placeholder
    val mergeProgress by animateFloatAsState(
        targetValue = if (state.passwordSuccess) 1f else 0f,
        animationSpec = tween(360, easing = FastOutSlowInEasing),
        label = "password-balls-merge"
    )
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val ballColors = passwordBallColors()
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().testTag("$tagPrefix.balls"),
        contentAlignment = Alignment.CenterStart
    ) {
        if (passwordVisible && !state.passwordSuccess) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("$tagPrefix.visible.text"),
                contentAlignment = Alignment.CenterStart
            ) {
                innerTextField()
            }
        } else {
            if (value.isEmpty() && placeholder != null) {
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
                                    scaleX = pulse
                                    scaleY = pulse
                                    alpha = successFade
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
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.CenterStart
            ) { innerTextField() }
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

@Composable
private fun passwordBallColors(): List<Color> =
    if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) {
        listOf(
            MaterialTheme.colorScheme.onSurface,
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
    } else {
        listOf(Color(0xFF6D4C38), Espresso, Color(0xFF1A0F0A))
    }

@Composable
private fun PasswordFailureMotion(
    passwordLength: Int,
    tag: String,
    progress: State<Float>,
    modifier: Modifier = Modifier
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val dotColors = passwordBallColors()
    val stroke = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) {
        MaterialTheme.colorScheme.error
    } else {
        Terracotta
    }
    BoxWithConstraints(modifier) {
        val fraction = progress.value
        val tilt = (fraction / 0.24f).coerceAtMost(1f)
        val fade = ((1f - fraction) / 0.12f).coerceAtMost(1f)
        val baseline = maxHeight - 1.dp
        val rampDrop = 24.dp * tilt
        Canvas(Modifier.fillMaxSize().testTag("$tag.failure.underline")) {
            drawLine(
                color = stroke,
                start = Offset(if (rtl) size.width else 0f, baseline.toPx()),
                end = Offset(if (rtl) 0f else size.width, (baseline + rampDrop).toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
                alpha = fade
            )
        }

        val dotSize = 8.dp
        val spacing = 12.dp
        val dotCount = passwordLength.coerceAtMost(
            ((maxWidth - 20.dp) / spacing).toInt().coerceAtLeast(1)
        )
        val slide = ((fraction - 0.08f) / 0.80f).coerceIn(0f, 1f)
        val travel = (maxWidth + dotSize) * (slide * slide)
        repeat(dotCount) { index ->
            val position = index.toFloat() / (dotCount - 1).coerceAtLeast(1)
            val descent = ((fraction - (0.19f - 0.15f * position)) / 0.22f).coerceIn(0f, 1f)
            val x = 10.dp + spacing * index + travel
            val alongRamp = (x / maxWidth).coerceIn(0f, 1f)
            val initialY = (maxHeight - dotSize) / 2
            val rampY = baseline + rampDrop * alongRamp - dotSize
            val y = initialY + (rampY - initialY) * descent
            val edgeFade = ((maxWidth + dotSize - x) / 20.dp).coerceIn(0f, 1f)
            Box(
                Modifier
                    .offset { IntOffset(x.toPx().roundToInt(), y.toPx().roundToInt()) }
                    .size(dotSize)
                    .graphicsLayer { alpha = edgeFade * fade }
                    .background(Brush.radialGradient(dotColors), CircleShape)
                    .testTag("$tag.failure.ball.$index")
            )
        }
    }
}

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
