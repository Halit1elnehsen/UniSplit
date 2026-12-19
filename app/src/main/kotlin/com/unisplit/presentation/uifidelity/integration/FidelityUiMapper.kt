package com.unisplit.presentation.uifidelity.integration

import com.unisplit.domain.balance.BalancePeriod
import com.unisplit.domain.balance.HouseholdBalance
import com.unisplit.domain.balance.HouseholdPeriodBalance
import com.unisplit.domain.expense.ExpenseRevision
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.settlement.SettlementRecord
import com.unisplit.presentation.dashboard.DashboardUiState
import com.unisplit.presentation.uifidelity.model.FidelityCategoryUi
import com.unisplit.presentation.uifidelity.model.FidelityDashboardSummaryUi
import com.unisplit.presentation.uifidelity.model.FidelityDebtPairUi
import com.unisplit.presentation.uifidelity.model.FidelityExpenseItemUi
import com.unisplit.presentation.uifidelity.model.FidelityExpenseRevisionUi
import com.unisplit.presentation.uifidelity.model.FidelityExpenseShareUi
import com.unisplit.presentation.uifidelity.model.FidelityHouseholdUi
import com.unisplit.presentation.uifidelity.model.FidelityMemberItem
import com.unisplit.presentation.uifidelity.model.FidelitySettlementStatus
import com.unisplit.presentation.uifidelity.model.FidelitySettlementUi
import java.time.ZoneId

internal object FidelityUiMapper {
    fun dashboardSummary(state: DashboardUiState): FidelityDashboardSummaryUi {
        val household = state.household
        val balance = state.balance
        val currentMemberId = household?.currentMemberId
        val memberBalance = if (currentMemberId != null && balance != null) {
            balance.members.firstOrNull { it.memberId == currentMemberId }
        } else {
            null
        }
        val net = memberBalance?.netReceivableMinor
        val debt = if (currentMemberId != null && balance != null) {
            balance.pairs.asSequence()
                .filter { it.debtorMemberId == currentMemberId }
                .fold(0L) { total, pair -> Math.addExact(total, pair.amount.value) }
        } else {
            null
        }
        val receivable = if (currentMemberId != null && balance != null) {
            balance.pairs.asSequence()
                .filter { it.creditorMemberId == currentMemberId }
                .fold(0L) { total, pair -> Math.addExact(total, pair.amount.value) }
        } else {
            null
        }
        val displayName = household?.members
            ?.firstOrNull { it.memberId == currentMemberId }
            ?.displayName
            .orEmpty()
        return FidelityDashboardSummaryUi(
            currentUserDisplayName = displayName,
            netBalanceMinor = net,
            totalDebtMinor = debt,
            totalReceivableMinor = receivable,
            monthlyHouseTotalMinor = null,
            myShareMinor = null,
            pendingPaymentsCount = state.settlements.count { it.status == STATUS_PENDING },
            unreadNotificationsCount = null
        )
    }

    fun household(snapshot: HouseholdSnapshot, activeInviteCode: String?): FidelityHouseholdUi =
        FidelityHouseholdUi(
            householdId = snapshot.householdId,
            name = snapshot.name,
            currentMemberId = snapshot.currentMemberId,
            isCurrentUserOwner = snapshot.members
                .firstOrNull { it.memberId == snapshot.currentMemberId }
                ?.role.equals(ROLE_OWNER, ignoreCase = true),
            createdDateLabel = "",
            activeInviteCode = activeInviteCode,
            members = snapshot.members.map {
                FidelityMemberItem(it.memberId, it.displayName, it.role.equals(ROLE_OWNER, true))
            }
        )

    fun categories(state: DashboardUiState): List<FidelityCategoryUi> = state.categories.map {
        FidelityCategoryUi(id = it.id, code = it.code, label = it.label)
    }

    fun expenses(
        state: DashboardUiState,
        revisionHistory: Map<String, List<ExpenseRevision>> = emptyMap()
    ): List<FidelityExpenseItemUi> {
        val household = state.household ?: return emptyList()
        val memberNames = household.members.associate { it.memberId to it.displayName }
        val categoryById = state.categories.associateBy { it.id }
        return state.expenses.map { expense ->
            val revision = expense.currentRevision
            val category = categoryById[revision.categoryId]
            FidelityExpenseItemUi(
                expenseId = expense.expenseId,
                title = revision.description.ifBlank { category?.label.orEmpty() },
                categoryCode = category?.code.orEmpty(),
                categoryLabel = category?.label.orEmpty(),
                amountMinor = revision.amount.value,
                payerMemberId = revision.payerMemberId,
                payerName = memberNames[revision.payerMemberId].orEmpty(),
                dateLabel = revision.expenseDateIso,
                isCreator = expense.createdByMemberId == household.currentMemberId,
                isCancelled = revision.status.equals(STATUS_CANCELLED, ignoreCase = true),
                shares = revision.splits.map { split ->
                    FidelityExpenseShareUi(
                        memberId = split.memberId,
                        memberName = memberNames[split.memberId].orEmpty(),
                        amountMinor = split.amount.value
                    )
                },
                revisions = revisionHistory[expense.expenseId].orEmpty().map { item ->
                    FidelityExpenseRevisionUi(
                        actionLabel = item.status,
                        actorName = memberNames[item.changedByMemberId].orEmpty(),
                        dateLabel = item.createdAt,
                        reason = item.reason.takeIf(String::isNotBlank)
                    )
                }
            )
        }
    }

