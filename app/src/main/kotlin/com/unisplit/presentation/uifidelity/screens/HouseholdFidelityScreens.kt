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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.unisplit.R
import com.unisplit.presentation.uifidelity.components.LocalThemeToggleAction
import com.unisplit.presentation.uifidelity.components.UniSplitIcons
import com.unisplit.presentation.uifidelity.components.WarmAvatarCircle
import com.unisplit.presentation.uifidelity.components.WarmCardContainer
import com.unisplit.presentation.uifidelity.components.WarmConfirmDialog
import com.unisplit.presentation.uifidelity.components.WarmOutlinedButton
import com.unisplit.presentation.uifidelity.components.WarmPrimaryButton
import com.unisplit.presentation.uifidelity.components.WarmThemeToggleButton
import com.unisplit.presentation.uifidelity.components.WarmTopBar
import com.unisplit.presentation.uifidelity.components.warmOutlinedTextFieldColors
import com.unisplit.presentation.uifidelity.components.warmSpringClickable
import com.unisplit.presentation.uifidelity.model.FidelityHouseholdUi
import com.unisplit.presentation.uifidelity.model.FidelityMemberItem
import com.unisplit.presentation.uifidelity.theme.LocalUniSplitColors
import com.unisplit.presentation.uifidelity.theme.UniSplitAvatarColors

