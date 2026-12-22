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
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.unisplit.R
import com.unisplit.presentation.uifidelity.components.LocalThemeToggleAction
import com.unisplit.presentation.uifidelity.components.UniSplitIcons
import com.unisplit.presentation.uifidelity.components.WarmAnimatedMinorAmountText
import com.unisplit.presentation.uifidelity.components.WarmBottomNavBar
import com.unisplit.presentation.uifidelity.components.WarmCardContainer
import com.unisplit.presentation.uifidelity.components.WarmOutlinedButton
import com.unisplit.presentation.uifidelity.components.WarmPullToRefreshBox
import com.unisplit.presentation.uifidelity.components.WarmQuickExpenseFab
import com.unisplit.presentation.uifidelity.components.WarmThemeToggleButton
import com.unisplit.presentation.uifidelity.components.warmSpringClickable
import com.unisplit.presentation.uifidelity.model.FidelityDashboardSummaryUi
import com.unisplit.presentation.uifidelity.model.FidelityExpenseItemUi
import com.unisplit.presentation.uifidelity.model.FidelityMoneyFormatter
import com.unisplit.presentation.uifidelity.model.FidelityRoute
import com.unisplit.presentation.uifidelity.theme.LocalUniSplitColors
import com.unisplit.presentation.uifidelity.theme.UniSplitCategoryColors

