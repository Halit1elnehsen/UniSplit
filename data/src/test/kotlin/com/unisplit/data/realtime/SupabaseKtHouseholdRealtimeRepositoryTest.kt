package com.unisplit.data.realtime

import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.RealtimeChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseKtHouseholdRealtimeRepositoryTest {

    @Test
    fun `initial subscribe failure followed by subscribed triggers reconnect resync`() {
        val tracker = SupabaseKtHouseholdRealtimeRepository.ReconnectTracker()
        tracker.markDisconnected()

        assertTrue(tracker.onChannelStatus(RealtimeChannel.Status.SUBSCRIBED))
        assertFalse(tracker.onChannelStatus(RealtimeChannel.Status.SUBSCRIBED))
    }

    @Test
    fun `steady subscribe then disconnect and reconnect triggers resync once`() {
        val tracker = SupabaseKtHouseholdRealtimeRepository.ReconnectTracker()
        assertFalse(tracker.onChannelStatus(RealtimeChannel.Status.SUBSCRIBED))
        assertFalse(tracker.onSocketStatus(Realtime.Status.DISCONNECTED))
        assertTrue(tracker.onSocketStatus(Realtime.Status.CONNECTED))
        assertFalse(tracker.onSocketStatus(Realtime.Status.CONNECTED))
    }

    @Test
    fun `retry policy applies capped exponential backoff`() {
        val policy = SupabaseKtHouseholdRealtimeRepository.RealtimeRetryPolicy
        assertEquals(1_000L, policy.retryDelayMs(1))
        assertEquals(2_000L, policy.retryDelayMs(2))
        assertEquals(4_000L, policy.retryDelayMs(3))
        assertEquals(8_000L, policy.retryDelayMs(4))
        assertEquals(15_000L, policy.retryDelayMs(5))
        assertEquals(15_000L, policy.retryDelayMs(10))
    }
}
