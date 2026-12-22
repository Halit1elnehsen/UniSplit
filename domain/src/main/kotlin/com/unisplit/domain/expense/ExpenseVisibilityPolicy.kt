package com.unisplit.domain.expense

import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/**
 * Pure domain visibility rules for Active Expenses vs. Paid Expenses.
 * - Fully settled active expenses are removed from Active Expenses immediately.
 * - On the Paid Expenses page, they remain visible for 7 days after settledAt,
 *   then are automatically hidden while immutable financial history is preserved.
 */
object ExpenseVisibilityPolicy {
    const val HIDE_SETTLED_AFTER_DAYS: Long = 7L
    private const val MILLIS_PER_DAY: Long = 24L * 60L * 60L * 1_000L
    const val HIDE_SETTLED_AFTER_MILLIS: Long = HIDE_SETTLED_AFTER_DAYS * MILLIS_PER_DAY

    fun isFullyPaid(expense: ExpenseSummary): Boolean =
        expense.isSettled && expense.currentRevision.status == "active"

    fun isHiddenFromPaidList(expense: ExpenseSummary, nowEpochMillis: Long): Boolean {
        val settledAtMillis = parseIsoTimestampMillis(expense.settledAt)
        return isFullyPaid(expense) &&
            settledAtMillis != null &&
            nowEpochMillis - settledAtMillis >= HIDE_SETTLED_AFTER_MILLIS
    }

    fun filterActiveList(expenses: List<ExpenseSummary>): List<ExpenseSummary> =
        expenses.filterNot(::isFullyPaid)

    fun filterPaidExpenses(
        expenses: List<ExpenseSummary>,
        nowEpochMillis: Long
    ): List<ExpenseSummary> = expenses.filter {
        isFullyPaid(it) && !isHiddenFromPaidList(it, nowEpochMillis)
    }

    internal fun parseIsoTimestampMillis(iso: String?): Long? {
        val raw = iso?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return try {
            Instant.parse(raw).toEpochMilli()
        } catch (_: DateTimeParseException) {
            try {
                OffsetDateTime.parse(raw).toInstant().toEpochMilli()
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }
}