@Composable
fun NoHouseholdFidelityScreen(
    userInitials: String,
    onCreateHousehold: () -> Unit,
    onJoinHousehold: () -> Unit,
    onOpenProfile: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LocalThemeToggleAction.current?.let {
                    WarmThemeToggleButton(onClick = it, sizeDp = 40.dp)
                }
                WarmAvatarCircle(
                    initials = userInitials,
                    backgroundColor = MaterialTheme.colorScheme.primary,
                    textColor = MaterialTheme.colorScheme.onPrimary,
                    size = 36.dp,
                    onClick = onOpenProfile
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = UniSplitIcons.Home,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(36.dp)
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.ui_house_none_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.ui_house_none_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            WarmPrimaryButton(
                text = stringResource(R.string.ui_house_create_cta),
                onClick = onCreateHousehold,
                modifier = Modifier.fillMaxWidth()
            )
            WarmOutlinedButton(
                text = stringResource(R.string.ui_house_join_cta),
                onClick = onJoinHousehold,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun CreateHouseholdFidelityScreen(
    householdName: String,
    isSubmitting: Boolean,
    onHouseholdNameChanged: (String) -> Unit,
    onBack: () -> Unit,
    onSubmit: () -> Unit,
    errorMessage: String? = null
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(20.dp)
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .warmSpringClickable(onClick = onBack)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = UniSplitIcons.ArrowLeft,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = stringResource(R.string.ui_common_back),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.ui_house_create_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.ui_house_create_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.ui_house_name_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = householdName,
            onValueChange = onHouseholdNameChanged,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            enabled = !isSubmitting,
            shape = RoundedCornerShape(16.dp),
            colors = warmOutlinedTextFieldColors(),
            placeholder = { Text(stringResource(R.string.ui_house_name_placeholder)) }
        )
        errorMessage?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        WarmCardContainer(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = stringResource(R.string.ui_house_rule_max_members),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.ui_house_rule_currency),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.ui_house_rule_owner_transfer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.weight(1f))
        WarmPrimaryButton(
            text = stringResource(R.string.ui_house_create_submit),
            onClick = onSubmit,
            enabled = !isSubmitting && householdName.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun JoinHouseholdFidelityScreen(
    invitationToken: String,
    isSubmitting: Boolean,
    onTokenChanged: (String) -> Unit,
    onBack: () -> Unit,
    onSubmit: () -> Unit,
    errorMessage: String? = null
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(20.dp)
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .warmSpringClickable(onClick = onBack)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = UniSplitIcons.ArrowLeft,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = stringResource(R.string.ui_common_back),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.ui_house_join_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.ui_house_join_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(18.dp))
        OutlinedTextField(
            value = invitationToken,
            onValueChange = onTokenChanged,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            enabled = !isSubmitting,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false
            ),
            shape = RoundedCornerShape(16.dp),
            colors = warmOutlinedTextFieldColors(),
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            placeholder = { Text(stringResource(R.string.ui_house_join_placeholder)) }
        )
        errorMessage?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Text(
                text = stringResource(R.string.ui_house_join_rate_limit),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp)
            )
        }
        Spacer(Modifier.weight(1f))
        WarmPrimaryButton(
            text = stringResource(R.string.ui_house_join_submit),
            onClick = onSubmit,
            enabled = !isSubmitting && invitationToken.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun HouseholdManageFidelityScreen(
    household: FidelityHouseholdUi,
    isSubmitting: Boolean,
    onBack: () -> Unit,
    onCreateInvitation: () -> Unit,
    onCopyInvitation: (String) -> Unit,
    onShareInvitation: (String) -> Unit,
    onTransferOwnership: (String) -> Unit,
    onLeaveHousehold: () -> Unit,
    canLeaveHousehold: Boolean = true,
    leaveErrorMessage: String? = null
) {
    var transferTarget by remember { mutableStateOf<FidelityMemberItem?>(null) }
    var showLeaveConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        WarmTopBar(
            title = stringResource(R.string.ui_house_manage_title),
            onBack = onBack,
            trailing = {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = stringResource(
                            R.string.ui_house_members_ratio,
                            household.members.size,
                            household.maxMembers
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                WarmCardContainer(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = household.name,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (household.createdDateLabel.isNotBlank()) {
                                    Text(
                                        text = household.createdDateLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = stringResource(
                                        if (household.isCurrentUserOwner) {
                                            R.string.ui_role_admin
                                        } else {
                                            R.string.ui_role_member
                                        }
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        if (household.isCurrentUserOwner) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(
                                                    R.string.ui_house_single_invite
                                                ),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = household.activeInviteCode
                                                    ?: stringResource(
                                                        R.string.ui_house_no_active_invite
                                                    ),
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontFamily = FontFamily.Monospace
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surface,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .warmSpringClickable(
                                                    enabled = !isSubmitting,
                                                    onClick = onCreateInvitation
                                                )
                                        ) {
                                            Text(
                                                text = stringResource(R.string.ui_house_new_invite),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.padding(
                                                    horizontal = 10.dp,
                                                    vertical = 7.dp
                                                )
                                            )
                                        }
                                    }
                                    household.activeInviteCode?.let { code ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            WarmPrimaryButton(
                                                text = stringResource(R.string.ui_house_copy),
                                                onClick = { onCopyInvitation(code) },
                                                modifier = Modifier.weight(1f).height(38.dp)
                                            )
                                            WarmOutlinedButton(
                                                text = stringResource(R.string.ui_house_share),
                                                onClick = { onShareInvitation(code) },
                                                modifier = Modifier.weight(1f).height(38.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = UniSplitIcons.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.ui_house_admin_only_invite),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                WarmCardContainer(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        household.members.forEachIndexed { index, member ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    WarmAvatarCircle(
                                        initials = member.initials,
                                        backgroundColor = UniSplitAvatarColors.forKey(
                                            member.memberId
                                        ),
                                        size = 36.dp
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = member.displayName,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = stringResource(
                                                if (member.isOwner) {
                                                    R.string.ui_role_admin
                                                } else {
                                                    R.string.ui_role_member
                                                }
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (household.isCurrentUserOwner &&
                                    member.memberId != household.currentMemberId
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .warmSpringClickable(enabled = !isSubmitting) {
                                                transferTarget = member
                                            }
                                    ) {
                                        Text(
                                            text = stringResource(R.string.ui_house_transfer_admin),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(
                                                horizontal = 10.dp,
                                                vertical = 6.dp
                                            )
                                        )
                                    }
                                }
                            }
                            if (index != household.members.lastIndex) {
                                HorizontalDivider(
                                    color = if (LocalUniSplitColors.current.isDark) {
                                        Color(0xFFE5E7EB)
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    }
                                )
                            }
                        }
                    }
                }
            }

            item {
                LeaveHouseholdSection(
                    leaveErrorMessage = leaveErrorMessage,
                    enabled = !isSubmitting && canLeaveHousehold,
                    onRequestLeave = { showLeaveConfirm = true }
                )
            }
        }
    }

    LeaveHouseholdConfirmDialog(
        visible = showLeaveConfirm,
        isSoloOwner = household.isCurrentUserOwner && household.members.size <= 1,
        onConfirm = {
            showLeaveConfirm = false
            onLeaveHousehold()
        },
        onDismiss = { showLeaveConfirm = false }
    )

    transferTarget?.let { target ->
        TransferOwnershipConfirmDialog(
            targetName = target.displayName,
            onConfirm = {
                val targetId = target.memberId
                transferTarget = null
                onTransferOwnership(targetId)
            },
            onDismiss = { transferTarget = null }
        )
    }
}

@Composable
private fun LeaveHouseholdSection(
    leaveErrorMessage: String?,
    enabled: Boolean,
    onRequestLeave: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (leaveErrorMessage != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("household.leave.error"),
                shape = RoundedCornerShape(14.dp),
                color = LocalUniSplitColors.current.errorBg
            ) {
                Text(
                    text = leaveErrorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
        WarmOutlinedButton(
            text = stringResource(R.string.ui_house_leave),
            onClick = onRequestLeave,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("household.leave.button")
        )
    }
}

@Composable
private fun TransferOwnershipConfirmDialog(
    targetName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    WarmConfirmDialog(
        title = stringResource(R.string.ui_house_transfer_confirm_title),
        description = stringResource(R.string.ui_house_transfer_confirm_desc, targetName),
        confirmLabel = stringResource(R.string.ui_common_confirm),
        dismissLabel = stringResource(R.string.ui_common_cancel),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        isDestructive = false
    )
}

@Composable
private fun LeaveHouseholdConfirmDialog(
    visible: Boolean,
    isSoloOwner: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return
    WarmConfirmDialog(
        title = stringResource(R.string.ui_house_leave_confirm_title),
        description = stringResource(
            if (isSoloOwner) {
                R.string.ui_house_leave_confirm_solo_owner_desc
            } else {
                R.string.ui_house_leave_confirm_desc
            }
        ),
        confirmLabel = stringResource(R.string.ui_house_leave),
        dismissLabel = stringResource(R.string.ui_common_cancel),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        isDestructive = true
    )
}
