package com.unisplit.presentation.uifidelity.model

enum class FidelityRoute {
    HOUSE_NONE,
    HOUSE_CREATE,
    HOUSE_JOIN,
    HOUSE_MANAGE,
    DASHBOARD,
    EXPENSES,
    PAID_EXPENSES,
    EXPENSE_FORM,
    EXPENSE_DETAIL,
    DEBTS,
    DEBT_DETAIL,
    PAYMENTS,
    PAYMENT_FORM,
    PAYMENT_CORRECTION,
    REPORTS,
    NOTIFICATIONS,
    PROFILE
}

enum class UiOverlayState {
    EMPTY,
    OFFLINE,
    ERROR,
    UNAUTHORIZED,
    SESSION_EXPIRED,
    FINANCIAL_BLOCKED
}

enum class FidelityToastType {
    INFO,
    SUCCESS,
    ERROR,
    WARNING
}

data class FidelityToast(val id: Long, val message: String, val type: FidelityToastType)

enum class FidelityLanguage(val code: String, val isRtl: Boolean) {
    TR("tr", false),
    EN("en", false),
    AR("ar", true)
}

enum class FidelityThemeMode {
    LIGHT,
    DARK
}

data class FidelityMemberItem(val memberId: String, val displayName: String, val isOwner: Boolean) {
    val initials: String
        get() = displayName.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .take(2)
            .mapNotNull { it.firstOrNull()?.uppercase() }
            .joinToString("")
            .ifBlank { "?" }
}

data class FidelityHouseholdUi(
    val householdId: String,
    val name: String,
    val currentMemberId: String,
    val isCurrentUserOwner: Boolean,
    val createdDateLabel: String,
    val activeInviteCode: String?,
    val members: List<FidelityMemberItem>,
    val maxMembers: Int = 20
)

data class FidelityCategoryUi(val id: String, val code: String, val label: String)

data class FidelityExpenseShareUi(
    val memberId: String,
    val memberName: String,
    val amountMinor: Long
)

data class FidelityExpenseRevisionUi(
    val actionLabel: String,
    val actorName: String,
    val dateLabel: String,
    val reason: String? = null
)

data class FidelityExpenseItemUi(
    val expenseId: String,
    val title: String,
    val categoryCode: String,
    val categoryLabel: String,
    val amountMinor: Long,
    val payerMemberId: String,
    val payerName: String,
    val dateLabel: String,
    val isCreator: Boolean,
    val isCancelled: Boolean,
    val shares: List<FidelityExpenseShareUi>,
    val revisions: List<FidelityExpenseRevisionUi>,
    val isSettled: Boolean = false,
    val settledAt: String? = null,
    val receiptPath: String? = null
)

data class FidelityDebtPairUi(
    val otherMemberId: String,
    val otherName: String,
    val iOwe: Boolean,
    val totalAmountMinor: Long,
    val rolloverMinor: Long?,
    val pendingReservedMinor: Long,
    val payableMinor: Long,
    val note: String
)

enum class FidelitySettlementStatus {
    PENDING,
    CONFIRMED,
    REJECTED,
    CANCELLED,
    REVERSAL,
    UNKNOWN
}

data class FidelitySettlementUi(
    val settlementId: String,
    val payerMemberId: String,
    val payerName: String,
    val receiverMemberId: String,
    val receiverName: String,
    val amountMinor: Long,
    val dateLabel: String,
    val status: FidelitySettlementStatus,
    val reason: String,
    val isCurrentUserReceiver: Boolean,
    val isCurrentUserPayer: Boolean,
    val isReversed: Boolean = false,
    val receiptPath: String? = null,
    val receiptFileName: String? = null,
    val receiptPending: Boolean = false
)

data class FidelityCorrectionUi(
    val settlementId: String,
    val payerName: String,
    val receiverName: String,
    val originalAmountMinor: Long,
    val dateLabel: String,
    val reason: String,
    val receiverApproved: Boolean,
    val debtorApproved: Boolean,
    val canSubmit: Boolean
)

data class FidelityReportCategorySlice(
    val categoryCode: String,
    val categoryLabel: String,
    val amountMinor: Long,
    val percent: Int
)

data class FidelityReportMemberRow(
    val memberId: String,
    val memberName: String,
    val paidMinor: Long,
    val shareMinor: Long,
    val netMinor: Long
)

data class FidelityReportPeriodUi(
    val periodId: String,
    val periodLabel: String,
    val isOpen: Boolean,
    val totalHouseMinor: Long,
    val myShareMinor: Long,
    val carriedOverMinor: Long,
    val approvedPaymentsMinor: Long,
    val nextPeriodMinor: Long,
    val categories: List<FidelityReportCategorySlice>,
    val members: List<FidelityReportMemberRow>
)

data class FidelityNotificationUi(
    val id: String,
    val title: String,
    val body: String,
    val timeLabel: String,
    val isRead: Boolean
)

data class FidelityDashboardSummaryUi(
    val currentUserDisplayName: String,
    val netBalanceMinor: Long?,
    val totalDebtMinor: Long?,
    val totalReceivableMinor: Long?,
    val monthlyHouseTotalMinor: Long?,
    val myShareMinor: Long?,
    val pendingPaymentsCount: Int,
    val unreadNotificationsCount: Int?
)