@Composable
@Suppress("CyclomaticComplexMethod")
fun DashboardFidelityScreen(
    householdName: String,
    summary: FidelityDashboardSummaryUi,
    recentExpenses: List<FidelityExpenseItemUi>,
    onOpenHouseholdManage: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenDebtsOwe: () -> Unit,
    onOpenDebtsOwed: () -> Unit,
    onOpenRecordPayment: () -> Unit,
    onOpenPayments: () -> Unit,
    onOpenAllExpenses: () -> Unit,
    onOpenExpenseDetail: (String) -> Unit,
    onOpenAddExpense: () -> Unit,
    onNavigateTab: (FidelityRoute) -> Unit,
    isRefreshing: Boolean = false,
    onRefresh: () -> Unit = {}
) {
    val ext = LocalUniSplitColors.current
    val isNetPositive = summary.netBalanceMinor?.let { it >= 0L }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Greeting & Household Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            R.string.ui_dash_greeting_named,
                            summary.currentUserDisplayName
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .warmSpringClickable(onClick = onOpenHouseholdManage)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = householdName,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            imageVector = UniSplitIcons.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                val onToggleTheme = LocalThemeToggleAction.current
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    onToggleTheme?.let {
                        WarmThemeToggleButton(onClick = it, sizeDp = 40.dp)
                    }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(ext.surfaceFlat)
                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                            .warmSpringClickable(onClick = onOpenNotifications),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = UniSplitIcons.Bell,
                            contentDescription = stringResource(R.string.ui_notif_title),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                        if ((summary.unreadNotificationsCount ?: 0) > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.error),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = summary.unreadNotificationsCount!!.coerceAtMost(
                                        9
                                    ).toString(),
                                    color = Color.White,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            WarmPullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Hero Net Balance Card
                    item {
                        WarmCardContainer(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(24.dp)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.ui_dash_net_balance),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Surface(
                                        shape = CircleShape,
                                        color = when (isNetPositive) {
                                            true -> ext.successBg
                                            false -> ext.errorBg
                                            null -> MaterialTheme.colorScheme.surfaceVariant
                                        }
                                    ) {
                                        Text(
                                            text = stringResource(
                                                when (isNetPositive) {
                                                    true -> R.string.ui_dash_badge_creditor
                                                    false -> R.string.ui_dash_badge_debtor
                                                    null -> R.string.ui_dash_badge_unknown
                                                }
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = when (isNetPositive) {
                                                true -> ext.success
                                                false -> MaterialTheme.colorScheme.error
                                                null -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.padding(
                                                horizontal = 10.dp,
                                                vertical = 3.dp
                                            )
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                WarmAnimatedMinorAmountText(
                                    amountMinor = summary.netBalanceMinor,
                                    formatter = FidelityMoneyFormatter::formatSignedTry,
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontSize = 30.sp,
                                        lineHeight = 36.sp,
                                        textDirection = TextDirection.Ltr
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.testTag("dashboard-net-balance-amount")
                                )
                                Spacer(Modifier.height(14.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    BalanceMiniCard(
                                        label = stringResource(R.string.ui_dash_total_debt),
                                        amountMinor = summary.totalDebtMinor,
                                        amountTestTag = "dashboard-total-debt-amount",
                                        arrow = "↗",
                                        backgroundColor = ext.errorBg,
                                        contentColor = MaterialTheme.colorScheme.error,
                                        onClick = onOpenDebtsOwe,
                                        modifier = Modifier.weight(1f)
                                    )
                                    BalanceMiniCard(
                                        label = stringResource(R.string.ui_dash_total_receivable),
                                        amountMinor = summary.totalReceivableMinor,
                                        amountTestTag = "dashboard-total-receivable-amount",
                                        arrow = "↙",
                                        backgroundColor = ext.successBg,
                                        contentColor = ext.success,
                                        onClick = onOpenDebtsOwed,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    // Monthly House Total & My Share
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            WarmCardContainer(
                                modifier = Modifier.weight(1f),
                                color = ext.surfaceFlat,
                                shape = RoundedCornerShape(18.dp)
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text(
                                        text = stringResource(R.string.ui_dash_monthly_house_total),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    WarmAnimatedMinorAmountText(
                                        amountMinor = summary.monthlyHouseTotalMinor,
                                        formatter = FidelityMoneyFormatter::formatTry,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            textDirection = TextDirection.Ltr
                                        ),
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.testTag(
                                            "dashboard-monthly-total-amount"
                                        )
                                    )
                                }
                            }
                            WarmCardContainer(
                                modifier = Modifier.weight(1f),
                                color = ext.surfaceFlat,
                                shape = RoundedCornerShape(18.dp)
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text(
                                        text = stringResource(R.string.ui_dash_my_share),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    WarmAnimatedMinorAmountText(
                                        amountMinor = summary.myShareMinor,
                                        formatter = FidelityMoneyFormatter::formatTry,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            textDirection = TextDirection.Ltr
                                        ),
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.testTag("dashboard-my-share-amount")
                                    )
                                }
                            }
                        }
                    }

                    // Quick Action: Record Payment
                    item {
                        WarmOutlinedButton(
                            text = stringResource(R.string.ui_dash_record_payment),
                            leadingIcon = UniSplitIcons.Check,
                            onClick = onOpenRecordPayment,
                            modifier = Modifier.fillMaxWidth().then(
                                if (ext.isDark) Modifier.height(38.dp) else Modifier
                            )
                        )
                    }

                    // Pending Payments Banner (always clickable)
                    item {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .warmSpringClickable(onClick = onOpenPayments),
                            shape = RoundedCornerShape(18.dp),
                            color = ext.warningBg
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(ext.warning),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = summary.pendingPaymentsCount.toString(),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color.White
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.ui_dash_pending_payments),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = ext.warning
                                    )
                                    Text(
                                        text = stringResource(R.string.ui_dash_pending_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.warning.copy(alpha = 0.85f)
                                    )
                                }
                                Icon(
                                    imageVector = UniSplitIcons.ArrowRight,
                                    contentDescription = null,
                                    tint = ext.warning,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    // Recent Activity
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.ui_dash_recent_activity),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = stringResource(R.string.ui_dash_see_all),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .warmSpringClickable(onClick = onOpenAllExpenses)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }

                            if (recentExpenses.isEmpty()) {
                                WarmCardContainer(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = ext.surfaceFlat,
                                    shape = RoundedCornerShape(18.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.ui_dash_no_recent_expenses),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            } else {
                                WarmCardContainer(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = ext.surfaceFlat,
                                    shape = RoundedCornerShape(18.dp)
                                ) {
                                    Column {
                                        recentExpenses.take(3).forEachIndexed { index, expense ->
                                            RecentExpenseRow(
                                                expense = expense,
                                                onClick = { onOpenExpenseDetail(expense.expenseId) }
                                            )
                                            if (index != recentExpenses.take(3).lastIndex) {
                                                HorizontalDivider(
                                                    color = MaterialTheme.colorScheme.outline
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

            WarmBottomNavBar(activeRoute = FidelityRoute.DASHBOARD, onSelect = onNavigateTab)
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
private fun RecentExpenseRow(expense: FidelityExpenseItemUi, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .warmSpringClickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(UniSplitCategoryColors.forCode(expense.categoryCode)),
                contentAlignment = Alignment.Center
            ) {
                val badgeLabel = expense.categoryLabel.trim().take(2).let { raw ->
                    if (raw.length >= 2) {
                        raw.substring(0, 1).uppercase() + raw.substring(1).lowercase()
                    } else {
                        raw.uppercase()
                    }
                }
                Text(
                    text = badgeLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = expense.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${expense.payerName} — ${expense.dateLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = FidelityMoneyFormatter.formatTry(expense.amountMinor),
            style = MaterialTheme.typography.titleSmall.copy(
                textDirection = TextDirection.Ltr
            ),
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun BalanceMiniCard(
    label: String,
    amountMinor: Long?,
    amountTestTag: String,
    arrow: String,
    backgroundColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .warmSpringClickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = backgroundColor
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = arrow,
                    style = MaterialTheme.typography.labelMedium,
                    color = contentColor
                )
            }
            Spacer(Modifier.height(4.dp))
            WarmAnimatedMinorAmountText(
                amountMinor = amountMinor,
                formatter = FidelityMoneyFormatter::formatTry,
                style = MaterialTheme.typography.titleMedium.copy(
                    textDirection = TextDirection.Ltr
                ),
                fontWeight = FontWeight.ExtraBold,
                color = contentColor,
                modifier = Modifier.testTag(amountTestTag)
            )
        }
    }
}
