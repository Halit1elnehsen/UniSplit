package com.unisplit.presentation.uifidelity.integration

import com.unisplit.presentation.uifidelity.model.FidelityRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FidelityBackStackTest {

    @Test
    fun `root dashboard cannot pop and allows system exit`() {
        val stack = FidelityBackStack(listOf(FidelityRoute.DASHBOARD))
        assertEquals(FidelityRoute.DASHBOARD, stack.current)
        assertFalse(stack.canPop(FidelityRoute.DASHBOARD))
        assertEquals(stack, stack.pop(FidelityRoute.DASHBOARD))
    }

    @Test
    fun `pushing sub-screens pops back to exact previous screen before root`() {
        val stack = FidelityBackStack(listOf(FidelityRoute.DASHBOARD))
            .selectTab(FidelityRoute.DEBTS, FidelityRoute.DASHBOARD)
            .push(FidelityRoute.DEBT_DETAIL)
            .push(FidelityRoute.PAYMENT_FORM)

        assertEquals(
            listOf(
                FidelityRoute.DASHBOARD,
                FidelityRoute.DEBTS,
                FidelityRoute.DEBT_DETAIL,
                FidelityRoute.PAYMENT_FORM
            ),
            stack.entries
        )
        assertTrue(stack.canPop(FidelityRoute.DASHBOARD))

        val step1 = stack.pop(FidelityRoute.DASHBOARD)
        assertEquals(FidelityRoute.DEBT_DETAIL, step1.current)

        val step2 = step1.pop(FidelityRoute.DASHBOARD)
        assertEquals(FidelityRoute.DEBTS, step2.current)

        val step3 = step2.pop(FidelityRoute.DASHBOARD)
        assertEquals(FidelityRoute.DASHBOARD, step3.current)
        assertFalse(step3.canPop(FidelityRoute.DASHBOARD))
    }

    @Test
    fun `opening expense form from dashboard returns to dashboard on back`() {
        val stack = FidelityBackStack(listOf(FidelityRoute.DASHBOARD))
            .push(FidelityRoute.EXPENSE_FORM)

        val popped = stack.pop(FidelityRoute.DASHBOARD)
        assertEquals(FidelityRoute.DASHBOARD, popped.current)
        assertFalse(popped.canPop(FidelityRoute.DASHBOARD))
    }

    @Test
    fun `opening expense form from expenses tab returns to expenses then dashboard`() {
        val stack = FidelityBackStack(listOf(FidelityRoute.DASHBOARD))
            .selectTab(FidelityRoute.EXPENSES, FidelityRoute.DASHBOARD)
            .push(FidelityRoute.EXPENSE_FORM)

        val step1 = stack.pop(FidelityRoute.DASHBOARD)
        assertEquals(FidelityRoute.EXPENSES, step1.current)
        assertTrue(step1.canPop(FidelityRoute.DASHBOARD))

        val step2 = step1.pop(FidelityRoute.DASHBOARD)
        assertEquals(FidelityRoute.DASHBOARD, step2.current)
        assertFalse(step2.canPop(FidelityRoute.DASHBOARD))
    }

    @Test
    fun `switching tabs deduplicates history and selecting root tab resets stack`() {
        val stack = FidelityBackStack(listOf(FidelityRoute.DASHBOARD))
            .selectTab(FidelityRoute.EXPENSES, FidelityRoute.DASHBOARD)
            .selectTab(FidelityRoute.DEBTS, FidelityRoute.DASHBOARD)
            .selectTab(FidelityRoute.EXPENSES, FidelityRoute.DASHBOARD)

        assertEquals(
            listOf(FidelityRoute.DASHBOARD, FidelityRoute.DEBTS, FidelityRoute.EXPENSES),
            stack.entries
        )

        val reset = stack.selectTab(FidelityRoute.DASHBOARD, FidelityRoute.DASHBOARD)
        assertEquals(listOf(FidelityRoute.DASHBOARD), reset.entries)
        assertFalse(reset.canPop(FidelityRoute.DASHBOARD))
    }

    @Test
    fun `no-household flow uses HOUSE_NONE as root and pops profile back to HOUSE_NONE`() {
        val stack = FidelityBackStack(listOf(FidelityRoute.HOUSE_NONE))
        assertFalse(stack.canPop(FidelityRoute.HOUSE_NONE))

        val onCreate = stack.push(FidelityRoute.HOUSE_CREATE)
        assertTrue(onCreate.canPop(FidelityRoute.HOUSE_NONE))
        assertEquals(FidelityRoute.HOUSE_NONE, onCreate.pop(FidelityRoute.HOUSE_NONE).current)

        val onProfile = stack.push(FidelityRoute.PROFILE)
        assertTrue(onProfile.canPop(FidelityRoute.HOUSE_NONE))
        assertEquals(FidelityRoute.HOUSE_NONE, onProfile.pop(FidelityRoute.HOUSE_NONE).current)
    }

    @Test
    fun `replaceAfterSubmit removes submitted form from back stack`() {
        val stack = FidelityBackStack(listOf(FidelityRoute.DASHBOARD))
            .push(FidelityRoute.EXPENSE_FORM)
            .replaceAfterSubmit(FidelityRoute.EXPENSES, FidelityRoute.DASHBOARD)

        assertEquals(listOf(FidelityRoute.DASHBOARD, FidelityRoute.EXPENSES), stack.entries)
        assertEquals(FidelityRoute.DASHBOARD, stack.pop(FidelityRoute.DASHBOARD).current)
    }

    @Test
    fun `serialize and deserialize round-trip preserves stack and handles invalid names`() {
        val original = FidelityBackStack(
            listOf(FidelityRoute.DASHBOARD, FidelityRoute.PAYMENTS, FidelityRoute.PAYMENT_FORM)
        )
        val restored = FidelityBackStack.deserialize(original.serialize())
        assertEquals(original, restored)

        val fallback = FidelityBackStack.deserialize(
            listOf("UNKNOWN_ROUTE"),
            FidelityRoute.HOUSE_NONE
        )
        assertEquals(listOf(FidelityRoute.HOUSE_NONE), fallback.entries)
    }
}
