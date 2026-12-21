package com.unisplit.domain.realtime

import kotlinx.coroutines.flow.Flow

enum class HouseholdRealtimeEvent {
    DATA_CHANGED,
    RECONNECTED
}

fun interface HouseholdRealtimeRepository {
    fun observeHousehold(householdId: String): Flow<HouseholdRealtimeEvent>
}
