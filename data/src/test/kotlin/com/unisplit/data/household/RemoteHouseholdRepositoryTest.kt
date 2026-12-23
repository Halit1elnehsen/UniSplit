package com.unisplit.data.household

import com.unisplit.domain.household.HouseholdError
import com.unisplit.domain.household.HouseholdResult
import com.unisplit.domain.household.InvitationToken
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteHouseholdRepositoryTest {
    private class FakeGateway(var response: JsonObject) : HouseholdGateway {
        var method = ""
        var params = buildJsonObject {}
        override suspend fun call(name: String, params: JsonObject): JsonObject {
            method = name
            this.params = params
            return response
        }
    }

    @Test
    fun `maps create result and preserves retry key`() = runTest {
        val gateway = FakeGateway(
            buildJsonObject {
                put("ok", true)
                put(
                    "data",
                    buildJsonObject {
                        put("household_id", "house")
                        put("current_member_id", "member")
                        put("member_id", "member")
                        put("role", "owner")
                    }
                )
            }
        )
        val result = RemoteHouseholdRepository(gateway).createHousehold("Home", "retry-1")
        assertTrue(result is HouseholdResult.Success)
        assertEquals("create_household", gateway.method)
        assertEquals("retry-1", gateway.params["p_idempotency_key"]?.jsonPrimitive?.content)
    }

    @Test
    fun `invitation sends domain-separated hash for 8-char code and join supports both formats`() =
        runTest {
            val gateway = FakeGateway(
                buildJsonObject {
                    put("ok", false)
                    put("code", "INVALID_INVITATION")
                }
            )
            val shortToken = requireNotNull(InvitationToken.parseShort("K7M9P2X4"))
            val legacyToken = requireNotNull(InvitationToken.parse("ab".repeat(32)))
            val repo = RemoteHouseholdRepository(gateway)

            // Legacy 64-char token cannot be used to create new invitations.
            assertEquals(
                HouseholdResult.Failure(HouseholdError.InvalidInput),
                repo.createInvitation("house", legacyToken, "invite-legacy")
            )

            // New 8-char code hashes with domain prefix and never transmits raw code.
            repo.createInvitation("house", shortToken, "invite-1")
            assertEquals("create_invitation", gateway.method)
            val sentHash = gateway.params["p_token_hash"]?.jsonPrimitive?.content
            assertEquals(64, sentHash?.length)
            assertTrue(gateway.params.values.none { it.toString().contains(shortToken.value) })

            val shortJoin = repo.joinHousehold(shortToken, "join-short")
            assertEquals("join_household", gateway.method)
            assertEquals("K7M9P2X4", gateway.params["p_token"]?.jsonPrimitive?.content)
            assertEquals(HouseholdResult.Failure(HouseholdError.InvalidInvitation), shortJoin)

            // Legacy 64-char token remains accepted on join without truncation.
            val legacyJoin = repo.joinHousehold(legacyToken, "join-legacy")
            assertEquals("join_household", gateway.method)
            assertEquals(legacyToken.value, gateway.params["p_token"]?.jsonPrimitive?.content)
            assertEquals(HouseholdResult.Failure(HouseholdError.InvalidInvitation), legacyJoin)
        }

    @Test
    fun mapsCurrentHouseholdMembersAndNotFound() = runTest {
        val gateway = FakeGateway(
            buildJsonObject {
                put("ok", true)
                put(
                    "data",
                    buildJsonObject {
                        put("household_id", "house")
                        put("current_member_id", "member")
                        put("name", "Home")
                        put(
                            "members",
                            kotlinx.serialization.json.buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("member_id", "member")
                                        put("display_name", "Member")
                                        put("role", "owner")
                                    }
                                )
                            }
                        )
                    }
                )
            }
        )
        val repo = RemoteHouseholdRepository(gateway)
        val result = repo.getMyHousehold()
        assertTrue(result is HouseholdResult.Success)
        assertEquals(
            "member",
            (result as HouseholdResult.Success).value.currentMemberId
        )
        assertEquals("get_my_household", gateway.method)
        gateway.response = buildJsonObject {
            put("ok", false)
            put("code", "NOT_FOUND")
        }
        assertEquals(HouseholdResult.Failure(HouseholdError.NotFound), repo.getMyHousehold())
    }

    @Test
    fun leaveHouseholdMapsSuccessAndStructuredBlockReasons() = runTest {
        val gateway = FakeGateway(
            buildJsonObject {
                put("ok", true)
                put(
                    "data",
                    buildJsonObject {
                        put("household_id", "house-1")
                        put("member_id", "member-1")
                        put("left", true)
                        put("household_archived", false)
                    }
                )
            }
        )
        val repo = RemoteHouseholdRepository(gateway)
        assertEquals(HouseholdResult.Success(Unit), repo.leaveHousehold("house-1", "leave-k1"))
        assertEquals("leave_household", gateway.method)
        assertEquals("house-1", gateway.params["p_household_id"]?.jsonPrimitive?.content)
        assertEquals("leave-k1", gateway.params["p_idempotency_key"]?.jsonPrimitive?.content)

        gateway.response = buildJsonObject {
            put("ok", false)
            put("code", "MEMBERSHIP_CONFLICT")
            put("reason", "OWNER_MUST_TRANSFER")
        }
        assertEquals(
            HouseholdResult.Failure(HouseholdError.LeaveBlockedOwnerMustTransfer),
            repo.leaveHousehold("house-1", "leave-k2")
        )

        gateway.response = buildJsonObject {
            put("ok", false)
            put("code", "MEMBERSHIP_CONFLICT")
            put("reason", "OPEN_BALANCE")
        }
        assertEquals(
            HouseholdResult.Failure(HouseholdError.LeaveBlockedOpenBalance),
            repo.leaveHousehold("house-1", "leave-k3")
        )

        gateway.response = buildJsonObject {
            put("ok", false)
            put("code", "MEMBERSHIP_CONFLICT")
            put("reason", "PENDING_SETTLEMENT")
        }
        assertEquals(
            HouseholdResult.Failure(HouseholdError.LeaveBlockedPendingSettlement),
            repo.leaveHousehold("house-1", "leave-k4")
        )

        gateway.response = buildJsonObject {
            put("ok", false)
            put("code", "MEMBERSHIP_CONFLICT")
        }
        assertEquals(
            HouseholdResult.Failure(HouseholdError.MembershipConflict),
            repo.leaveHousehold("house-1", "leave-k5")
        )
    }
}
