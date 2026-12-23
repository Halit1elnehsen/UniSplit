package com.unisplit.data.household

import com.unisplit.domain.household.HouseholdError
import com.unisplit.domain.household.HouseholdInvitation
import com.unisplit.domain.household.HouseholdMembership
import com.unisplit.domain.household.HouseholdRepository
import com.unisplit.domain.household.HouseholdResult
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.household.InvitationToken
import com.unisplit.domain.household.OwnershipTransfer

class UnconfiguredHouseholdRepository : HouseholdRepository {
    private val unavailable = HouseholdResult.Failure(HouseholdError.NotConfigured)

    override suspend fun getMyHousehold(): HouseholdResult<HouseholdSnapshot> = unavailable

    override suspend fun createHousehold(
        name: String,
        key: String
    ): HouseholdResult<HouseholdMembership> = unavailable

    override suspend fun createInvitation(
        householdId: String,
        token: InvitationToken,
        key: String
    ): HouseholdResult<HouseholdInvitation> = unavailable

    override suspend fun joinHousehold(
        token: InvitationToken,
        key: String
    ): HouseholdResult<HouseholdMembership> = unavailable

    override suspend fun transferOwnership(
        householdId: String,
        memberId: String,
        key: String
    ): HouseholdResult<OwnershipTransfer> = unavailable

    override suspend fun leaveHousehold(householdId: String, key: String): HouseholdResult<Unit> =
        unavailable
}
