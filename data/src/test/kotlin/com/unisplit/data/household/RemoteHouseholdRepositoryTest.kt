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
    fun `invitation sends hash instead of raw token and join sends token`() = runTest {
        val gateway = FakeGateway(
            buildJsonObject {
                put("ok", false)
                put("code", "INVALID_INVITATION")
            }
        )
        val token = requireNotNull(InvitationToken.parse("ab".repeat(32)))
        val repo = RemoteHouseholdRepository(gateway)
        repo.createInvitation("house", token, "invite-1")
        assertEquals("create_invitation", gateway.method)
        assertEquals(64, gateway.params["p_token_hash"]?.jsonPrimitive?.content?.length)
        assertTrue(gateway.params.values.none { it.toString().contains(token.value) })
        val result = repo.joinHousehold(token, "join-1")
        assertEquals("join_household", gateway.method)
        assertEquals(token.value, gateway.params["p_token"]?.jsonPrimitive?.content)
        assertEquals(HouseholdResult.Failure(HouseholdError.InvalidInvitation), result)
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
}
