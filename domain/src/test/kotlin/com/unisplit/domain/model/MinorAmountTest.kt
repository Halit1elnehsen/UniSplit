package com.unisplit.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MinorAmountTest {
    @Test
    fun negativeAmountsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { MinorAmount(-1L) }
        assertThrows(IllegalArgumentException::class.java) { MinorAmount(Long.MIN_VALUE) }
    }

    @Test
    fun zeroAndMaximumArePreserved() {
        assertEquals(0L, MinorAmount(0L).value)
        assertEquals(Long.MAX_VALUE, MinorAmount(Long.MAX_VALUE).value)
    }
}
