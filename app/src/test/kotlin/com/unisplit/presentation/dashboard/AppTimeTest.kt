package com.unisplit.presentation.dashboard

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class AppTimeTest {
    @Test
    fun `today uses Istanbul date across UTC midnight boundary`() {
        val utcClock = Clock.fixed(
            Instant.parse("2026-12-18T21:05:00Z"),
            ZoneId.of("UTC")
        )

        assertEquals("2026-12-19", AppTime.today(utcClock).toString())
    }
}
