@file:Suppress(
    "FunctionNaming",
    "LongMethod",
    "LongParameterList",
    "MagicNumber",
    "MaxLineLength",
    "ktlint:standard:function-naming"
)

package com.unisplit.presentation.uifidelity.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.unisplit.R
import com.unisplit.presentation.dashboard.AppTime
import com.unisplit.presentation.uifidelity.components.UniSplitIcons
import com.unisplit.presentation.uifidelity.components.WarmCardContainer
import com.unisplit.presentation.uifidelity.components.WarmTopBar
import com.unisplit.presentation.uifidelity.components.warmSpringClickable
import com.unisplit.presentation.uifidelity.model.FidelityExpenseItemUi
import com.unisplit.presentation.uifidelity.model.FidelityMoneyFormatter
import com.unisplit.presentation.uifidelity.theme.LocalUniSplitColors
import com.unisplit.presentation.uifidelity.theme.UniSplitCategoryColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExpenseDatePickerDialog(
    initialDateIso: String,
    onDateSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val todayUtcMillis = remember {
        AppTime.today().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }
    val initialUtcMillis = remember(initialDateIso) {
        runCatching {
            LocalDate.parse(initialDateIso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrDefault(todayUtcMillis)
    }
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialUtcMillis.coerceAtMost(todayUtcMillis),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                utcTimeMillis <= todayUtcMillis
        }
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val selected = pickerState.selectedDateMillis
                    if (selected != null) {
                        val date = Instant.ofEpochMilli(selected)
                            .atZone(ZoneOffset.UTC)
                            .toLocalDate()
                        onDateSelected(date.toString())
                    }
                    onDismiss()
                },
                modifier = Modifier.testTag("expense.datePicker.confirm")
            ) {
                Text(stringResource(R.string.ui_common_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.ui_common_cancel))
            }
        }
    ) {
        DatePicker(state = pickerState)
    }
}

@Composable
internal fun ExpenseReceiptCard(
    previewBytes: ByteArray?,
    hasExistingReceipt: Boolean,
    enabled: Boolean,
    onPickFromGallery: () -> Unit,
    onCaptureFromCamera: () -> Unit,
    onClearReceipt: () -> Unit
) {
    val ext = LocalUniSplitColors.current
    val bitmap = remember(previewBytes) {
        previewBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
                .getOrNull()
        }
    }
    val hasReceipt = previewBytes != null || hasExistingReceipt

    WarmCardContainer(
        modifier = Modifier.fillMaxWidth(),
        color = ext.surfaceFlat,
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = UniSplitIcons.Receipt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.ui_exp_receipt_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(
                            if (hasReceipt) {
                                R.string.exp_receipt_attached
                            } else {
                                R.string.exp_receipt_empty_hint
                            }
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (hasReceipt) {
                    TextButton(
                        onClick = onClearReceipt,
                        enabled = enabled,
                        modifier = Modifier.testTag("expense.receipt.remove")
                    ) {
                        Text(
                            text = stringResource(R.string.exp_receipt_remove),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = stringResource(R.string.ui_exp_receipt_title),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .testTag("expense.receipt.preview")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onPickFromGallery,
                    enabled = enabled,
                    modifier = Modifier.weight(1f).testTag("expense.receipt.gallery")
                ) {
                    Text(stringResource(R.string.exp_receipt_gallery))
                }
                OutlinedButton(
                    onClick = onCaptureFromCamera,
                    enabled = enabled,
                    modifier = Modifier.weight(1f).testTag("expense.receipt.camera")
                ) {
                    Text(stringResource(R.string.exp_receipt_camera))
                }
            }
        }
    }
}

@Composable
internal fun ExpenseDetailReceiptCard(receiptBytes: ByteArray?) {
    val ext = LocalUniSplitColors.current
    val bitmap = remember(receiptBytes) {
        receiptBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
                .getOrNull()
        }
    }
    WarmCardContainer(
        modifier = Modifier.fillMaxWidth(),
        color = ext.surfaceFlat,
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.ui_exp_receipt_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = stringResource(R.string.ui_exp_receipt_title),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .testTag("expense.detail.receiptImage")
                )
            } else {
                Text(
                    text = stringResource(R.string.exp_receipt_attached),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun PaidExpensesFidelityScreen(
    expenses: List<FidelityExpenseItemUi>,
    onOpenExpenseDetail: (String) -> Unit,
    onBack: () -> Unit
) {
    val ext = LocalUniSplitColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("paid.expenses.screen")
    ) {
        WarmTopBar(
            title = stringResource(R.string.exp_paid_title),
            onBack = onBack
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    text = stringResource(R.string.exp_paid_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (expenses.isEmpty()) {
                item {
                    WarmCardContainer(
                        modifier = Modifier.fillMaxWidth(),
                        color = ext.surfaceFlat,
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.exp_paid_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp).testTag("paid.expenses.empty")
                        )
                    }
                }
            } else {
                items(expenses, key = { it.expenseId }) { expense ->
                    WarmCardContainer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .warmSpringClickable { onOpenExpenseDetail(expense.expenseId) },
                        color = ext.surfaceFlat,
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = UniSplitCategoryColors.forCode(expense.categoryCode)
                                    ) {
                                        Text(
                                            text = expense.categoryLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            modifier = Modifier.padding(
                                                horizontal = 8.dp,
                                                vertical = 2.dp
                                            )
                                        )
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = ext.successBg
                                    ) {
                                        Text(
                                            text = stringResource(R.string.exp_paid_badge),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ext.success,
                                            modifier = Modifier.padding(
                                                horizontal = 8.dp,
                                                vertical = 2.dp
                                            )
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = expense.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${expense.payerName} — ${expense.dateLabel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = FidelityMoneyFormatter.formatTry(expense.amountMinor),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}
