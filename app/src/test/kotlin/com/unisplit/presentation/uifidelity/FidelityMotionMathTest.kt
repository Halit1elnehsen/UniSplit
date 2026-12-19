package com.unisplit.presentation.uifidelity

import com.unisplit.presentation.uifidelity.components.FidelityMotionMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FidelityMotionMathTest {

    @Test
    fun interpolateMinorAmountHitsExactBoundsAndIntermediateValues() {
        assertEquals(0L, FidelityMotionMath.interpolateMinorAmount(0L, 125_000L, 0f))
        assertEquals(125_000L, FidelityMotionMath.interpolateMinorAmount(0L, 125_000L, 1f))
        val mid = FidelityMotionMath.interpolateMinorAmount(0L, 125_000L, 0.5f)
        assertTrue(
            "Expected mid value strictly between 0 and 125000, got $mid",
            mid in 1L..124_999L
        )
    }

    @Test
    fun interpolateMinorAmountSupportsNegativeAndMaxAmountsWithoutOverflow() {
        assertEquals(-45_000L, FidelityMotionMath.interpolateMinorAmount(0L, -45_000L, 1f))
        val negMid = FidelityMotionMath.interpolateMinorAmount(0L, -45_000L, 0.5f)
        assertTrue(
            "Expected negative mid value between -45000 and 0, got $negMid",
            negMid in -44_999L..-1L
        )

        assertEquals(10_000_000L, FidelityMotionMath.interpolateMinorAmount(0L, 10_000_000L, 1f))
        assertEquals(
            10_000_000L,
            FidelityMotionMath.interpolateMinorAmount(10_000_000L, 10_000_000L, 0.4f)
        )
    }

    @Test
    fun arrowShiftDirectionMirrorsInRtl() {
        assertEquals(1f, FidelityMotionMath.arrowShiftDirectionSign(isRtl = false))
        assertEquals(-1f, FidelityMotionMath.arrowShiftDirectionSign(isRtl = true))
    }
}