    fun settlements(state: DashboardUiState): List<FidelitySettlementUi> {
        val household = state.household ?: return emptyList()
        val memberNames = household.members.associate { it.memberId to it.displayName }
        return state.settlements.map { item -> item.toUi(household.currentMemberId, memberNames) }
    }

    @Suppress("ReturnCount")
    fun debts(
        state: DashboardUiState,
        periodBalance: HouseholdPeriodBalance? = null,
        period: BalancePeriod = currentPeriod()
    ): List<FidelityDebtPairUi> {
        val household = state.household ?: return emptyList()
        val balance = state.balance ?: return emptyList()
        val currentMemberId = household.currentMemberId
        val memberNames = household.members.associate { it.memberId to it.displayName }
        val grouped = balance.pairs.mapNotNull { pair ->
            val (otherMemberId, iOwe) = when (currentMemberId) {
                pair.debtorMemberId -> pair.creditorMemberId to true
                pair.creditorMemberId -> pair.debtorMemberId to false
                else -> return@mapNotNull null
            }
            val reserved = if (iOwe) {
                state.settlements.asSequence()
                    .filter {
                        it.payerMemberId == currentMemberId &&
                            it.receiverMemberId == otherMemberId &&
                            it.status == STATUS_PENDING
                    }
                    .fold(0L) { total, settlement ->
                        Math.addExact(total, settlement.amount.value)
                    }
            } else {
                0L
            }
            val totalAmount = pair.amount.value
            FidelityDebtPairUi(
                otherMemberId = otherMemberId,
                otherName = memberNames[otherMemberId].orEmpty(),
                iOwe = iOwe,
                totalAmountMinor = totalAmount,
                rolloverMinor = periodBalance?.rolloverFor(
                    period,
                    currentMemberId,
                    otherMemberId,
                    iOwe
                ),
                pendingReservedMinor = reserved,
                payableMinor = if (iOwe) (totalAmount - reserved).coerceAtLeast(0L) else 0L,
                note = ""
            )
        }
        return grouped.sortedWith(
            compareBy<FidelityDebtPairUi> {
                !it.iOwe
            }.thenBy { it.otherName }
        )
    }

    private fun SettlementRecord.toUi(currentMemberId: String, memberNames: Map<String, String>) =
        FidelitySettlementUi(
            settlementId = settlementId,
            payerMemberId = payerMemberId,
            payerName = memberNames[payerMemberId].orEmpty(),
            receiverMemberId = receiverMemberId,
            receiverName = memberNames[receiverMemberId].orEmpty(),
            amountMinor = amount.value,
            dateLabel = createdAt,
            status = status.toFidelityStatus(),
            reason = reason,
            isCurrentUserReceiver = currentMemberId == receiverMemberId,
            isCurrentUserPayer = currentMemberId == payerMemberId,
            isReversed = reversed
        )

    @Suppress("ReturnCount")
    private fun HouseholdPeriodBalance.rolloverFor(
        period: BalancePeriod,
        currentMemberId: String,
        otherMemberId: String,
        iOwe: Boolean
    ): Long? {
        if (this.period != period) return null
        val low = minOf(currentMemberId, otherMemberId)
        val high = maxOf(currentMemberId, otherMemberId)
        val opening = pairs.firstOrNull { it.lowMemberId == low && it.highMemberId == high }
            ?.openingMinor ?: return 0L
        val currentOwesSign = if (currentMemberId == low) opening > 0 else opening < 0
        return if (currentOwesSign == iOwe) kotlin.math.abs(opening) else 0L
    }

    private fun String.toFidelityStatus(): FidelitySettlementStatus = when (lowercase()) {
        STATUS_PENDING -> FidelitySettlementStatus.PENDING
        STATUS_CONFIRMED -> FidelitySettlementStatus.CONFIRMED
        STATUS_REJECTED -> FidelitySettlementStatus.REJECTED
        STATUS_CANCELLED -> FidelitySettlementStatus.CANCELLED
        STATUS_REVERSAL -> FidelitySettlementStatus.REVERSAL
        else -> FidelitySettlementStatus.UNKNOWN
    }

    private fun currentPeriod(): BalancePeriod {
        val date = java.time.LocalDate.now(ZoneId.of(EUROPE_ISTANBUL))
        return BalancePeriod(date.year, date.monthValue)
    }

    private const val ROLE_OWNER = "owner"
    private const val STATUS_PENDING = "pending"
    private const val STATUS_CONFIRMED = "confirmed"
    private const val STATUS_REJECTED = "rejected"
    private const val STATUS_CANCELLED = "cancelled"
    private const val STATUS_REVERSAL = "reversal"
    private const val EUROPE_ISTANBUL = "Europe/Istanbul"
}
