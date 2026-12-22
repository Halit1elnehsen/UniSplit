@file:Suppress(
    "CyclomaticComplexMethod",
    "FunctionNaming",
    "LongMethod",
    "LongParameterList",
    "MagicNumber",
    "MaxLineLength",
    "ktlint:standard:function-naming"
)

package com.unisplit.presentation.uifidelity.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.unisplit.R
import com.unisplit.presentation.account.AccountManagementUiState
import com.unisplit.presentation.account.ProfileAccountActions
import com.unisplit.presentation.auth.authErrorMessageRes
import com.unisplit.presentation.uifidelity.components.UniSplitIcons
import com.unisplit.presentation.uifidelity.components.WarmAvatarCircle
import com.unisplit.presentation.uifidelity.components.WarmBottomNavBar
import com.unisplit.presentation.uifidelity.components.WarmCardContainer
import com.unisplit.presentation.uifidelity.components.WarmConfirmDialog
import com.unisplit.presentation.uifidelity.components.WarmOutlinedButton
import com.unisplit.presentation.uifidelity.components.WarmTopBar
import com.unisplit.presentation.uifidelity.components.warmSpringClickable
import com.unisplit.presentation.uifidelity.model.FidelityLanguage
import com.unisplit.presentation.uifidelity.model.FidelityRoute
import com.unisplit.presentation.uifidelity.model.FidelityThemeMode
import com.unisplit.presentation.uifidelity.theme.LocalUniSplitColors

