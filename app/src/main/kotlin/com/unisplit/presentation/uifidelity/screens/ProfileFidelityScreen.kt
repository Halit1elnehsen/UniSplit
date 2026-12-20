@file:Suppress(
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.unisplit.R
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
    onNavigateTab: (FidelityRoute) -> Unit
) {
    val ext = LocalUniSplitColors.current
    var showSignOutDialog by remember { mutableStateOf(false) }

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
                            Text(
                                text = displayName.ifBlank {
                                    stringResource(R.string.ui_role_member)
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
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
                        // Email row (honestly marked as future/disabled until backend support exists)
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
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = stringResource(R.string.ui_exp_future_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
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
                    // Account deletion is honestly disabled until backend support is approved/implemented
                    WarmOutlinedButton(
                        text = stringResource(R.string.ui_profile_delete_disabled),
                        leadingIcon = UniSplitIcons.Alert,
                        onClick = {},
                        enabled = false,
                        borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.4f),
                        contentColor = MaterialTheme.colorScheme.error,
                        containerColor = ext.errorBg.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth().alpha(0.65f)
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
