package com.arthak.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BudgetMathTest {
    private fun close(expected: Double, actual: Double) = assertEquals(expected, actual, 0.001)

    private fun planned(name: String, amount: Double, excluded: Boolean = false) =
        MonthHead(name = name, role = BudgetRole.PLANNED, amount = amount, excluded = excluded)

    private fun committed(name: String, amount: Double, excluded: Boolean = false) =
        MonthHead(name = name, role = BudgetRole.COMMITTED, amount = amount, excluded = excluded)

    private fun open(name: String, excluded: Boolean = false) =
        MonthHead(name = name, role = BudgetRole.OPEN, excluded = excluded)

    private fun safe(
        budget: Double,
        heads: List<MonthHead>,
        monthlyOnly: Set<String> = emptySet(),
        before: Map<String, Double> = emptyMap(),
        today: Map<String, Double> = emptyMap(),
        daysInMonth: Int = 30,
        dayOfMonth: Int = 1
    ) = safeToday(budget, heads, monthlyOnly, before, today, daysInMonth, dayOfMonth)

    @Test
    fun dayOneWithNoSpendingSplitsSelectedHeadLimitsAcrossTheMonth() {
        val s = safe(30_000.0, listOf(planned("Food", 9_000.0)), dayOfMonth = 1, daysInMonth = 30)
        assertEquals(900_000L, s.limitPaise)
        assertEquals(900_000L, s.remainingBeforeTodayPaise)
        assertEquals(30_000L, s.plannedPaise) // Rs 300.00, Food's Limit divided by 30
        assertEquals(30_000L, s.adjustedPaise)
        assertEquals(30_000L, s.leftPaise(false))
        assertEquals(30_000L, s.leftPaise(true))
        assertEquals(30, s.daysLeft)
    }

    @Test
    fun multipleSelectedHeadsAddTheirOwnRemainingBalancesBeforeDividingByDays() {
        val heads = listOf(planned("Food", 5_000.0), planned("Dining", 3_000.0))
        val s = safe(
            30_000.0, heads, before = mapOf("Food" to 1_000.0),
            dayOfMonth = 20, daysInMonth = 30
        )
        assertEquals(800_000L, s.limitPaise)
        assertEquals(700_000L, s.remainingBeforeTodayPaise) // 4000 in Food + 3000 in Dining
        assertEquals(266_66L, s.plannedPaise) // 8000 / 30 = 266.66
        assertEquals(636_36L, s.adjustedPaise) // 7000 / 11 = 636.36
        assertEquals(listOf("Food", "Dining"), s.countedHeads)
        assertEquals(400_000L, s.heads[0].remainingPaise)
        assertEquals(300_000L, s.heads[1].remainingPaise)
    }

    @Test
    fun overspendingOneHeadStillReducesTheCombinedBalanceAndIsFlooredAtZero() {
        val heads = listOf(planned("Food", 5_000.0), planned("Dining", 3_000.0))
        val s = safe(
            30_000.0, heads, before = mapOf("Food" to 6_000.0),
            dayOfMonth = 20, daysInMonth = 30
        )
        assertEquals(-100_000L, s.heads[0].remainingPaise)
        assertEquals(200_000L, s.remainingBeforeTodayPaise)
        assertEquals(18_181L, s.adjustedPaise) // 2000 / 11

        val allOver = safe(
            30_000.0, listOf(planned("Food", 5_000.0)), before = mapOf("Food" to 6_000.0),
            dayOfMonth = 20, daysInMonth = 30
        )
        assertEquals(0L, allOver.remainingBeforeTodayPaise)
        assertEquals(0L, allOver.adjustedPaise)
        assertTrue(allOver.nothingLeftInHeads)
    }

    @Test
    fun spendingBeforeTodayLowersAdjustedOnly() {
        val s = safe(
            30_000.0, listOf(planned("Food", 9_000.0)),
            before = mapOf("Food" to 5_000.0), dayOfMonth = 11, daysInMonth = 30
        )
        assertEquals(30_000L, s.plannedPaise) // 9000 / 30
        assertEquals(20_000L, s.adjustedPaise) // (9000 - 5000) / 20 = 200
        assertEquals(30_000L, s.leftPaise(false))
        assertEquals(20_000L, s.leftPaise(true))
    }

    @Test
    fun spendingTodayChangesLeftNotTheDailyAmount() {
        val s = safe(
            30_000.0, listOf(planned("Food", 3_000.0)),
            today = mapOf("Food" to 30.0), dayOfMonth = 1, daysInMonth = 30
        )
        assertEquals(10_000L, s.plannedPaise)
        assertEquals(10_000L, s.adjustedPaise)
        assertEquals(7_000L, s.leftPaise(false))
        assertEquals(7_000L, s.leftPaise(true))
    }

    @Test
    fun overspendingTodayGoesNegative() {
        val s = safe(
            30_000.0, listOf(planned("Food", 30_000.0)),
            today = mapOf("Food" to 1_200.0), dayOfMonth = 1, daysInMonth = 30
        )
        assertEquals(-20_000L, s.leftPaise(false))
        assertEquals(-20_000L, s.leftPaise(true))
    }

    @Test
    fun lastDayUsesOneDayLeftForAdjusted() {
        val s = safe(
            30_000.0, listOf(planned("Food", 9_000.0)),
            before = mapOf("Food" to 5_000.0), dayOfMonth = 30, daysInMonth = 30
        )
        assertEquals(1, s.daysLeft)
        assertEquals(30_000L, s.plannedPaise)
        assertEquals(400_000L, s.adjustedPaise) // Rs 4,000 left on the final day
    }

    @Test
    fun nothingCountedHasNoSafeTodayAmountEvenWithABudget() {
        val s = safe(
            30_000.0,
            listOf(open("Fun"), committed("Rent", 6_000.0), planned("Hidden", 2_000.0, excluded = true))
        )
        assertFalse(s.hasCountedHeads)
        assertTrue(s.countedHeads.isEmpty())
        assertEquals(0L, s.limitPaise)
        assertEquals(0L, s.plannedPaise)
        assertEquals(0L, s.adjustedPaise)
    }

    @Test
    fun billsAndTheRestOfTheBudgetDoNotChangeSelectedHeadSharing() {
        val s = safe(5_000.0, listOf(committed("Rent", 5_000.0), planned("Food", 9_000.0)))
        assertEquals(30_000L, s.plannedPaise) // Food alone: 9000 / 30
        assertEquals(30_000L, s.adjustedPaise)
        assertEquals(30_000L, s.leftPaise(false))
        assertEquals(30_000L, s.leftPaise(true))
    }

    @Test
    fun aBillPaidTodayChangesNothing() {
        val s = safe(
            40_000.0,
            listOf(committed("Rent", 10_000.0), planned("Food", 9_000.0)),
            today = mapOf("Rent" to 10_000.0), dayOfMonth = 1, daysInMonth = 30
        )
        assertEquals(0L, s.spentTodayPaise)
        assertEquals(30_000L, s.plannedPaise)
        assertEquals(30_000L, s.adjustedPaise)
        assertEquals(30_000L, s.leftPaise(false))
        assertEquals(30_000L, s.leftPaise(true))
    }

    @Test
    fun spendInUncountedHeadsIsIgnored() {
        val s = safe(
            30_000.0,
            listOf(planned("Food", 9_000.0), open("Travel")),
            before = mapOf("Travel" to 4_000.0),
            today = mapOf("Travel" to 5_000.0),
            dayOfMonth = 1, daysInMonth = 30
        )
        assertEquals(0L, s.spentBeforeTodayPaise)
        assertEquals(0L, s.spentTodayPaise)
        assertEquals(30_000L, s.plannedPaise)
        assertEquals(30_000L, s.adjustedPaise)
    }

    @Test
    fun backdatedExpenseLowersAdjustedFromItsOwnDayRange() {
        val zone = java.time.ZoneId.systemDefault()
        val now = java.time.LocalDate.of(2026, 12, 16)
        val monthStart = now.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val todayStart = now.atStartOfDay(zone).toInstant().toEpochMilli()
        val heads = listOf(planned("Food", 9_000.0))
        val txns = listOf(
            Txn(type = "EXPENSE", amount = 500.0, date = monthStart, category = "Food", accountId = 1L)
        )
        val before = safeTodaySpendByHead(txns, monthStart, todayStart, heads, emptySet())
        val today = safeTodaySpendByHead(txns, todayStart, todayStart + 86_400_000L, heads, emptySet())
        val s = safeToday(30_000.0, heads, emptySet(), before, today, 31, 16)
        assertEquals(50_000L, s.spentBeforeTodayPaise)
        assertEquals(0L, s.spentTodayPaise)
        assertEquals(29_032L, s.plannedPaise) // 9000 / 31
        assertEquals(53_125L, s.adjustedPaise) // (9000 - 500) / 16
    }

    @Test
    fun refundTodayIncreasesWhatIsLeft() {
        val s = safe(
            30_000.0, listOf(planned("Food", 9_000.0)),
            today = mapOf("Food" to -200.0), dayOfMonth = 1, daysInMonth = 30
        )
        assertEquals(-20_000L, s.spentTodayPaise)
        assertEquals(50_000L, s.leftPaise(false)) // 300/day + 200 refund
        assertEquals(50_000L, s.leftPaise(true))
    }

    @Test
    fun uncountedHeadSpendIsIgnoredWithoutReducingTheCountedBalance() {
        val s = safe(
            30_000.0,
            listOf(planned("Food", 9_000.0), planned("Insurance", 6_000.0)),
            monthlyOnly = setOf("Insurance"),
            before = mapOf("Food" to 3_000.0, "Insurance" to 6_000.0),
            dayOfMonth = 1, daysInMonth = 30
        )
        assertEquals(listOf("Food"), s.countedHeads)
        assertEquals(900_000L, s.limitPaise)
        assertEquals(600_000L, s.remainingBeforeTodayPaise)
        assertEquals(30_000L, s.plannedPaise)
        // Only the counted Food head is divided; Insurance is ignored.
        assertEquals(20_000L, s.adjustedPaise)
    }

    @Test
    fun spendHelperNetsRefundsAndSkipsCommitmentSettlingRows() {
        val heads = listOf(planned("Food", 9_000.0), committed("Rent", 5_000.0))
        val txns = listOf(
            Txn(type = "EXPENSE", amount = 400.0, date = 100L, category = "Food", accountId = 1L),
            Txn(type = "EXPENSE", amount = 100.0, date = 110L, category = "Food", accountId = 1L, isRefund = true),
            Txn(type = "EXPENSE", amount = 250.0, date = 120L, category = "Food", accountId = 1L, commitmentId = 4L),
            Txn(type = "EXPENSE", amount = 300.0, date = 120L, category = "Food", accountId = 1L, commitmentId = 4L, commitmentOptOut = true),
            Txn(type = "EXPENSE", amount = 900.0, date = 120L, category = "Rent", accountId = 1L)
        )
        val map = safeTodaySpendByHead(txns, 0L, 1_000L, heads, emptySet())
        close(600.0, map["Food"] ?: 0.0) // 400 - 100 + 300; 250 settles a commitment
        assertEquals(null, map["Rent"])
    }
}
