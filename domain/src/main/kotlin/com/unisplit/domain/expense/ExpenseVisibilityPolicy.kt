package com.unisplit.domain.expense

import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/**
 * Pure domain visibility rules for Active Expenses vs. Paid Expenses.
 * Fully settled expenses stay visible in Active Expenses for 7 days and are then
 * automatically hidden from the active list while remaining permanently accessible
 * on the Paid Expenses screen (preserving immutable financial history).
 */
object ExpenseVisibilityPolicy {
    const val HIDE_SETTLED_AFTER_DAYS: Long = 7L
    private const val MILLIS_PER_DAY: Long = 24L * 60L * 60L * 1_000L
    const val HIDE_SETTLED_AFTER_MILLIS: Long = HIDE_SETTLED_AFTER_DAYS * MILLIS_PER_DAY

    fun isHiddenFromActiveList(expense: ExpenseSummary, nowEpochMillis: Long): Boolean {
        val settledAtMillis = parseIsoTimestampMillis(expense.settledAt)
        return expense.isSettled &&
            expense.currentRevision.status == "active" &&
            settledAtMillis != null &&
            nowEpochMillis - settledAtMillis >= HIDE_SETTLED_AFTER_MILLIS
    }

    fun filterActiveList(
        expenses: List<ExpenseSummary>,
        nowEpochMillis: Long
    ): List<ExpenseSummary> = expenses.filterNot { isHiddenFromActiveList(it, nowEpochMillis) }

    fun filterPaidExpenses(expenses: List<ExpenseSummary>): List<ExpenseSummary> =
        expenses.filter { it.isSettled && it.currentRevision.status == "active" }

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
