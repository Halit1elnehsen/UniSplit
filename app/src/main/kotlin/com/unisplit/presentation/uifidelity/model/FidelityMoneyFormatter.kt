package com.unisplit.presentation.uifidelity.model

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * Exact integer kuruş (Long) money formatting and parsing using BigDecimal.
 * Floating-point types (Float/Double) are strictly forbidden.
 */
object FidelityMoneyFormatter {
    private val HUNDRED = BigDecimal("100")
    private val TR_LOCALE = Locale.forLanguageTag("tr-TR")

    fun formatTry(minorUnits: Long): String {
        val negative = minorUnits < 0L
        val absMinor = if (minorUnits == Long.MIN_VALUE) {
            BigDecimal(Long.MAX_VALUE).add(BigDecimal.ONE)
        } else {
            BigDecimal(kotlin.math.abs(minorUnits))
        }
        val major = absMinor.divide(HUNDRED, 2, RoundingMode.UNNECESSARY)
        val symbols = DecimalFormatSymbols(TR_LOCALE)
        val formatter = DecimalFormat("#,##0.00", symbols).apply {
            roundingMode = RoundingMode.UNNECESSARY
        }
        val prefix = if (negative) "-" else ""
        return "$prefix${formatter.format(major)} ₺"
    }

    fun formatSignedTry(minorUnits: Long): String = when {
        minorUnits > 0L -> "+${formatTry(minorUnits)}"
        else -> formatTry(minorUnits)
    }

    fun parseMinor(raw: String): Long? {
        val cleaned = raw.normalizeDigits().trim()
            .replace(" ", "")
            .replace('\u066B', '.')
            .replace(',', '.')
        if (cleaned.isEmpty() || !Regex("^\\d+(\\.\\d{1,2})?$").matches(cleaned)) return null
        return runCatching {
            BigDecimal(cleaned)
                .movePointRight(2)
                .setScale(0, RoundingMode.UNNECESSARY)
                .longValueExact()
        }.getOrNull()
    }

    private fun String.normalizeDigits(): String = buildString(length) {
        for (character in this@normalizeDigits) {
            when (character) {
                in '\u0660'..'\u0669' -> append('0' + (character - '\u0660'))
                in '\u06F0'..'\u06F9' -> append('0' + (character - '\u06F0'))
                else -> append(character)
            }
        }
    }
}
