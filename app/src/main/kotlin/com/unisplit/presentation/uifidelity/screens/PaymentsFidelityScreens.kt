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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.unisplit.R
import com.unisplit.presentation.uifidelity.components.StitchDarkChoice
import com.unisplit.presentation.uifidelity.components.UniSplitIcons
import com.unisplit.presentation.uifidelity.components.WarmCardContainer
import com.unisplit.presentation.uifidelity.components.WarmOutlinedButton
import com.unisplit.presentation.uifidelity.components.WarmPrimaryButton
import com.unisplit.presentation.uifidelity.components.WarmPullToRefreshBox
import com.unisplit.presentation.uifidelity.components.WarmTopBar
import com.unisplit.presentation.uifidelity.components.warmOutlinedTextFieldColors
import com.unisplit.presentation.uifidelity.components.warmSpringClickable
import com.unisplit.presentation.uifidelity.model.FidelityCorrectionUi
import com.unisplit.presentation.uifidelity.model.FidelityDebtPairUi
import com.unisplit.presentation.uifidelity.model.FidelityMoneyFormatter
import com.unisplit.presentation.uifidelity.model.FidelitySettlementStatus
import com.unisplit.presentation.uifidelity.model.FidelitySettlementUi
import com.unisplit.presentation.uifidelity.theme.LocalUniSplitColors

