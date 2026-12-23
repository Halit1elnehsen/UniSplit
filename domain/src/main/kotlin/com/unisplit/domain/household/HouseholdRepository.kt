package com.unisplit.domain.household

interface HouseholdRepository {
    suspend fun getMyHousehold(): HouseholdResult<HouseholdSnapshot>

    suspend fun createHousehold(name: String, key: String): HouseholdResult<HouseholdMembership>

    // Keep the same token and key for retries of an invitation creation.
    suspend fun createInvitation(
        householdId: String,
        token: InvitationToken,
        key: String
    ): HouseholdResult<HouseholdInvitation>

    suspend fun joinHousehold(
        token: InvitationToken,
        key: String
    ): HouseholdResult<HouseholdMembership>

    suspend fun transferOwnership(
        householdId: String,
        memberId: String,
        key: String
    ): HouseholdResult<OwnershipTransfer>

    suspend fun leaveHousehold(householdId: String, key: String): HouseholdResult<Unit> =
        HouseholdResult.Failure(HouseholdError.NotConfigured)
}
