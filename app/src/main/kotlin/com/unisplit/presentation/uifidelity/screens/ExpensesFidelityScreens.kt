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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.unisplit.R
import com.unisplit.domain.expense.ExpenseResult
import com.unisplit.domain.expense.ExpenseSplitCalculator
import com.unisplit.domain.model.MinorAmount
import com.unisplit.presentation.uifidelity.components.LocalThemeToggleAction
import com.unisplit.presentation.uifidelity.components.StitchDarkChoice
import com.unisplit.presentation.uifidelity.components.UniSplitIcons
import com.unisplit.presentation.uifidelity.components.WarmBottomNavBar
import com.unisplit.presentation.uifidelity.components.WarmCardContainer
import com.unisplit.presentation.uifidelity.components.WarmConfirmDialog
import com.unisplit.presentation.uifidelity.components.WarmOutlinedButton
import com.unisplit.presentation.uifidelity.components.WarmPrimaryButton
import com.unisplit.presentation.uifidelity.components.WarmPullToRefreshBox
import com.unisplit.presentation.uifidelity.components.WarmQuickExpenseFab
import com.unisplit.presentation.uifidelity.components.WarmThemeToggleButton
import com.unisplit.presentation.uifidelity.components.WarmTopBar
import com.unisplit.presentation.uifidelity.components.warmOutlinedTextFieldColors
import com.unisplit.presentation.uifidelity.components.warmSpringClickable
import com.unisplit.presentation.uifidelity.model.FidelityCategoryUi
import com.unisplit.presentation.uifidelity.model.FidelityExpenseItemUi
import com.unisplit.presentation.uifidelity.model.FidelityMemberItem
import com.unisplit.presentation.uifidelity.model.FidelityMoneyFormatter
import com.unisplit.presentation.uifidelity.model.FidelityRoute
import com.unisplit.presentation.uifidelity.theme.LocalUniSplitColors
import com.unisplit.presentation.uifidelity.theme.UniSplitCategoryColors

