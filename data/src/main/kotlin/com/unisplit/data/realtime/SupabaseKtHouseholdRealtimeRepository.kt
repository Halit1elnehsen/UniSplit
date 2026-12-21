package com.unisplit.data.realtime

import com.unisplit.domain.realtime.HouseholdRealtimeEvent
import com.unisplit.domain.realtime.HouseholdRealtimeRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.query.filter.FilterOperator
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

class SupabaseKtHouseholdRealtimeRepository(private val client: SupabaseClient) :
    HouseholdRealtimeRepository {

    override fun observeHousehold(householdId: String): Flow<HouseholdRealtimeEvent> {
        val trimmedId = householdId.trim()
        if (trimmedId.isEmpty()) return emptyFlow()

        return callbackFlow {
            val channel = client.channel("household:$trimmedId")
            val tracker = ReconnectTracker()
            launchChangeCollectors(channel, trimmedId)
            launchStatusCollectors(channel, tracker)
            subscribeSafely(channel, tracker)

            awaitClose {
                cleanupScope.launch {
                    runCatching { channel.unsubscribe() }
                    runCatching { client.realtime.removeChannel(channel) }
                }
            }
        }
    }

    private fun ProducerScope<HouseholdRealtimeEvent>.launchChangeCollectors(
        channel: RealtimeChannel,
        householdId: String
    ) {
        WATCHED_TABLES.forEach { tableName ->
            val changeFlow = channel.postgresChangeFlow<PostgresAction>(schema = PUBLIC_SCHEMA) {
                table = tableName
                filter(HOUSEHOLD_ID_COLUMN, FilterOperator.EQ, householdId)
            }
            launch {
                changeFlow.collect { trySend(HouseholdRealtimeEvent.DATA_CHANGED) }
            }
        }
    }

    private fun ProducerScope<HouseholdRealtimeEvent>.launchStatusCollectors(
        channel: RealtimeChannel,
        tracker: ReconnectTracker
    ) {
        launch {
            channel.status.collect { status ->
                if (tracker.onChannelStatus(status)) {
                    trySend(HouseholdRealtimeEvent.RECONNECTED)
                }
            }
        }
        launch {
            client.realtime.status.collect { status ->
                if (tracker.onSocketStatus(status)) {
                    trySend(HouseholdRealtimeEvent.RECONNECTED)
                }
            }
        }
    }

    private suspend fun subscribeSafely(channel: RealtimeChannel, tracker: ReconnectTracker) {
        try {
            channel.subscribe(blockUntilSubscribed = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            tracker.markDisconnected()
        }
    }

    private class ReconnectTracker {
        private var wasSubscribed = false
        private var sawDisconnect = false

        fun onChannelStatus(status: RealtimeChannel.Status): Boolean = when (status) {
            RealtimeChannel.Status.SUBSCRIBED -> {
                val reconnected = wasSubscribed && sawDisconnect
                wasSubscribed = true
                sawDisconnect = false
                reconnected
            }
            RealtimeChannel.Status.UNSUBSCRIBED -> {
                if (wasSubscribed) sawDisconnect = true
                false
            }
            else -> false
        }

        fun onSocketStatus(status: Realtime.Status): Boolean = when (status) {
            Realtime.Status.DISCONNECTED -> {
                if (wasSubscribed) sawDisconnect = true
                false
            }
            Realtime.Status.CONNECTED -> {
                val reconnected = wasSubscribed && sawDisconnect
                if (reconnected) sawDisconnect = false
                reconnected
            }
            else -> false
        }

        fun markDisconnected() {
            if (wasSubscribed) sawDisconnect = true
        }
    }

    private companion object {
        const val PUBLIC_SCHEMA = "public"
        const val HOUSEHOLD_ID_COLUMN = "household_id"
        val WATCHED_TABLES = listOf(
            "household_members",
            "expenses",
            "expense_revisions",
            "settlements",
            "settlement_reversals"
        )
        val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
