package com.unisplit.presentation.uifidelity.components

import java.math.BigDecimal
import java.math.RoundingMode

object FidelityMotionMath {
    const val SPRING_PRESS_SCALE = 0.96f
    const val COUNTER_DURATION_MS = 550
    const val ARROW_SHIFT_DP = 3f
    const val ARROW_SHIFT_DURATION_MS = 250

    fun interpolateMinorAmount(startMinor: Long, targetMinor: Long, progress: Float): Long = when {
        progress <= 0f || startMinor == targetMinor -> startMinor
        progress >= 1f -> targetMinor
        else -> {
            val clamped = progress.coerceIn(0f, 1f)
            val delta = BigDecimal.valueOf(targetMinor).subtract(BigDecimal.valueOf(startMinor))
            val scaled = delta.multiply(BigDecimal.valueOf(clamped.toDouble()))
                .setScale(0, RoundingMode.HALF_UP)
            BigDecimal.valueOf(startMinor).add(scaled).longValueExact()
        }
    }

    fun arrowShiftDirectionSign(isRtl: Boolean): Float = if (isRtl) -1f else 1f
}
