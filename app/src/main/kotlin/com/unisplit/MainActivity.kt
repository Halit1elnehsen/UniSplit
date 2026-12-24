package com.unisplit

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.unisplit.domain.auth.AuthState
import com.unisplit.presentation.account.AccountManagementViewModel
import com.unisplit.presentation.account.ProfileAccountActions
import com.unisplit.presentation.auth.AuthScreen
import com.unisplit.presentation.auth.AuthScreenActions
import com.unisplit.presentation.auth.AuthViewModel
import com.unisplit.presentation.auth.GoogleCredentialClient
import com.unisplit.presentation.auth.GoogleCredentialResult
import com.unisplit.presentation.auth.SignOutCoordinator
import com.unisplit.presentation.auth.SignOutInFlightGuard
import com.unisplit.presentation.branding.BrandSplashOverlay
import com.unisplit.presentation.dashboard.DashboardActions
import com.unisplit.presentation.dashboard.DashboardFeedback
import com.unisplit.presentation.dashboard.DashboardViewModel
import com.unisplit.presentation.expense.PendingPickSession
import com.unisplit.presentation.expense.ReceiptImageProcessor
import com.unisplit.presentation.notifications.NotificationAuthAction
import com.unisplit.presentation.notifications.NotificationDeepLink
import com.unisplit.presentation.notifications.NotificationDeliveryPolicy
import com.unisplit.presentation.notifications.NotificationNavigationTarget
import com.unisplit.presentation.notifications.NotificationSessionStore
import com.unisplit.presentation.notifications.PushNotificationManager
import com.unisplit.presentation.payment.PaymentReceiptProcessor
import com.unisplit.presentation.payment.PdfReadResult
import com.unisplit.presentation.theme.ThemePreferenceStore
import com.unisplit.presentation.uifidelity.integration.FidelityApplication
import com.unisplit.presentation.uifidelity.theme.DarkWarmScheme
import com.unisplit.presentation.uifidelity.theme.LightWarmScheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val authViewModel: AuthViewModel by viewModels()
    private val dashboardViewModel: DashboardViewModel by viewModels()
    private val accountViewModel: AccountManagementViewModel by viewModels()

    @Inject
    lateinit var pushNotificationManager: PushNotificationManager

    @Inject
    lateinit var notificationSessionStore: NotificationSessionStore

    @Inject
    lateinit var googleCredentialClient: GoogleCredentialClient

    @Inject
    lateinit var themePreferenceStore: ThemePreferenceStore

    private var pendingNotificationTarget by mutableStateOf<NotificationNavigationTarget?>(null)
    private val signOutGuard = SignOutInFlightGuard()

    private val receiptGalleryLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val session = dashboardViewModel.consumePendingPickSession()
            ?: return@registerForActivityResult
        if (uri != null) {
            processPickedReceiptUri(uri, session, deleteSourceCaptureUri = false)
        }
    }

    private val receiptCameraLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val session = dashboardViewModel.consumePendingPickSession()
            ?: return@registerForActivityResult
        val captureUri = session.cameraUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (!success) {
            ReceiptImageProcessor.deleteCaptureUriQuietly(applicationContext, captureUri)
            return@registerForActivityResult
        }
        if (captureUri == null) {
            dashboardViewModel.deliverPickedReceiptFailure(session.userId, session.formToken)
            return@registerForActivityResult
        }
        processPickedReceiptUri(captureUri, session, deleteSourceCaptureUri = true)
    }

    private val paymentPdfLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val session = dashboardViewModel.consumePendingPaymentPickSession()
            ?: return@registerForActivityResult
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val read = PaymentReceiptProcessor.readAndValidatePdf(contentResolver, uri)
                if (read is PdfReadResult.Success) {
                    val persisted = PaymentReceiptProcessor.persistDraftPdf(
                        applicationContext,
                        read.bytes
                    )
                    Triple(read, persisted, null)
                } else {
                    Triple(read, null, null)
                }
            }
            when (val result = outcome.first) {
                is PdfReadResult.Success -> dashboardViewModel.deliverPickedPaymentReceipt(
                    expectedUserId = session.userId,
                    expectedFormToken = session.formToken,
                    bytes = result.bytes,
                    fileName = result.fileName,
                    persistedFilePath = outcome.second
                )
                PdfReadResult.InvalidFormat ->
                    dashboardViewModel.deliverPickedPaymentReceiptFailure(
                        expectedUserId = session.userId,
                        expectedFormToken = session.formToken,
                        feedback = DashboardFeedback.PAYMENT_RECEIPT_INVALID_PDF
                    )
                PdfReadResult.FileTooLarge ->
                    dashboardViewModel.deliverPickedPaymentReceiptFailure(
                        expectedUserId = session.userId,
                        expectedFormToken = session.formToken,
                        feedback = DashboardFeedback.PAYMENT_RECEIPT_TOO_LARGE
                    )
                PdfReadResult.ReadFailed ->
                    dashboardViewModel.deliverPickedPaymentReceiptFailure(
                        expectedUserId = session.userId,
                        expectedFormToken = session.formToken,
                        feedback = DashboardFeedback.PAYMENT_RECEIPT_LOAD_FAILED
                    )
            }
        }
    }

    private fun processPickedReceiptUri(
        uri: Uri,
        session: PendingPickSession,
        deleteSourceCaptureUri: Boolean
    ) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val bytes = ReceiptImageProcessor.compressReceiptUri(contentResolver, uri)
                        ?: return@withContext null
                    val persistedPath = ReceiptImageProcessor.persistDraftReceipt(
                        applicationContext,
                        bytes
                    )
                    bytes to persistedPath
                } finally {
                    if (deleteSourceCaptureUri) {
                        ReceiptImageProcessor.deleteCaptureUriQuietly(applicationContext, uri)
                    }
                }
            }
            if (result != null) {
                dashboardViewModel.deliverPickedReceipt(
                    expectedUserId = session.userId,
                    expectedFormToken = session.formToken,
                    bytes = result.first,
                    contentType = "image/jpeg",
                    persistedFilePath = result.second
                )
            } else {
                dashboardViewModel.deliverPickedReceiptFailure(session.userId, session.formToken)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        NotificationDeepLink.fromIntent(intent)?.let { target ->
            pendingNotificationTarget = target
        }
    }

    @Suppress("LongMethod", "CyclomaticComplexMethod")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pushNotificationManager.ensureChannel()
        if (savedInstanceState == null) {
            pendingNotificationTarget = NotificationDeepLink.fromIntent(intent)
        }
        setContent {
            val activityScope = rememberCoroutineScope()
            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
                onResult = {}
            )
            var darkThemeOverride by rememberSaveable {
                mutableStateOf(themePreferenceStore.getDarkThemeOverride())
            }
            val brandMotionEnabled = remember {
                Settings.Global.getFloat(
                    contentResolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f
                ) > 0f
            }
            var showBrandSplash by rememberSaveable {
                mutableStateOf(brandMotionEnabled)
            }
            val isDarkTheme = darkThemeOverride ?: isSystemInDarkTheme()
            val toggleTheme: () -> Unit = {
                val next = !isDarkTheme
                darkThemeOverride = next
                themePreferenceStore.setDarkThemeOverride(next)
            }
            SideEffect {
                val barColor = if (isDarkTheme) {
                    DarkWarmScheme.background.toArgb()
                } else {
                    LightWarmScheme.background.toArgb()
                }
                @Suppress("DEPRECATION")
                window.statusBarColor = barColor
                @Suppress("DEPRECATION")
                window.navigationBarColor = barColor
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !isDarkTheme
                controller.isAppearanceLightNavigationBars = !isDarkTheme
            }
            val authState by authViewModel.state.collectAsState()
            val dashboardState by dashboardViewModel.state.collectAsState()
            val accountState by accountViewModel.state.collectAsState()
            LaunchedEffect(authState.authState) {
                when (NotificationDeliveryPolicy.authTransitionAction(authState.authState)) {
                    NotificationAuthAction.PRESERVE_PENDING -> Unit
                    NotificationAuthAction.ACTIVATE_SESSION -> {
                        val current = authState.authState as AuthState.Authenticated
                        accountViewModel.syncUser(current.session.user.id)
                        notificationSessionStore.setActiveUserId(current.session.user.id)
                        dashboardViewModel.start(
                            current.session.user.id,
                            current.session.user.email
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                this@MainActivity,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermissionLauncher.launch(
                                Manifest.permission.POST_NOTIFICATIONS
                            )
                        }
                        val token = pushNotificationManager.fetchFcmToken()
                        val pending = notificationSessionStore.getPendingUnregisterToken()
                        val resolved = dashboardViewModel.syncPushTokens(token, pending)
                        if (resolved && !pending.isNullOrBlank()) {
                            notificationSessionStore.setPendingUnregisterToken(null)
                        }
                    }
                    NotificationAuthAction.CLEAR_SESSION -> {
                        accountViewModel.clear()
                        notificationSessionStore.setActiveUserId(null)
                        pushNotificationManager.clearDisplayedNotifications()
                        pendingNotificationTarget = null
                        dashboardViewModel.clear()
                        ReceiptImageProcessor.clearAllTemporaryReceipts(applicationContext)
                    }
                }
            }
            val handleSignOut: () -> Unit = {
                activityScope.launch {
                    SignOutCoordinator.executeSignOut(
                        inFlightGuard = signOutGuard,
                        clearLocalSessionImmediately = {
                            notificationSessionStore.setActiveUserId(null)
                            pushNotificationManager.clearDisplayedNotifications()
                            pendingNotificationTarget = null
                        },
                        cachedPushToken = { dashboardViewModel.currentPushToken() },
                        fetchFcmToken = { pushNotificationManager.fetchFcmToken() },
                        savePendingUnregisterToken = { token ->
                            notificationSessionStore.setPendingUnregisterToken(token)
                        },
                        clearPendingUnregisterToken = {
                            notificationSessionStore.setPendingUnregisterToken(null)
                        },
                        unregisterPushToken = { token ->
                            dashboardViewModel.unregisterPushTokenBeforeSignOut(token)
                        },
                        deleteFcmToken = { pushNotificationManager.deleteFcmToken() },
                        clearCredentialState = {
                            googleCredentialClient.clearCredentialState(this@MainActivity)
                        },
                        signOutSupabase = { authViewModel.signOutAndAwait() }
                    )
                }
            }
            val authActions = AuthScreenActions(
                onModeChanged = authViewModel::onModeChanged,
                onDisplayNameChanged = authViewModel::onDisplayNameChanged,
                onEmailChanged = authViewModel::onEmailChanged,
                onPasswordChanged = authViewModel::onPasswordChanged,
                onPasswordErrorAnimationComplete = authViewModel::onPasswordErrorAnimationComplete,
                onPasswordConfirmationChanged = authViewModel::onPasswordConfirmationChanged,
                onSubmitEmailAuth = authViewModel::submitEmailAuth,
                onVerificationCodeChanged = authViewModel::onVerificationCodeChanged,
                onVerifyEmailOtp = authViewModel::verifyEmailOtp,
                onResendVerification = authViewModel::resendVerificationEmail,
                onReturnToSignIn = authViewModel::onReturnToSignIn,
                onGoogleSignInRequested = {
                    val requestId = authViewModel.beginGoogleSignIn()
                    if (requestId != null) {
                        activityScope.launch {
                            val result = try {
                                googleCredentialClient.requestGoogleIdToken(this@MainActivity)
                            } catch (cancelled: CancellationException) {
                                authViewModel.onGoogleCredentialResult(
                                    requestId,
                                    GoogleCredentialResult.Cancelled
                                )
                                throw cancelled
                            }
                            authViewModel.onGoogleCredentialResult(requestId, result)
                        }
                    }
                },
                onRefreshSession = authViewModel::refreshSession,
                onSignOut = handleSignOut,
                onForgotPasswordClicked = authViewModel::openForgotPassword,
                onPasswordResetEmailChanged = authViewModel::onPasswordResetEmailChanged,
                onRequestPasswordReset = authViewModel::submitPasswordResetEmail,
                onPasswordResetCodeChanged = authViewModel::onPasswordResetCodeChanged,
                onVerifyPasswordResetOtp = authViewModel::verifyPasswordResetOtp,
                onResendPasswordResetCode = authViewModel::resendPasswordResetCode,
                onNewPasswordChanged = authViewModel::onNewPasswordChanged,
                onNewPasswordConfirmationChanged = authViewModel::onNewPasswordConfirmationChanged,
                onCompletePasswordReset = authViewModel::completePasswordReset,
                onCancelPasswordReset = authViewModel::cancelPasswordReset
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
                onCancelPayment = dashboardViewModel::cancelPayment,
                onCreateInvitation = dashboardViewModel::createInvitation,
                onTransferOwnership = dashboardViewModel::transferOwnership,
                onLeaveHousehold = dashboardViewModel::leaveHousehold,
                onLoadExpenseRevisions = dashboardViewModel::loadExpenseRevisions,
                onCopyInvitation = { code ->
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("UniSplit invite", code))
                },
                onShareInvitation = { code ->
                    startActivity(
                        Intent.createChooser(
                            Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, code)
                            },
                            getString(com.unisplit.R.string.ui_house_share)
                        )
                    )
                },
                onLocaleChanged = { locale ->
                    notificationSessionStore.setActiveLocale(locale)
                    dashboardViewModel.setLocale(locale)
                },
                onPullToRefresh = dashboardViewModel::pullToRefresh,
                onMarkNotificationRead = dashboardViewModel::markNotificationRead,
                onMarkAllNotificationsRead = dashboardViewModel::markAllNotificationsRead,
                onExpenseDateChanged = dashboardViewModel::onExpenseDateChanged,
                onPrepareAddExpense = dashboardViewModel::prepareAddExpense,
                onPrepareEditExpense = dashboardViewModel::prepareEditExpense,
                onCancelEditingExpense = dashboardViewModel::cancelEditingExpense,
                onPickReceiptFromGallery = {
                    if (dashboardViewModel.beginReceiptPick(cameraUri = null)) {
                        runCatching {
                            receiptGalleryLauncher.launch(
                                PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                )
                            )
                        }.onFailure {
                            dashboardViewModel.clearPendingPickSession()
                            dashboardViewModel.onReceiptLoadFailed()
                        }
                    }
                },
                onCaptureReceiptFromCamera = {
                    var createdUri: Uri? = null
                    runCatching {
                        val captureUri = ReceiptImageProcessor.createCameraCaptureUri(
                            this@MainActivity
                        )
                        createdUri = captureUri
                        if (dashboardViewModel.beginReceiptPick(
                                cameraUri = captureUri.toString()
                            )
                        ) {
                            receiptCameraLauncher.launch(captureUri)
                        } else {
                            ReceiptImageProcessor.deleteCaptureUriQuietly(
                                applicationContext,
                                captureUri
                            )
                        }
                    }.onFailure {
                        dashboardViewModel.clearPendingPickSession()
                        ReceiptImageProcessor.deleteCaptureUriQuietly(
                            applicationContext,
                            createdUri
                        )
                        dashboardViewModel.onReceiptLoadFailed()
                    }
                },
                onClearReceipt = dashboardViewModel::onReceiptCleared,
                onLoadReceipt = dashboardViewModel::loadReceiptImage,
                onPickPaymentReceipt = {
                    if (dashboardViewModel.beginPaymentReceiptPick()) {
                        runCatching {
                            paymentPdfLauncher.launch(arrayOf("application/pdf"))
                        }.onFailure {
                            dashboardViewModel.clearPendingPaymentPickSession()
                            dashboardViewModel.onPaymentReceiptLoadFailed()
                        }
                    }
                },
                onClearPaymentReceipt = dashboardViewModel::onPaymentReceiptCleared,
                onOpenSettlementReceipt = dashboardViewModel::openSettlementReceipt,
                onCloseSettlementReceipt = dashboardViewModel::closeSettlementReceipt
            )
            Box(Modifier.fillMaxSize()) {
                when (val currentAuth = authState.authState) {
                    is AuthState.Authenticated -> {
                        val currentUser = currentAuth.session.user
                        val profileAccountActions = ProfileAccountActions(
                            onUpdateDisplayName = { newName, onSuccess ->
                                accountViewModel.updateDisplayName(newName) {
                                    dashboardViewModel.refresh()
                                    onSuccess()
                                }
                            },
                            onRequestEmailChange = { newEmail ->
                                accountViewModel.requestEmailChange(
                                    newEmail = newEmail,
                                    currentEmail = accountState.emailOverride
                                        ?: currentUser.email,
                                    isGoogleOnlyAccount = currentUser.isGoogleOnlyAccount
                                )
                            },
                            onVerifyEmailChangeOtp = { code, onSuccess ->
                                accountViewModel.verifyEmailChangeOtp(code) {
                                    authViewModel.refreshSession()
                                    onSuccess()
                                }
                            },
                            onCancelEmailChange = accountViewModel::cancelPendingEmailChange,
                            onDeleteAccount = {
                                accountViewModel.deleteAccount(onDeleted = handleSignOut)
                            },
                            onClearErrors = accountViewModel::clearErrors,
                            onFeedbackShown = accountViewModel::consumeFeedback
                        )
                        FidelityApplication(
                            state = dashboardState,
                            actions = dashboardActions,
                            isDarkTheme = isDarkTheme,
                            onToggleTheme = toggleTheme,
                            onSignOut = handleSignOut,
                            pendingNotificationTarget = pendingNotificationTarget,
                            onNotificationTargetConsumed = { pendingNotificationTarget = null },
                            accountState = accountState,
                            accountActions = profileAccountActions,
                            isGoogleOnlyAccount = currentUser.isGoogleOnlyAccount,
                            hasGoogleProvider = currentUser.hasGoogleProvider,
                            initialBackStackNames = dashboardViewModel.getSavedBackStackNames(),
                            onBackStackChanged = dashboardViewModel::saveBackStackNames
                        )
                    }
                    else -> com.unisplit.presentation.designsystem.UniSplitTheme(
                        darkTheme = isDarkTheme
                    ) {
                        AuthScreen(
                            state = authState,
                            actions = authActions,
                            isDarkTheme = isDarkTheme,
                            onToggleTheme = toggleTheme
                        )
                    }
                }
                if (showBrandSplash && brandMotionEnabled) {
                    BrandSplashOverlay(isDarkTheme) { showBrandSplash = false }
                }
            }
        }
    }
}
