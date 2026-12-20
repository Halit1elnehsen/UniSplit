package com.unisplit.presentation.uifidelity.integration

import com.unisplit.presentation.uifidelity.model.FidelityRoute

internal data class FidelityBackStack(
    val entries: List<FidelityRoute> = listOf(FidelityRoute.DASHBOARD)
) {
    init {
        require(entries.isNotEmpty()) { "Back stack must not be empty" }
    }

    val current: FidelityRoute
        get() = entries.last()

    fun canPop(rootRoute: FidelityRoute): Boolean = entries.size > 1 || current != rootRoute

    fun push(target: FidelityRoute): FidelityBackStack {
        if (target == current) return this
        val deduplicated = entries.filterNot { it == target }
        return FidelityBackStack(deduplicated + target)
    }

    fun selectTab(target: FidelityRoute, rootRoute: FidelityRoute): FidelityBackStack = when {
        target == current -> this
        target == rootRoute -> FidelityBackStack(listOf(rootRoute))
        else -> {
            val tabBase = entries.filter { it in fidelityTabRoutes && it != target }
            val base = if (tabBase.firstOrNull() == rootRoute) {
                tabBase
            } else {
                listOf(rootRoute) + tabBase.filterNot { it == rootRoute }
            }
            FidelityBackStack(base + target)
        }
    }

    fun replaceRoot(rootRoute: FidelityRoute): FidelityBackStack =
        FidelityBackStack(listOf(rootRoute))

    fun replaceAfterSubmit(target: FidelityRoute, rootRoute: FidelityRoute): FidelityBackStack =
        if (target == rootRoute) {
            FidelityBackStack(listOf(rootRoute))
        } else {
            FidelityBackStack(listOf(rootRoute, target))
        }

    fun pop(rootRoute: FidelityRoute): FidelityBackStack = when {
        entries.size > 1 -> FidelityBackStack(entries.dropLast(1))
        current != rootRoute -> FidelityBackStack(listOf(rootRoute))
        else -> this
    }

    fun serialize(): List<String> = entries.map(FidelityRoute::name)

    companion object {
        private val fidelityTabRoutes = setOf(
            FidelityRoute.DASHBOARD,
            FidelityRoute.EXPENSES,
            FidelityRoute.DEBTS,
            FidelityRoute.REPORTS,
            FidelityRoute.PROFILE
        )

        fun deserialize(
            names: List<String>,
            fallback: FidelityRoute = FidelityRoute.DASHBOARD
        ): FidelityBackStack {
            val parsed = names.mapNotNull { name ->
                FidelityRoute.entries.firstOrNull { it.name == name }
            }
            return FidelityBackStack(parsed.ifEmpty { listOf(fallback) })
        }
    }
}
