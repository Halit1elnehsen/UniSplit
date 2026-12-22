package com.unisplit.presentation.uifidelity

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.notification.NotificationEventType
import com.unisplit.domain.notification.NotificationItem
import com.unisplit.presentation.dashboard.DashboardActions
import com.unisplit.presentation.dashboard.DashboardUiState
import com.unisplit.presentation.notifications.NotificationNavigationTarget
import com.unisplit.presentation.uifidelity.integration.FidelityApplication
import com.unisplit.presentation.uifidelity.model.FidelityRoute
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class NotificationsRegressionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun notificationsScreenRendersRealItemsMarksReadAndDeepLinks() {
        val originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        try {
            val markedIds = mutableListOf<String>()
            var markAllCalled = false
            var state by mutableStateOf(sampleState())

            composeRule.setContent {
                FidelityApplication(
                    state = state,
                    actions = sampleActions(
                        onMarkNotificationRead = { id ->
                            markedIds += id
                            state = state.copy(
                                notifications = state.notifications.map { item ->
                                    if (item.id == id) {
                                        item.copy(readAt = "2026-12-21T20:10:00Z")
                                    } else {
                                        item
                                    }
                                },
                                unreadNotificationsCount = state.notifications.count {
                                    it.id != id && !it.isRead
                                }
                            )
                        },
                        onMarkAllNotificationsRead = {
                            markAllCalled = true
                            state = state.copy(
                                notifications = state.notifications.map {
                                    it.copy(readAt = "2026-12-21T20:10:00Z")
                                },
                                unreadNotificationsCount = 0
                            )
                        }
                    ),
                    isDarkTheme = false,
                    onToggleTheme = {},
                    onSignOut = {}
                )
            }

            // Open Notifications from Dashboard bell
            composeRule.onNodeWithContentDescription("Bildirimler").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Yeni gider eklendi").assertIsDisplayed()
            composeRule.onNodeWithText("Ödeme talebi geldi").assertIsDisplayed()

            // Click mark all read
            composeRule.onNodeWithText("Tümünü Okundu İşaretle").performClick()
            composeRule.waitForIdle()
            assertTrue(markAllCalled)

            // Click settlement_requested notification -> navigates to Payments
            composeRule.onNodeWithText("Ödeme talebi geldi").performClick()
            composeRule.waitForIdle()
            assertEquals(listOf("n-set"), markedIds)
            composeRule.onNodeWithText("Ödeme Yönetimi").assertIsDisplayed()
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    fun systemPushTargetDeepLinksForActiveHouseholdAndIgnoresCrossHousehold() {
        val originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        try {
            val markedIds = mutableListOf<String>()
            var consumed = false
            var pendingTarget by mutableStateOf<NotificationNavigationTarget?>(
                NotificationNavigationTarget(
                    notificationId = "n-cross",
                    route = FidelityRoute.PAYMENTS,
                    entityId = "s-other",
                    householdId = "h-other"
                )
            )

            composeRule.setContent {
                FidelityApplication(
                    state = sampleState(),
                    actions = sampleActions(
                        onMarkNotificationRead = { markedIds += it }
                    ),
                    isDarkTheme = false,
                    onToggleTheme = {},
                    onSignOut = {},
                    pendingNotificationTarget = pendingTarget,
                    onNotificationTargetConsumed = {
                        consumed = true
                        pendingTarget = null
                    }
                )
            }

            composeRule.waitForIdle()
            // Cross-household push target must be ignored (not marked read, stays on Dashboard)
            assertTrue(consumed)
            assertTrue(markedIds.isEmpty())

            // Valid active-household push target navigates to Household Management and marks read
            consumed = false
            pendingTarget = NotificationNavigationTarget(
                notificationId = "n-join",
                route = FidelityRoute.HOUSE_MANAGE,
                entityId = "m-2",
                householdId = "h-1"
            )
            composeRule.waitForIdle()
            assertTrue(consumed)
            assertEquals(listOf("n-join"), markedIds)
            composeRule.onNodeWithText("Ev Yönetimi").assertIsDisplayed()
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    fun coldStartNotificationTargetSurvivesLoadingAndOpensTargetScreenOnceReady() {
        val originalLocale = Locale.forLanguageTag("tr-TR")
        val savedLocale = Locale.getDefault()
        Locale.setDefault(originalLocale)
        try {
            val markedIds = mutableListOf<String>()
            var consumed = false
            var uiState by mutableStateOf(DashboardUiState(userId = "u-1", isLoading = true))
            var pendingTarget by mutableStateOf<NotificationNavigationTarget?>(
                NotificationNavigationTarget(
                    notificationId = "n-cold",
                    route = FidelityRoute.PAYMENTS,
                    entityId = "s-1",
                    householdId = "h-1"
                )
            )

            composeRule.setContent {
                FidelityApplication(
                    state = uiState,
                    actions = sampleActions(onMarkNotificationRead = { markedIds += it }),
                    isDarkTheme = false,
                    onToggleTheme = {},
                    onSignOut = {},
                    pendingNotificationTarget = pendingTarget,
                    onNotificationTargetConsumed = {
                        consumed = true
                        pendingTarget = null
                    }
                )
            }

            // While loading, target must NOT be consumed or dropped.
            composeRule.waitForIdle()
            assertEquals(false, consumed)
            assertTrue(markedIds.isEmpty())

            // Once household finishes loading, target is consumed and Payments screen opens.
            uiState = sampleState()
            composeRule.waitForIdle()
            assertTrue(consumed)
            assertEquals(listOf("n-cold"), markedIds)
            composeRule.onNodeWithText("Ödeme Yönetimi").assertIsDisplayed()
        } finally {
            Locale.setDefault(savedLocale)
        }
    }

    private fun sampleState(): DashboardUiState = DashboardUiState(
        userId = "u-1",
        userEmail = "ali@example.edu",
        household = HouseholdSnapshot(
            householdId = "h-1",
            name = "Kuzey Ev",
            currentMemberId = "m-1",
            members = listOf(
                HouseholdMember("m-1", "Ali", "owner"),
                HouseholdMember("m-2", "Zeynep", "member")
            )
        ),
        notifications = listOf(
            NotificationItem(
                id = "n-exp",
                householdId = "h-1",
                eventType = NotificationEventType.EXPENSE_CREATED,
                entityId = "e-1",
                eventKey = "expense_created:e-1",
                createdAt = "2026-12-21T20:00:00Z",
                readAt = null,
                actorName = "Zeynep",
                summary = "Market",
                amountMinor = 25000L
            ),
            NotificationItem(
                id = "n-set",
                householdId = "h-1",
                eventType = NotificationEventType.SETTLEMENT_REQUESTED,
                entityId = "s-1",
                eventKey = "settlement_requested:s-1",
                createdAt = "2026-12-21T19:30:00Z",
                readAt = null,
                actorName = "Zeynep",
                amountMinor = 10000L
            )
        ),
        unreadNotificationsCount = 2
    )

    private fun sampleActions(
        onMarkNotificationRead: (String) -> Unit = {},
        onMarkAllNotificationsRead: () -> Unit = {}
    ): DashboardActions = DashboardActions(
        onNavigate = {},
        onRefresh = {},
        onFeedbackShown = {},
        onHouseholdNameChanged = {},
        onInvitationTokenChanged = {},
        onCreateHousehold = {},
        onJoinHousehold = {},
        onExpenseAmountChanged = {},
        onExpenseDescriptionChanged = {},
        onExpenseCategoryChanged = {},
        onExpensePayerChanged = {},
        onExpenseModeChanged = {},
        onParticipantToggled = {},
        onCustomAmountChanged = { _, _ -> },
        onCreateExpense = {},
        onPreparePayment = {},
        onPaymentAmountChanged = {},
        onPaymentReasonChanged = {},
        onRequestPayment = {},
        onConfirmPayment = {},
        onRejectPayment = {},
        onCancelPayment = {},
        onMarkNotificationRead = onMarkNotificationRead,
        onMarkAllNotificationsRead = onMarkAllNotificationsRead
    )
}
