@file:Suppress(
    "FunctionNaming",
    "LongMethod",
    "LongParameterList",
    "MagicNumber",
    "MaxLineLength",
    "ktlint:standard:function-naming"
)

package com.unisplit.presentation.uifidelity.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.unisplit.R
import com.unisplit.presentation.payment.PaymentReceiptProcessor
import com.unisplit.presentation.uifidelity.components.StitchDarkChoice
import com.unisplit.presentation.uifidelity.components.UniSplitIcons
import com.unisplit.presentation.uifidelity.components.WarmCardContainer
import com.unisplit.presentation.uifidelity.components.WarmOutlinedButton
import com.unisplit.presentation.uifidelity.components.warmOutlinedTextFieldColors
import com.unisplit.presentation.uifidelity.components.warmSpringClickable
import com.unisplit.presentation.uifidelity.model.FidelityDebtPairUi
import com.unisplit.presentation.uifidelity.theme.LocalUniSplitColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PaymentCreditorPickerSection(
    creditors: List<FidelityDebtPairUi>,
    active: FidelityDebtPairUi?,
    onSelectCreditor: (String) -> Unit
) {
    val ext = LocalUniSplitColors.current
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
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                creditors.forEach { creditor ->
                    val selected = creditor.otherMemberId == active?.otherMemberId
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .warmSpringClickable { onSelectCreditor(creditor.otherMemberId) },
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
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PaymentNoteWithReceiptRow(
    note: String,
    isSubmitting: Boolean,
    onNoteChanged: (String) -> Unit,
    onPickReceipt: (() -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = note,
            onValueChange = onNoteChanged,
            modifier = Modifier.weight(1f),
            singleLine = true,
            enabled = !isSubmitting,
            shape = RoundedCornerShape(14.dp),
            colors = warmOutlinedTextFieldColors(),
            placeholder = { Text(stringResource(R.string.ui_pay_note_placeholder)) }
        )
        if (onPickReceipt != null) {
            Surface(
                modifier = Modifier
                    .height(56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .warmSpringClickable(
                        enabled = !isSubmitting,
                        onClick = onPickReceipt
                    )
                    .testTag("payment.receipt.pick"),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = UniSplitIcons.Receipt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.ui_pay_add_pdf_btn),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
internal fun SettlementReceiptChip(settlementId: String, fileName: String?, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .warmSpringClickable(onClick = onClick)
            .testTag("payment.receipt.view.$settlementId"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = UniSplitIcons.Receipt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = stringResource(R.string.ui_pay_view_pdf_btn),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!fileName.isNullOrBlank()) {
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun PaymentPdfAttachmentCard(
    fileName: String,
    sizeBytes: Int,
    pdfBytes: ByteArray,
    enabled: Boolean,
    onPreview: () -> Unit,
    onReplace: () -> Unit,
    onRemove: () -> Unit
) {
    val ext = LocalUniSplitColors.current
    val context = LocalContext.current
    var thumbnail by remember(pdfBytes) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(pdfBytes) {
        thumbnail = withContext(Dispatchers.IO) {
            PaymentReceiptProcessor.renderPdfPages(
                context = context,
                pdfBytes = pdfBytes,
                maxPages = 1,
                maxWidthPx = 320
            ).firstOrNull()
        }
    }
    WarmCardContainer(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("payment.receipt.card"),
        color = ext.surfaceFlat,
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(width = 48.dp, height = 60.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    val bmp = thumbnail
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = fileName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = UniSplitIcons.Receipt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = fileName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(
                            R.string.ui_pay_pdf_meta,
                            PaymentReceiptProcessor.formatFileSize(sizeBytes)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WarmOutlinedButton(
                    text = stringResource(R.string.ui_pay_pdf_preview),
                    onClick = onPreview,
                    enabled = enabled,
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .testTag("payment.receipt.preview")
                )
                WarmOutlinedButton(
                    text = stringResource(R.string.ui_pay_pdf_replace),
                    onClick = onReplace,
                    enabled = enabled,
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .testTag("payment.receipt.replace")
                )
                WarmOutlinedButton(
                    text = stringResource(R.string.ui_pay_pdf_remove),
                    onClick = onRemove,
                    enabled = enabled,
                    borderColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.error,
                    containerColor = ext.errorBg,
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .testTag("payment.receipt.remove")
                )
            }
        }
    }
}

@Composable
fun PaymentPdfViewerDialog(
    fileName: String,
    pdfBytes: ByteArray?,
    isLoading: Boolean,
    hasError: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var renderedPages by remember(pdfBytes) {
        mutableStateOf<List<android.graphics.Bitmap>>(emptyList())
    }
    var rendering by remember(pdfBytes) { mutableStateOf(pdfBytes != null) }

    LaunchedEffect(pdfBytes) {
        if (pdfBytes == null) {
            renderedPages = emptyList()
            rendering = false
        } else {
            rendering = true
            renderedPages = withContext(Dispatchers.IO) {
                PaymentReceiptProcessor.renderPdfPages(context, pdfBytes)
            }
            rendering = false
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 260.dp, max = 560.dp)
                .testTag("payment.receipt.viewer"),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = fileName.ifBlank { stringResource(R.string.ui_pay_view_pdf_btn) },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.ui_pay_pdf_close),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .warmSpringClickable(onClick = onDismiss)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("payment.receipt.viewer.close")
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                when {
                    isLoading || rendering -> Box(
                        modifier = Modifier.fillMaxWidth().height(220.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                    hasError || renderedPages.isEmpty() -> Box(
                        modifier = Modifier.fillMaxWidth().height(180.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.feedback_payment_receipt_load_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(renderedPages.size) { idx ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Image(
                                    bitmap = renderedPages[idx].asImageBitmap(),
                                    contentDescription = fileName,
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