@Composable
fun ProfileFidelityScreen(
    displayName: String,
    email: String,
    activeLanguage: FidelityLanguage,
    activeTheme: FidelityThemeMode,
    onSelectLanguage: (FidelityLanguage) -> Unit,
    onSelectTheme: (FidelityThemeMode) -> Unit,
    onSignOut: () -> Unit,
    onNavigateTab: (FidelityRoute) -> Unit,
    accountState: AccountManagementUiState = AccountManagementUiState(),
    accountActions: ProfileAccountActions = ProfileAccountActions(),
    isGoogleOnlyAccount: Boolean = false,
    hasGoogleProvider: Boolean = false
) {
    val ext = LocalUniSplitColors.current
    var showSignOutDialog by remember { mutableStateOf(false) }
    var showEditNameDialog by remember { mutableStateOf(false) }
    var draftName by remember(displayName) { mutableStateOf(displayName) }
    var showChangeEmailDialog by remember { mutableStateOf(false) }
    var draftEmail by remember { mutableStateOf("") }
    var draftEmailOtp by remember { mutableStateOf("") }
    var showGoogleEmailInfo by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }

    val initials = displayName.trim()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .take(2)
        .mapNotNull { it.firstOrNull()?.uppercase() }
        .joinToString("")
        .ifBlank { "?" }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        WarmTopBar(title = stringResource(R.string.ui_nav_profile))

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                WarmCardContainer(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        WarmAvatarCircle(
                            initials = initials,
                            backgroundColor = MaterialTheme.colorScheme.primary,
                            textColor = MaterialTheme.colorScheme.onPrimary,
                            size = 48.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = displayName.ifBlank {
                                        stringResource(R.string.ui_role_member)
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                IconButton(
                                    onClick = {
                                        draftName = displayName
                                        accountActions.onClearErrors()
                                        showEditNameDialog = true
                                    },
                                    modifier = Modifier.testTag("profile.editName.button")
                                ) {
                                    Icon(
                                        imageVector = UniSplitIcons.Edit,
                                        contentDescription = stringResource(
                                            R.string.profile_edit_name_cd
                                        ),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Text(
                                text = email,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            item {
                WarmCardContainer(
                    modifier = Modifier.fillMaxWidth(),
                    color = ext.surfaceFlat,
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column {
                        // Email row with verified change flow (preserves Google Sign-In compatibility)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.ui_profile_email_label),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = email,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .warmSpringClickable {
                                        accountActions.onClearErrors()
                                        if (isGoogleOnlyAccount) {
                                            showGoogleEmailInfo = true
                                        } else {
                                            draftEmail = ""
                                            draftEmailOtp = ""
                                            accountActions.onCancelEmailChange()
                                            showChangeEmailDialog = true
                                        }
                                    }
                                    .testTag("profile.changeEmail.button"),
                                shape = CircleShape,
                                color = if (isGoogleOnlyAccount) {
                                    MaterialTheme.colorScheme.surfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer
                                }
                            ) {
                                Text(
                                    text = stringResource(
                                        if (isGoogleOnlyAccount) {
                                            R.string.profile_change_email_google_badge
                                        } else {
                                            R.string.profile_change_email_action
                                        }
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isGoogleOnlyAccount) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }

                        HorizontalDivider(
                            color = if (ext.isDark) {
                                Color(0xFFE4E6EA)
                            } else {
                                MaterialTheme.colorScheme.outline
                            }
                        )

                        // Language Switcher (TR / EN / AR RTL)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.ui_profile_language),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FidelityLanguage.entries.forEach { lang ->
                                    val selected = lang == activeLanguage
                                    Surface(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .warmSpringClickable { onSelectLanguage(lang) },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        }
                                    ) {
                                        Text(
                                            text = lang.code.uppercase(),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.padding(
                                                horizontal = 10.dp,
                                                vertical = 6.dp
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(
                            color = if (ext.isDark) {
                                Color(0xFFE4E6EA)
                            } else {
                                MaterialTheme.colorScheme.outline
                            }
                        )

                        // Theme Switcher (Light / Dark)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.ui_profile_theme),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ThemeTogglePill(
                                    label = stringResource(R.string.ui_profile_theme_light),
                                    selected = activeTheme == FidelityThemeMode.LIGHT,
                                    onClick = { onSelectTheme(FidelityThemeMode.LIGHT) }
                                )
                                ThemeTogglePill(
                                    label = stringResource(R.string.ui_profile_theme_dark),
                                    selected = activeTheme == FidelityThemeMode.DARK,
                                    onClick = { onSelectTheme(FidelityThemeMode.DARK) }
                                )
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WarmOutlinedButton(
                        text = stringResource(R.string.ui_profile_sign_out),
                        onClick = { showSignOutDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                    WarmOutlinedButton(
                        text = stringResource(R.string.profile_delete_account_action),
                        leadingIcon = UniSplitIcons.Alert,
                        onClick = {
                            accountActions.onClearErrors()
                            showDeleteAccountDialog = true
                        },
                        enabled = !accountState.isDeletingAccount,
                        borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.6f),
                        contentColor = MaterialTheme.colorScheme.error,
                        containerColor = ext.errorBg.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth().testTag("profile.deleteAccount.button")
                    )
                }
            }
        }

        WarmBottomNavBar(activeRoute = FidelityRoute.PROFILE, onSelect = onNavigateTab)
    }

    if (showSignOutDialog) {
        WarmConfirmDialog(
            title = stringResource(R.string.ui_profile_signout_title),
            description = stringResource(R.string.ui_profile_signout_body),
            confirmLabel = stringResource(R.string.ui_profile_sign_out),
            dismissLabel = stringResource(R.string.ui_common_cancel),
            onConfirm = {
                showSignOutDialog = false
                onSignOut()
            },
            onDismiss = { showSignOutDialog = false },
            isDestructive = true
        )
    }

    if (showEditNameDialog) {
        EditDisplayNameDialog(
            draftName = draftName,
            onDraftNameChanged = { draftName = it },
            accountState = accountState,
            onSave = {
                accountActions.onUpdateDisplayName(draftName) {
                    showEditNameDialog = false
                }
            },
            onDismiss = {
                if (!accountState.isUpdatingDisplayName) {
                    accountActions.onClearErrors()
                    showEditNameDialog = false
                }
            }
        )
    }

    if (showGoogleEmailInfo) {
        AlertDialog(
            onDismissRequest = { showGoogleEmailInfo = false },
            title = { Text(stringResource(R.string.profile_change_email_title)) },
            text = { Text(stringResource(R.string.auth_error_google_managed_email)) },
            confirmButton = {
                TextButton(onClick = { showGoogleEmailInfo = false }) {
                    Text(stringResource(R.string.ui_common_cancel))
                }
            }
        )
    }

    if (showChangeEmailDialog) {
        LaunchedEffect(accountState.pendingCurrentEmailConfirmation) {
            draftEmailOtp = ""
        }
        ChangeEmailDialog(
            draftEmail = draftEmail,
            onDraftEmailChanged = { draftEmail = it },
            draftOtp = draftEmailOtp,
            onDraftOtpChanged = { input ->
                draftEmailOtp = input.filter { it in '0'..'9' }.take(6)
            },
            hasGoogleProvider = hasGoogleProvider,
            accountState = accountState,
            onSendCode = { accountActions.onRequestEmailChange(draftEmail) },
            onVerifyOtp = {
                accountActions.onVerifyEmailChangeOtp(draftEmailOtp) {
                    showChangeEmailDialog = false
                }
            },
            onDismiss = {
                if (!accountState.isEmailChangeInFlight) {
                    accountActions.onCancelEmailChange()
                    showChangeEmailDialog = false
                }
            }
        )
    }

    if (showDeleteAccountDialog) {
        DeleteAccountConfirmDialog(
            accountState = accountState,
            onConfirm = accountActions.onDeleteAccount,
            onDismiss = {
                if (!accountState.isDeletingAccount) {
                    accountActions.onClearErrors()
                    showDeleteAccountDialog = false
                }
            }
        )
    }
}

@Composable
private fun EditDisplayNameDialog(
    draftName: String,
    onDraftNameChanged: (String) -> Unit,
    accountState: AccountManagementUiState,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profile_edit_name_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = onDraftNameChanged,
                    label = { Text(stringResource(R.string.profile_edit_name_label)) },
                    enabled = !accountState.isUpdatingDisplayName,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("profile.editName.input")
                )
                accountState.displayNameError?.let { error ->
                    Text(
                        text = stringResource(authErrorMessageRes(error)),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("profile.editName.error")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                enabled = !accountState.isUpdatingDisplayName,
                modifier = Modifier.testTag("profile.editName.save")
            ) {
                Text(stringResource(R.string.profile_edit_name_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !accountState.isUpdatingDisplayName) {
                Text(stringResource(R.string.ui_common_cancel))
            }
        }
    )
}

@Composable
private fun ChangeEmailDialog(
    draftEmail: String,
    onDraftEmailChanged: (String) -> Unit,
    draftOtp: String,
    onDraftOtpChanged: (String) -> Unit,
    hasGoogleProvider: Boolean,
    accountState: AccountManagementUiState,
    onSendCode: () -> Unit,
    onVerifyOtp: () -> Unit,
    onDismiss: () -> Unit
) {
    val pendingEmail = accountState.pendingEmailChange
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profile_change_email_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (pendingEmail == null) {
                    Text(
                        text = stringResource(R.string.profile_change_email_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (hasGoogleProvider) {
                        Text(
                            text = stringResource(R.string.profile_change_email_google_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    OutlinedTextField(
                        value = draftEmail,
                        onValueChange = onDraftEmailChanged,
                        label = { Text(stringResource(R.string.profile_change_email_new_label)) },
                        enabled = !accountState.isEmailChangeInFlight,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth().testTag("profile.changeEmail.input")
                    )
                } else {
                    val currentConfirmEmail = accountState.pendingCurrentEmailConfirmation
                    Text(
                        text = if (currentConfirmEmail != null) {
                            stringResource(
                                R.string.profile_change_email_current_otp_subtitle,
                                currentConfirmEmail
                            )
                        } else {
                            stringResource(
                                R.string.profile_change_email_otp_subtitle,
                                pendingEmail
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = draftOtp,
                        onValueChange = onDraftOtpChanged,
                        label = { Text(stringResource(R.string.profile_change_email_otp_label)) },
                        enabled = !accountState.isEmailChangeInFlight,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth().testTag("profile.changeEmail.otp")
                    )
                }
                accountState.emailChangeError?.let { error ->
                    Text(
                        text = stringResource(authErrorMessageRes(error)),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("profile.changeEmail.error")
                    )
                }
            }
        },
        confirmButton = {
            if (pendingEmail == null) {
                Button(
                    onClick = onSendCode,
                    enabled = !accountState.isEmailChangeInFlight,
                    modifier = Modifier.testTag("profile.changeEmail.send")
                ) {
                    Text(stringResource(R.string.profile_change_email_send_code))
                }
            } else {
                Button(
                    onClick = onVerifyOtp,
                    enabled = !accountState.isEmailChangeInFlight && draftOtp.length == 6,
                    modifier = Modifier.testTag("profile.changeEmail.verify")
                ) {
                    Text(stringResource(R.string.profile_change_email_verify))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !accountState.isEmailChangeInFlight) {
                Text(stringResource(R.string.ui_common_cancel))
            }
        }
    )
}

@Composable
private fun DeleteAccountConfirmDialog(
    accountState: AccountManagementUiState,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profile_delete_account_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.profile_delete_account_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                accountState.deleteAccountError?.let { error ->
                    Text(
                        text = stringResource(authErrorMessageRes(error)),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("profile.deleteAccount.error")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !accountState.isDeletingAccount,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.testTag("profile.deleteAccount.confirm")
            ) {
                Text(stringResource(R.string.profile_delete_account_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !accountState.isDeletingAccount) {
                Text(stringResource(R.string.ui_common_cancel))
            }
        }
    )
}

@Composable
private fun ThemeTogglePill(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .warmSpringClickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}
