package com.unisplit.presentation.notifications

import com.unisplit.domain.auth.AuthSession
import com.unisplit.domain.auth.AuthState
import com.unisplit.domain.auth.AuthUser
import com.unisplit.domain.notification.NotificationEventType
import com.unisplit.presentation.uifidelity.model.FidelityRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationDeepLinkTest {

    @Test
    fun mapsAllFiveNotificationEventsToExpectedRoutes() {
        val expenseWithId = NotificationDeepLink.fromEvent(
            notificationId = "n-1",
            eventType = NotificationEventType.EXPENSE_CREATED,
            entityId = "exp-42",
            householdId = "h-1"
        )
        assertEquals(FidelityRoute.EXPENSE_DETAIL, expenseWithId.route)
        assertEquals("exp-42", expenseWithId.entityId)

        val expenseWithoutId = NotificationDeepLink.fromEvent(
            notificationId = "n-2",
            eventType = NotificationEventType.EXPENSE_CREATED,
            entityId = null,
            householdId = "h-1"
        )
        assertEquals(FidelityRoute.EXPENSES, expenseWithoutId.route)

        assertEquals(
            FidelityRoute.HOUSE_MANAGE,
            NotificationDeepLink.fromEvent("n-3", NotificationEventType.MEMBER_JOINED, "m-2", "h-1")
                .route
        )
        assertEquals(
            FidelityRoute.PAYMENTS,
            NotificationDeepLink.fromEvent(
                "n-4",
                NotificationEventType.SETTLEMENT_REQUESTED,
                "s-1",
                "h-1"
            ).route
        )
        assertEquals(
            FidelityRoute.PAYMENTS,
            NotificationDeepLink.fromEvent(
                "n-5",
                NotificationEventType.SETTLEMENT_CONFIRMED,
                "s-1",
                "h-1"
            ).route
        )
        assertEquals(
            FidelityRoute.PAYMENTS,
            NotificationDeepLink.fromEvent(
                "n-6",
                NotificationEventType.SETTLEMENT_REJECTED,
                "s-1",
                "h-1"
            ).route
        )
    }

    @Test
    fun parsesFcmPayloadMapSafely() {
        assertNull(NotificationDeepLink.fromPayload(emptyMap()))

        val target = NotificationDeepLink.fromPayload(
            mapOf(
                NotificationDeepLink.EXTRA_NOTIFICATION_ID to "notif-99",
                NotificationDeepLink.EXTRA_EVENT_TYPE to "settlement_confirmed",
                NotificationDeepLink.EXTRA_ENTITY_ID to "set-7",
                NotificationDeepLink.EXTRA_HOUSEHOLD_ID to "house-1"
            )
        )
        assertEquals("notif-99", target?.notificationId)
        assertEquals(FidelityRoute.PAYMENTS, target?.route)
        assertEquals("set-7", target?.entityId)
        assertEquals("house-1", target?.householdId)
    }

    @Test
    fun deduplicatorPreventsDuplicateNotificationIdsAndEvictsOldest() {
        val dedup = NotificationDeduplicator(maxEntries = 2)
        assertTrue(dedup.shouldDisplay("n-1"))
        assertFalse(dedup.shouldDisplay("n-1"))
        assertTrue(dedup.shouldDisplay("n-2"))
        assertTrue(dedup.shouldDisplay("n-3"))
        // n-1 was evicted when n-3 entered with maxEntries = 2
        assertTrue(dedup.shouldDisplay("n-1"))
    }

    @Test
    fun deliveryPolicyBlocksOldAccountOfflineSignOutAndUnauthenticatedTokenRefresh() {
        // Offline sign-out: activeUserId is null -> drop incoming push
        assertFalse(NotificationDeliveryPolicy.shouldAcceptRemoteMessage(null, "user-a"))
        assertFalse(NotificationDeliveryPolicy.shouldAcceptRemoteMessage("", "user-a"))

        // Account switched to user-b: drop push addressed to user-a
        assertFalse(NotificationDeliveryPolicy.shouldAcceptRemoteMessage("user-b", "user-a"))

        // Missing recipient_user_id in payload -> fail-closed
        assertFalse(NotificationDeliveryPolicy.shouldAcceptRemoteMessage("user-a", null))
        assertFalse(NotificationDeliveryPolicy.shouldAcceptRemoteMessage("user-a", "   "))

        // Matching active session and recipient -> accept
        assertTrue(NotificationDeliveryPolicy.shouldAcceptRemoteMessage("user-a", "user-a"))

        // Token refresh must only register when an active user session exists
        assertFalse(NotificationDeliveryPolicy.shouldRegisterRefreshedToken(null))
        assertFalse(NotificationDeliveryPolicy.shouldRegisterRefreshedToken("   "))
        assertTrue(NotificationDeliveryPolicy.shouldRegisterRefreshedToken("user-a"))
    }

    @Test
    fun authTransitionPolicyPreservesPendingTargetDuringColdStartLoading() {
        assertEquals(
            NotificationAuthAction.PRESERVE_PENDING,
            NotificationDeliveryPolicy.authTransitionAction(AuthState.Loading)
        )
        assertEquals(
            NotificationAuthAction.ACTIVATE_SESSION,
            NotificationDeliveryPolicy.authTransitionAction(
                AuthState.Authenticated(
                    AuthSession(
                        user = AuthUser(
                            id = "user-1",
                            email = "ali@example.edu",
                            emailVerified = true
                        ),
                        expiresAtEpochSeconds = 1_900_000_000L
                    )
                )
            )
        )
        assertEquals(
            NotificationAuthAction.CLEAR_SESSION,
            NotificationDeliveryPolicy.authTransitionAction(AuthState.Unauthenticated)
        )
    }
}