@Composable
fun ExpensesListFidelityScreen(
    periodLabel: String,
    categories: List<FidelityCategoryUi>,
    selectedCategoryCode: String,
    expenses: List<FidelityExpenseItemUi>,
    onSelectCategory: (String) -> Unit,
    onOpenExpenseDetail: (String) -> Unit,
    onOpenAddExpense: () -> Unit,
    onNavigateTab: (FidelityRoute) -> Unit,
    isRefreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    paidCount: Int = 0,
    onOpenPaidExpenses: (() -> Unit)? = null
) {
    val ext = LocalUniSplitColors.current
    val filtered = if (selectedCategoryCode == "all") {
        expenses
    } else {
        expenses.filter { it.categoryCode.equals(selectedCategoryCode, ignoreCase = true) }
    }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ext.surfaceFlat)
                    .padding(top = 12.dp, bottom = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.ui_nav_expenses),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LocalThemeToggleAction.current?.let {
                            WarmThemeToggleButton(onClick = it, sizeDp = 36.dp)
                        }
                        if (onOpenPaidExpenses != null) {
                            Surface(
                                shape = CircleShape,
                                color = ext.successBg,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .warmSpringClickable(onClick = onOpenPaidExpenses)
                                    .testTag("expenses.paid.button")
                            ) {
                                Text(
                                    text = if (paidCount > 0) {
                                        "${stringResource(R.string.exp_paid_button)} ($paidCount)"
                                    } else {
                                        stringResource(R.string.exp_paid_button)
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ext.success,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        if (periodLabel.isNotBlank()) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = periodLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CategoryFilterChip(
                        label = stringResource(R.string.ui_common_all),
                        selected = selectedCategoryCode == "all",
                        onClick = { onSelectCategory("all") }
                    )
                    categories.forEach { category ->
                        CategoryFilterChip(
                            label = category.label,
                            selected = selectedCategoryCode.equals(
                                category.code,
                                ignoreCase = true
                            ),
                            onClick = { onSelectCategory(category.code) }
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            WarmPullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                if (filtered.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = UniSplitIcons.Inbox,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = stringResource(R.string.ui_exp_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 14.dp,
                            bottom = 92.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filtered, key = { it.expenseId }) { expense ->
                            WarmCardContainer(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .warmSpringClickable { onOpenExpenseDetail(expense.expenseId) },
                                color = ext.surfaceFlat,
                                shape = RoundedCornerShape(18.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = UniSplitCategoryColors.forCode(
                                                        expense.categoryCode
                                                    )
                                                ) {
                                                    Text(
                                                        text = expense.categoryLabel,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Color.White,
                                                        modifier = Modifier.padding(
                                                            horizontal = 7.dp,
                                                            vertical = 2.dp
                                                        )
                                                    )
                                                }
                                                if (expense.isCancelled) {
                                                    Surface(
                                                        shape = RoundedCornerShape(6.dp),
                                                        color = ext.errorBg
                                                    ) {
                                                        Text(
                                                            text = stringResource(
                                                                R.string.ui_status_cancelled
                                                            ),
                                                            style =
                                                            MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.error,
                                                            modifier = Modifier.padding(
                                                                horizontal = 7.dp,
                                                                vertical = 2.dp
                                                            )
                                                        )
                                                    }
                                                }
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = expense.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                textDecoration = if (expense.isCancelled) {
                                                    TextDecoration.LineThrough
                                                } else {
                                                    TextDecoration.None
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = FidelityMoneyFormatter.formatTry(
                                                expense.amountMinor
                                            ),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = stringResource(
                                                R.string.ui_exp_paid_by_label,
                                                expense.payerName
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = expense.dateLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            WarmBottomNavBar(activeRoute = FidelityRoute.EXPENSES, onSelect = onNavigateTab)
        }

        WarmQuickExpenseFab(
            onClick = onOpenAddExpense,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 78.dp)
        )
    }
}

@Composable
private fun CategoryFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .clip(CircleShape)
            .warmSpringClickable(onClick = onClick),
        shape = CircleShape,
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
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

data class ExpenseFormUiState(
    val isEditing: Boolean = false,
    val title: String = "",
    val amountInput: String = "",
    val dateIso: String = "",
    val payerMemberId: String = "",
    val categoryId: String = "",
    val isEqualSplit: Boolean = true,
    val selectedParticipantIds: Set<String> = emptySet(),
    val customAmounts: Map<String, String> = emptyMap(),
    val editReason: String = "",
    val isSubmitting: Boolean = false
)

@Composable
fun ExpenseFormFidelityScreen(
    form: ExpenseFormUiState,
    categories: List<FidelityCategoryUi>,
    members: List<FidelityMemberItem>,
    onBack: () -> Unit,
    onTitleChanged: (String) -> Unit,
    onAmountChanged: (String) -> Unit,
    onPayerChanged: (String) -> Unit,
    onCategoryChanged: (String) -> Unit,
    onSplitModeChanged: (Boolean) -> Unit,
    onParticipantToggled: (String) -> Unit,
    onCustomAmountChanged: (String, String) -> Unit,
    onEditReasonChanged: (String) -> Unit,
    onSave: () -> Unit,
    onCancelExpense: (() -> Unit)? = null,
    onDateChanged: ((String) -> Unit)? = null,
    pendingReceiptBytes: ByteArray? = null,
    existingReceiptBytes: ByteArray? = null,
    hasExistingReceipt: Boolean = false,
    onPickFromGallery: (() -> Unit)? = null,
    onCaptureFromCamera: (() -> Unit)? = null,
    onClearReceipt: (() -> Unit)? = null
) {
    val ext = LocalUniSplitColors.current
    var showCancelConfirm by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }

    val parsedAmountMinor = FidelityMoneyFormatter.parseMinor(form.amountInput)
    val orderedSelectedIds = members.map {
        it.memberId
    }.filter { it in form.selectedParticipantIds }
    val equalPreviewMap: Map<String, Long> =
        remember(parsedAmountMinor, orderedSelectedIds, form.isEqualSplit) {
            if (!form.isEqualSplit || parsedAmountMinor == null || orderedSelectedIds.isEmpty()) {
                emptyMap()
            } else {
                when (
                    val result = ExpenseSplitCalculator.calculateEqualSplits(
                        MinorAmount(parsedAmountMinor),
                        orderedSelectedIds
                    )
                ) {
                    is ExpenseResult.Success -> result.value.associate {
                        it.memberId to it.amount.value
                    }
                    is ExpenseResult.Failure -> emptyMap()
                }
            }
        }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        WarmTopBar(
            title = stringResource(
                if (form.isEditing) R.string.ui_exp_edit_title else R.string.ui_exp_add_title
            ),
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                OutlinedTextField(
                    value = form.title,
                    onValueChange = onTitleChanged,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !form.isSubmitting,
                    shape = RoundedCornerShape(16.dp),
                    colors = warmOutlinedTextFieldColors(),
                    placeholder = { Text(stringResource(R.string.ui_exp_title_placeholder)) }
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.ui_exp_amount_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(
                            value = form.amountInput,
                            onValueChange = onAmountChanged,
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !form.isSubmitting,
                            shape = RoundedCornerShape(14.dp),
                            colors = warmOutlinedTextFieldColors(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            suffix = { Text("₺") }
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.ui_exp_date_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .then(
                                    if (!form.isSubmitting && onDateChanged != null) {
                                        Modifier.warmSpringClickable { showDatePicker = true }
                                    } else {
                                        Modifier
                                    }
                                )
                                .testTag("expense.form.date"),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = form.dateIso.ifBlank { "—" },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // Payer selection
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.ui_exp_payer_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (ext.isDark) {
                        StitchDarkChoice(
                            options = members.map { it.memberId to it.displayName },
                            selectedId = form.payerMemberId,
                            placeholder = stringResource(R.string.ui_exp_payer_label),
                            onSelect = onPayerChanged
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            members.forEach { member ->
                                CategoryFilterChip(
                                    label = member.displayName,
                                    selected = member.memberId == form.payerMemberId,
                                    onClick = { onPayerChanged(member.memberId) }
                                )
                            }
                        }
                    }
                }
            }

            // 3-column Category Grid
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowItems.forEach { cat ->
                                val selected = cat.id == form.categoryId
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .warmSpringClickable { onCategoryChanged(cat.id) },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outline
                                        }
                                    )
                                ) {
                                    Text(
                                        text = cat.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(
                                            vertical = 10.dp,
                                            horizontal = 6.dp
                                        )
                                    )
                                }
                            }
                            repeat(3 - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            if (form.isEditing) {
                item {
                    WarmCardContainer(
                        modifier = Modifier.fillMaxWidth(),
                        color = ext.surfaceFlat,
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.ui_exp_edit_reason_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            OutlinedTextField(
                                value = form.editReason,
                                onValueChange = onEditReasonChanged,
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                colors = warmOutlinedTextFieldColors(),
                                placeholder = {
                                    Text(stringResource(R.string.ui_exp_edit_reason_ph))
                                }
                            )
                        }
                    }
                }
            }

            // Split participants section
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.ui_exp_split_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.ui_exp_split_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = if (orderedSelectedIds.isNotEmpty()) {
                                    stringResource(
                                        R.string.ui_exp_people_count,
                                        orderedSelectedIds.size
                                    )
                                } else {
                                    stringResource(R.string.ui_exp_at_least_one)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (orderedSelectedIds.isNotEmpty()) {
                                    ext.success
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                        }

                        // Equal / Custom segmented toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SegmentedPillOption(
                                label = stringResource(R.string.ui_exp_equal_split),
                                selected = form.isEqualSplit,
                                onClick = { onSplitModeChanged(true) },
                                modifier = Modifier.weight(1f)
                            )
                            SegmentedPillOption(
                                label = stringResource(R.string.ui_exp_custom_split),
                                selected = !form.isEqualSplit,
                                onClick = { onSplitModeChanged(false) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        members.forEach { member ->
                            val selected = member.memberId in form.selectedParticipantIds
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .alpha(if (selected) 1f else 0.72f),
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.surface
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    }
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .warmSpringClickable {
                                                onParticipantToggled(member.memberId)
                                            },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(width = 24.dp, height = 20.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(
                                                    if (selected) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        Color.Transparent
                                                    }
                                                )
                                                .border(
                                                    width = 1.5.dp,
                                                    color = if (selected) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.outline
                                                    },
                                                    shape = RoundedCornerShape(6.dp)
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (selected) {
                                                Icon(
                                                    imageVector = UniSplitIcons.Plus,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = member.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    if (!selected) {
                                        Text(
                                            text = stringResource(R.string.ui_exp_not_sharing),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else if (form.isEqualSplit) {
                                        val shareMinor = equalPreviewMap[member.memberId]
                                        Text(
                                            text =
                                            shareMinor?.let(FidelityMoneyFormatter::formatTry)
                                                ?: "—",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    } else {
                                        OutlinedTextField(
                                            value = form.customAmounts[member.memberId].orEmpty(),
                                            onValueChange = {
                                                onCustomAmountChanged(member.memberId, it)
                                            },
                                            modifier = Modifier.width(104.dp),
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = KeyboardType.Decimal
                                            ),
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Exact match / remaining / excess indicator
                        if (parsedAmountMinor != null && orderedSelectedIds.isNotEmpty()) {
                            val sumMinor = if (form.isEqualSplit) {
                                equalPreviewMap.values.sum()
                            } else {
                                orderedSelectedIds.sumOf { id ->
                                    FidelityMoneyFormatter.parseMinor(
                                        form.customAmounts[id].orEmpty()
                                    )
                                        ?: 0L
                                }
                            }
                            val diff = parsedAmountMinor - sumMinor
                            val statusText = when {
                                diff == 0L -> stringResource(
                                    R.string.ui_exp_exact_match,
                                    FidelityMoneyFormatter.formatTry(sumMinor)
                                )
                                diff > 0L -> stringResource(
                                    R.string.ui_exp_remaining,
                                    FidelityMoneyFormatter.formatTry(diff)
                                )
                                else -> stringResource(
                                    R.string.ui_exp_excess,
                                    FidelityMoneyFormatter.formatTry(-diff)
                                )
                            }
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (diff ==
                                    0L
                                ) {
                                    ext.success
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                        }
                    }
                }
            }

            // Honest Coming Soon Receipt Card (no fake upload)
            item {
                if (onPickFromGallery != null && onCaptureFromCamera != null) {
                    ExpenseReceiptCard(
                        previewBytes = pendingReceiptBytes ?: existingReceiptBytes,
                        hasExistingReceipt = hasExistingReceipt,
                        enabled = !form.isSubmitting,
                        onPickFromGallery = onPickFromGallery,
                        onCaptureFromCamera = onCaptureFromCamera,
                        onClearReceipt = { onClearReceipt?.invoke() }
                    )
                } else {
                    WarmCardContainer(
                        modifier = Modifier.fillMaxWidth().alpha(0.88f),
                        color = ext.surfaceFlat,
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = UniSplitIcons.Receipt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.ui_exp_receipt_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            item {
                WarmPrimaryButton(
                    text = stringResource(
                        if (form.isEditing) R.string.ui_exp_save_changes else R.string.ui_exp_save
                    ),
                    onClick = onSave,
                    enabled = !form.isSubmitting,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (form.isEditing && onCancelExpense != null) {
                item {
                    WarmOutlinedButton(
                        text = stringResource(R.string.ui_exp_cancel_expense),
                        onClick = { showCancelConfirm = true },
                        enabled = !form.isSubmitting,
                        borderColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.error,
                        containerColor = ext.errorBg,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (showDatePicker && onDateChanged != null) {
        ExpenseDatePickerDialog(
            initialDateIso = form.dateIso,
            onDateSelected = onDateChanged,
            onDismiss = { showDatePicker = false }
        )
    }

    if (showCancelConfirm && onCancelExpense != null) {
        WarmConfirmDialog(
            title = stringResource(R.string.ui_exp_cancel_confirm_title),
            description = stringResource(R.string.ui_exp_cancel_confirm_desc),
            confirmLabel = stringResource(R.string.ui_common_confirm),
            dismissLabel = stringResource(R.string.ui_common_cancel),
            onConfirm = {
                showCancelConfirm = false
                onCancelExpense()
            },
            onDismiss = { showCancelConfirm = false },
            isDestructive = true
        )
    }
}

@Composable
fun ExpenseDetailFidelityScreen(
    expense: FidelityExpenseItemUi,
    onBack: () -> Unit,
    onEdit: (() -> Unit)? = null,
    receiptBytes: ByteArray? = null,
    onLoadReceipt: ((String) -> Unit)? = null
) {
    val ext = LocalUniSplitColors.current
    LaunchedEffect(expense.receiptPath) {
        expense.receiptPath?.takeIf(String::isNotBlank)?.let { path ->
            onLoadReceipt?.invoke(path)
        }
    }
    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        WarmTopBar(
            title = stringResource(R.string.ui_exp_detail_title),
            onBack = onBack,
            trailing = {
                val canEdit = expense.isCreator && !expense.isCancelled && !expense.isSettled
                if (canEdit && onEdit != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .warmSpringClickable(onClick = onEdit)
                            .testTag("expense.detail.edit")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = UniSplitIcons.Edit,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.ui_common_edit),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                WarmCardContainer(
                    modifier = Modifier.fillMaxWidth().alpha(if (expense.isCancelled) 0.8f else 1f)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                shape = CircleShape,
                                color = UniSplitCategoryColors.forCode(expense.categoryCode)
                            ) {
                                Text(
                                    text = expense.categoryLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            if (expense.isCancelled) {
                                Surface(shape = CircleShape, color = ext.errorBg) {
                                    Text(
                                        text = stringResource(R.string.ui_status_cancelled),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.padding(
                                            horizontal = 10.dp,
                                            vertical = 4.dp
                                        )
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = expense.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            textDecoration = if (expense.isCancelled) {
                                TextDecoration.LineThrough
                            } else {
                                TextDecoration.None
                            },
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = FidelityMoneyFormatter.formatTry(expense.amountMinor),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${expense.payerName} — ${expense.dateLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Share Breakdown
            if (!expense.receiptPath.isNullOrBlank()) {
                item {
                    ExpenseDetailReceiptCard(receiptBytes = receiptBytes)
                }
            }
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
                        Text(
                            text = stringResource(R.string.ui_exp_share_breakdown),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        expense.shares.forEach { share ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = share.memberName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = FidelityMoneyFormatter.formatTry(share.amountMinor),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // Immutable Revision History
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
                            text = stringResource(R.string.ui_exp_revision_history),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        expense.revisions.forEachIndexed { index, rev ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = rev.actionLabel,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                rev.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                                    Text(
                                        text = "${stringResource(
                                            R.string.ui_exp_edit_reason_label
                                        )}: $reason",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Text(
                                    text = "${rev.actorName} — ${rev.dateLabel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (index != expense.revisions.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SegmentedPillOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .warmSpringClickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        shadowElevation = if (selected) 1.dp else 0.dp
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp)
        )
    }
}
