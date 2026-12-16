package com.unisplit.domain.settlement

import com.unisplit.domain.model.MinorAmount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SettlementValidationTest {
    @Test
    fun `accepts valid settlement amount within bounds`() {
        val request = RequestSettlementParams(
            householdId = "h-1",
            receiverMemberId = "m-2",
            amount = MinorAmount(500L),
            reason = "Cash"
        )
        assertEquals(500L, request.amount.value)
    }

    @Test
    fun `rejects zero or over-max settlement amount`() {
        assertThrows(IllegalArgumentException::class.java) {
            RequestSettlementParams("h-1", "m-2", MinorAmount(0L))
        }
        assertThrows(IllegalArgumentException::class.java) {
            RequestSettlementParams("h-1", "m-2", MinorAmount(10_000_001L))
        }
    }
}