@Composable
fun PaymentsListFidelityScreen(
    settlements: List<FidelitySettlementUi>,
    isSubmitting: Boolean,
    onBack: () -> Unit,
    onOpenRecordPayment: () -> Unit,
    onConfirmSettlement: (String) -> Unit,
    onRejectSettlement: (String) -> Unit,
    onCancelSettlement: (String) -> Unit,
    onOpenCorrection: ((String) -> Unit)? = null,
    isRefreshing: Boolean = false,
    onRefresh: () -> Unit = {}
) {
    val ext = LocalUniSplitColors.current
    val pending = settlements.filter { it.status == FidelitySettlementStatus.PENDING }
    val history = settlements.filter { it.status != FidelitySettlementStatus.PENDING }
    val firstCorrectable = history.firstOrNull {
        it.status == FidelitySettlementStatus.CONFIRMED && !it.isReversed
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        WarmTopBar(
            title = stringResource(R.string.ui_pay_title),
            onBack = onBack,
            trailing = {
                Text(
                    text = stringResource(R.string.ui_pay_record_btn),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .warmSpringClickable(onClick = onOpenRecordPayment)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        )

        WarmPullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = UniSplitIcons.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = stringResource(R.string.ui_common_no_transfer_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (pending.isEmpty()) {
                    item {
                        WarmCardContainer(
                            modifier = Modifier.fillMaxWidth(),
                            color = ext.surfaceFlat,
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.ui_pay_none_pending),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                } else {
                    items(pending, key = { it.settlementId }) { item ->
                        WarmCardContainer(
                            modifier = Modifier.fillMaxWidth(),
                            color = ext.surfaceFlat,
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${item.payerName} → ${item.receiverName}",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (item.reason.isNotBlank()) {
                                            Text(
                                                text = item.reason,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = FidelityMoneyFormatter.formatTry(item.amountMinor),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                if (item.isCurrentUserReceiver) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(40.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .warmSpringClickable(enabled = !isSubmitting) {
                                                    onConfirmSettlement(item.settlementId)
                                                },
                                            shape = RoundedCornerShape(12.dp),
                                            color = ext.success
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.Center
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.ui_common_approve
                                                    ),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = Color.White
                                                )
                                            }
                                        }
                                        Surface(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(40.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .warmSpringClickable(enabled = !isSubmitting) {
                                                    onRejectSettlement(item.settlementId)
                                                },
                                            shape = RoundedCornerShape(12.dp),
                                            color = ext.errorBg
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.Center
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.ui_common_reject
                                                    ),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.error
                                                )
                                            }
                                        }
                                    }
                                } else if (item.isCurrentUserPayer) {
                                    WarmOutlinedButton(
                                        text = stringResource(R.string.ui_pay_cancel_req),
                                        onClick = { onCancelSettlement(item.settlementId) },
                                        enabled = !isSubmitting,
                                        modifier = Modifier.fillMaxWidth().height(40.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.ui_pay_history_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (firstCorrectable != null && onOpenCorrection != null) {
                            Text(
                                text = stringResource(R.string.ui_pay_correction_btn),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .warmSpringClickable {
                                        onOpenCorrection(firstCorrectable.settlementId)
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                if (history.isEmpty()) {
                    item {
                        WarmCardContainer(
                            modifier = Modifier.fillMaxWidth(),
                            color = ext.surfaceFlat,
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.ui_pay_no_history),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                } else {
                    items(history, key = { it.settlementId }) { item ->
                        WarmCardContainer(
                            modifier = Modifier.fillMaxWidth(),
                            color = ext.surfaceFlat,
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${item.payerName} → ${item.receiverName}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (item.reason.isNotBlank()) {
                                            "${item.dateLabel} • ${item.reason}"
                                        } else {
                                            item.dateLabel
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = FidelityMoneyFormatter.formatTry(item.amountMinor),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = stringResource(settlementStatusLabel(item.status)),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (item.isReversed ||
                                            item.status == FidelitySettlementStatus.REVERSAL
                                        ) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun settlementStatusLabel(status: FidelitySettlementStatus): Int = when (status) {
    FidelitySettlementStatus.PENDING -> R.string.ui_status_pending
    FidelitySettlementStatus.CONFIRMED -> R.string.ui_status_approved
    FidelitySettlementStatus.REJECTED -> R.string.ui_status_rejected
    FidelitySettlementStatus.CANCELLED -> R.string.ui_status_cancelled
    FidelitySettlementStatus.REVERSAL -> R.string.ui_status_reversal
    FidelitySettlementStatus.UNKNOWN -> R.string.ui_status_unknown
}

@Composable
fun PaymentFormFidelityScreen(
    creditors: List<FidelityDebtPairUi>,
    selectedCreditorId: String,
    isFullPayment: Boolean,
    amountInput: String,
    note: String,
    isSubmitting: Boolean,
    onBack: () -> Unit,
    onSelectCreditor: (String) -> Unit,
    onModeChanged: (Boolean) -> Unit,
    onAmountChanged: (String) -> Unit,
    onNoteChanged: (String) -> Unit,
    onSubmit: () -> Unit
) {
    val ext = LocalUniSplitColors.current
    val active =
        creditors.firstOrNull { it.otherMemberId == selectedCreditorId } ?: creditors.firstOrNull()

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        WarmTopBar(
            title = stringResource(R.string.ui_pay_create_title),
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = UniSplitIcons.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.ui_common_no_transfer_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.ui_pay_creditor_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (ext.isDark) {
                        StitchDarkChoice(
                            options = creditors.map { it.otherMemberId to it.otherName },
                            selectedId = active?.otherMemberId,
                            placeholder = stringResource(R.string.ui_pay_creditor_label),
                            onSelect = onSelectCreditor
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            creditors.forEach { creditor ->
                                val selected = creditor.otherMemberId == active?.otherMemberId
                                Surface(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .warmSpringClickable {
                                            onSelectCreditor(creditor.otherMemberId)
                                        },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    }
                                ) {
                                    Text(
                                        text = creditor.otherName,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(
                                            horizontal = 12.dp,
                                            vertical = 8.dp
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (active != null) {
                item {
                    WarmCardContainer(
                        modifier = Modifier.fillMaxWidth(),
                        color = ext.surfaceFlat,
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.ui_dash_total_debt),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = FidelityMoneyFormatter.formatTry(
                                        active.totalAmountMinor
                                    ),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.ui_pay_pending_amt),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = FidelityMoneyFormatter.formatTry(
                                        active.pendingReservedMinor
                                    ),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = ext.warning
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.ui_pay_max_payable),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = FidelityMoneyFormatter.formatTry(active.payableMinor),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SegmentedPillOption(
                        label = stringResource(R.string.ui_pay_full),
                        selected = isFullPayment,
                        onClick = { onModeChanged(true) },
                        modifier = Modifier.weight(1f)
                    )
                    SegmentedPillOption(
                        label = stringResource(R.string.ui_pay_partial),
                        selected = !isFullPayment,
                        onClick = { onModeChanged(false) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = onAmountChanged,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    readOnly = isFullPayment,
                    enabled = !isSubmitting,
                    shape = RoundedCornerShape(16.dp),
                    colors = warmOutlinedTextFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = { Text(stringResource(R.string.ui_pay_amount_label)) },
                    suffix = { Text("₺") }
                )
            }

            item {
                OutlinedTextField(
                    value = note,
                    onValueChange = onNoteChanged,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !isSubmitting,
                    shape = RoundedCornerShape(14.dp),
                    colors = warmOutlinedTextFieldColors(),
                    placeholder = { Text(stringResource(R.string.ui_pay_note_placeholder)) }
                )
            }

            item {
                WarmPrimaryButton(
                    text = stringResource(R.string.ui_pay_send_approval),
                    onClick = onSubmit,
                    enabled = !isSubmitting && (active?.payableMinor ?: 0L) > 0L,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun PaymentCorrectionFidelityScreen(
    correction: FidelityCorrectionUi,
    isSubmitting: Boolean,
    onBack: () -> Unit,
    onReasonChanged: (String) -> Unit,
    onApproveReversal: () -> Unit
) {
    val ext = LocalUniSplitColors.current
    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        WarmTopBar(
            title = stringResource(R.string.ui_pay_correction_title),
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = UniSplitIcons.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.ui_pay_original_immutable),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            item {
                WarmCardContainer(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "${correction.payerName} → ${correction.receiverName}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.ui_pay_original_approved),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = FidelityMoneyFormatter.formatTry(
                                    correction.originalAmountMinor
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.ui_pay_reversal_amount),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = FidelityMoneyFormatter.formatTry(
                                    -kotlin.math.abs(correction.originalAmountMinor)
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Text(
                            text = correction.dateLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = correction.reason,
                    onValueChange = onReasonChanged,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !isSubmitting,
                    shape = RoundedCornerShape(14.dp),
                    colors = warmOutlinedTextFieldColors(),
                    label = { Text(stringResource(R.string.ui_exp_edit_reason_label)) }
                )
            }

            item {
                WarmCardContainer(
                    modifier = Modifier.fillMaxWidth(),
                    color = ext.surfaceFlat,
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.ui_pay_dual_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.ui_pay_reversal_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        ApprovalStatusRow(
                            label = "1. ${correction.receiverName} (${stringResource(
                                R.string.ui_pay_receiver_approval
                            )})",
                            approved = correction.receiverApproved
                        )
                        ApprovalStatusRow(
                            label = "2. ${correction.payerName} (${stringResource(
                                R.string.ui_pay_debtor_approval
                            )})",
                            approved = correction.debtorApproved
                        )
                    }
                }
            }

            item {
                WarmPrimaryButton(
                    text = stringResource(R.string.ui_pay_apply_correction),
                    onClick = onApproveReversal,
                    enabled = !isSubmitting && correction.canSubmit,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun ApprovalStatusRow(label: String, approved: Boolean) {
    val ext = LocalUniSplitColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(8.dp))
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (approved) ext.successBg else ext.warningBg
        ) {
            Text(
                text = stringResource(
                    if (approved) R.string.ui_status_approved else R.string.ui_status_pending
                ),
                style = MaterialTheme.typography.labelMedium,
                color = if (approved) ext.success else ext.warning,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}
