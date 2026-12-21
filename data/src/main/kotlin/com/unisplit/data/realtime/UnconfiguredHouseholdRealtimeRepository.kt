package com.unisplit.data.realtime

import com.unisplit.domain.realtime.HouseholdRealtimeEvent
import com.unisplit.domain.realtime.HouseholdRealtimeRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

class UnconfiguredHouseholdRealtimeRepository : HouseholdRealtimeRepository {
    override fun observeHousehold(householdId: String): Flow<HouseholdRealtimeEvent> = emptyFlow()
}
