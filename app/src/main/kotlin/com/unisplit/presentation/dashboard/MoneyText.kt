package com.unisplit.presentation.dashboard

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

object MoneyText {
    private const val KURUS_PER_LIRA = 100L
    private val amountPattern = Regex("[0-9]+(?:[.,][0-9]{0,2})?")

    fun parseMinor(value: String): Long? {
        val normalized = value.normalizeDigits().trim()
            .replace('\u066B', '.')
            .replace(',', '.')
        if (!amountPattern.matches(normalized)) return null
        return runCatching {
            BigDecimal(normalized)
                .setScale(2, RoundingMode.UNNECESSARY)
                .movePointRight(2)
                .longValueExact()
        }.getOrNull()
    }

    fun formatTry(minor: Long): String = NumberFormat
        .getCurrencyInstance(Locale.forLanguageTag("tr-TR"))
        .format(BigDecimal.valueOf(minor, 2))

    fun formatInput(minor: Long): String =
        "${minor / KURUS_PER_LIRA}.${(minor % KURUS_PER_LIRA).toString().padStart(2, '0')}"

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
