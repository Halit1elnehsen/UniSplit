package com.unisplit.presentation.dashboard

import com.unisplit.domain.balance.BalanceResult
import com.unisplit.domain.balance.HouseholdBalance
import com.unisplit.domain.balance.HouseholdBalanceRepository
import com.unisplit.domain.balance.HouseholdPeriodBalance
import com.unisplit.domain.expense.ExpenseRepository
import com.unisplit.domain.expense.ExpenseResult
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdRepository
import com.unisplit.domain.household.HouseholdResult
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.household.InvitationTokenGenerator
import com.unisplit.domain.notification.NotificationEventType
import com.unisplit.domain.notification.NotificationFeed
import com.unisplit.domain.notification.NotificationItem
import com.unisplit.domain.notification.NotificationRepository
import com.unisplit.domain.notification.NotificationResult
import com.unisplit.domain.settlement.SettlementRepository
import com.unisplit.domain.settlement.SettlementResult
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelNotificationTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun loadsNotificationsMarksReadAndManagesPushTokenLifecycle() = runTest {
        val fakeNotifRepo = FakeNotificationRepository(
            initialItems = listOf(
                NotificationItem(
                    id = "n-1",
                    householdId = "h-1",
                    eventType = NotificationEventType.EXPENSE_CREATED,
                    entityId = "e-1",
                    eventKey = "expense_created:e-1",
                    createdAt = "2026-12-21T20:00:00Z",
                    readAt = null,
                    actorName = "Ayşe",
                    summary = "Market",
                    amountMinor = 12000L
                ),
                NotificationItem(
                    id = "n-2",
                    householdId = "h-1",
                    eventType = NotificationEventType.MEMBER_JOINED,
                    entityId = "m-2",
                    eventKey = "member_joined:m-2",
                    createdAt = "2026-12-21T19:00:00Z",
                    readAt = null,
                    actorName = "Mehmet"
                )
            )
        )
        val vm = createViewModel(fakeNotifRepo)
        vm.start("user-1", "alice@example.edu")
        advanceUntilIdle()

        assertEquals(2, vm.state.value.notifications.size)
        assertEquals(2, vm.state.value.unreadNotificationsCount)

        vm.markNotificationRead("n-1")
        advanceUntilIdle()
        assertEquals(1, vm.state.value.unreadNotificationsCount)
        assertEquals(listOf("n-1"), fakeNotifRepo.markedReadIds)

        vm.markAllNotificationsRead()
        advanceUntilIdle()
        assertEquals(0, vm.state.value.unreadNotificationsCount)
        assertTrue(vm.state.value.notifications.all { it.isRead })
        assertEquals(listOf("h-1"), fakeNotifRepo.markedAllHouseholds)

        val token = "fcm_device_token_0123456789abcdef"
        vm.registerPushToken(token)
        advanceUntilIdle()
        assertEquals(1, fakeNotifRepo.registeredTokens.size)
        assertEquals(token, fakeNotifRepo.registeredTokens.last().first)

        // Switching locale updates the registered push token locale as well.
        vm.setLocale("ar")
        advanceUntilIdle()
        assertEquals("ar", fakeNotifRepo.registeredTokens.last().second)

        // Sign-out unregisters the active device push token before session teardown.
        vm.unregisterPushTokenBeforeSignOut()
        assertEquals(listOf(token), fakeNotifRepo.unregisteredTokens)
    }

    private fun createViewModel(notifRepo: NotificationRepository): DashboardViewModel {
        val snapshot = HouseholdSnapshot(
            householdId = "h-1",
            name = "Ev 1",
            currentMemberId = "m-1",
            members = listOf(HouseholdMember("m-1", "Ali", "owner"))
        )
        val householdRepo = mockk<HouseholdRepository>(relaxed = true)
        coEvery { householdRepo.getMyHousehold() } returns HouseholdResult.Success(snapshot)

        val balanceRepo = mockk<HouseholdBalanceRepository>(relaxed = true)
        coEvery { balanceRepo.getBalances("h-1") } returns
            BalanceResult.Success(HouseholdBalance("h-1", emptyList(), emptyList()))
        coEvery { balanceRepo.getPeriodBalances("h-1", any()) } answers {
            BalanceResult.Success(
                HouseholdPeriodBalance("h-1", secondArg(), emptyList(), emptyList())
            )
        }

        val expenseRepo = mockk<ExpenseRepository>(relaxed = true)
        coEvery { expenseRepo.listCategories(any()) } returns ExpenseResult.Success(emptyList())
        coEvery { expenseRepo.listHouseholdExpenses("h-1", any(), any()) } returns
            ExpenseResult.Success(emptyList())

        val settlementRepo = mockk<SettlementRepository>(relaxed = true)
        coEvery { settlementRepo.listHouseholdSettlements("h-1", any(), any()) } returns
            SettlementResult.Success(emptyList())

        val tokenGen = mockk<InvitationTokenGenerator>(relaxed = true)
        return DashboardViewModel(
            householdRepository = householdRepo,
            balanceRepository = balanceRepo,
            expenseRepository = expenseRepo,
            settlementRepository = settlementRepo,
            invitationTokenGenerator = tokenGen,
            notificationRepository = notifRepo
        )
    }

    private class FakeNotificationRepository(initialItems: List<NotificationItem>) :
        NotificationRepository {
        private var items = initialItems
        val markedReadIds = mutableListOf<String>()
        val markedAllHouseholds = mutableListOf<String>()
        val registeredTokens = mutableListOf<Pair<String, String>>()
        val unregisteredTokens = mutableListOf<String>()

        override suspend fun listNotifications(
            householdId: String,
            limit: Int,
            offset: Int
        ): NotificationResult<NotificationFeed> = NotificationResult.Success(
            NotificationFeed(unreadCount = items.count { !it.isRead }, items = items)
        )

        override suspend fun markRead(notificationId: String): NotificationResult<Unit> {
            markedReadIds += notificationId
            items = items.map {
                if (it.id == notificationId) it.copy(readAt = "2026-12-21T20:10:00Z") else it
            }
            return NotificationResult.Success(Unit)
        }

        override suspend fun markAllRead(householdId: String): NotificationResult<Int> {
            markedAllHouseholds += householdId
            val unread = items.count { !it.isRead }
            items = items.map { it.copy(readAt = it.readAt ?: "2026-12-21T20:10:00Z") }
            return NotificationResult.Success(unread)
        }

        override suspend fun registerPushToken(
            token: String,
            platform: String,
            locale: String
        ): NotificationResult<Unit> {
            registeredTokens += token to locale
            return NotificationResult.Success(Unit)
        }

        override suspend fun unregisterPushToken(token: String): NotificationResult<Unit> {
            unregisteredTokens += token
            return NotificationResult.Success(Unit)
        }
    }
}
