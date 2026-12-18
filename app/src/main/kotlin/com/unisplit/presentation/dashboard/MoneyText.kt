package com.unisplit.presentation.dashboard

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

object MoneyText {
    private const val KURUS_PER_LIRA = 100L
    private val amountPattern = Regex("[0-9]+(?:[.,][0-9]{0,2})?")

    fun parseMinor(value: String): Long? {
        val normalized = value.trim().replace(',', '.')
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
}
