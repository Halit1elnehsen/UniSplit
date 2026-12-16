package com.unisplit.domain.balance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HouseholdBalanceTest {
    @Test
    fun `signed net balance preserves debt and credit`() {
        assertEquals(-4000L, MemberBalance("a", -4000L).netReceivableMinor)
        assertEquals(4000L, MemberBalance("b", 4000L).netReceivableMinor)
    }

    @Test
    fun `period movement reconciles opening and closing`() {
        assertEquals(2500L, PeriodMemberBalance("a", 4000L, -1500L, 2500L).closingNetMinor)
        assertThrows(IllegalArgumentException::class.java) {
            PeriodMemberBalance("a", 4000L, -1500L, 2501L)
        }
    }

    @Test
    fun `period reconciliation rejects overflow`() {
        assertThrows(ArithmeticException::class.java) {
            PeriodMemberBalance("a", Long.MAX_VALUE, 1L, Long.MIN_VALUE)
        }
    }

    @Test
    fun `period requires a valid month`() {
        assertThrows(IllegalArgumentException::class.java) {
            BalancePeriod(2025, 13)
        }
    }
}
