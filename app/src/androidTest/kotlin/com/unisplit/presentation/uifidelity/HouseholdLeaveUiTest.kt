package com.unisplit.presentation.uifidelity

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.unisplit.R
import com.unisplit.presentation.uifidelity.model.FidelityHouseholdUi
import com.unisplit.presentation.uifidelity.model.FidelityMemberItem
import com.unisplit.presentation.uifidelity.screens.HouseholdManageFidelityScreen
import com.unisplit.presentation.uifidelity.theme.UniSplitFidelityTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HouseholdLeaveUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun leaveButtonOpensConfirmDialogAndShowsRealBlockReason() {
        var leaveCalls = 0
        val blockReason = "Ödenmemiş borcun veya alacağın varken evden ayrılamazsın."
        val household = FidelityHouseholdUi(
            householdId = "house-1",
            name = "Kadıköy Ev",
            currentMemberId = "m-2",
            isCurrentUserOwner = false,
            createdDateLabel = "2026-12-20",
            activeInviteCode = null,
            members = listOf(
                FidelityMemberItem("m-1", "Yönetici", isOwner = true),
                FidelityMemberItem("m-2", "Üye", isOwner = false)
            )
        )

        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = false, isRtl = false) {
                HouseholdManageFidelityScreen(
                    household = household,
                    isSubmitting = false,
                    onBack = {},
                    onCreateInvitation = {},
                    onCopyInvitation = {},
                    onShareInvitation = {},
                    onTransferOwnership = {},
                    onLeaveHousehold = { leaveCalls += 1 },
                    canLeaveHousehold = true,
                    leaveErrorMessage = blockReason
                )
            }
        }

        composeRule.onNodeWithTag("household.leave.error").assertIsDisplayed()
        composeRule.onNodeWithText(blockReason).assertIsDisplayed()

        val leaveButton = composeRule.onNodeWithTag("household.leave.button")
        leaveButton.assertIsEnabled()
        leaveButton.performClick()

        val confirmTitle = composeRule.activity.getString(R.string.ui_house_leave_confirm_title)
        composeRule.onNodeWithText(confirmTitle).assertIsDisplayed()

        composeRule.onNodeWithTag("warm-confirm-accept").performClick()
        composeRule.waitForIdle()
        assertEquals(1, leaveCalls)
    }
}
