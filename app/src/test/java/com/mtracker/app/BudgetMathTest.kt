package com.mtracker.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BudgetMathTest {
    private fun close(expected: Double, actual: Double) = assertEquals(expected, actual, 0.001)

    @Test
    fun evenShareSplitsTheCapAcrossTheWholeMonth() {
        close(40.0, BudgetMath.even(1_200.0, 30))
    }

    @Test
    fun overspendBeforeTodayLowersEveryRemainingDay() {
        // 300 cap, 120 already spent, 19 days left incl. today -> 9.47 a day.
        close(9.4736842105, BudgetMath.adjusted(300.0, 120.0, 19))
    }

    @Test
    fun noDaysLeftMeansNoFutureDailyShare() {
        close(0.0, BudgetMath.adjusted(300.0, 120.0, 0))
    }

    @Test
    fun invalidDayCountsNeverDivideByZero() {
        close(0.0, BudgetMath.even(300.0, 0))
        close(0.0, BudgetMath.adjusted(300.0, 0.0, -1))
    }

    @Test
    fun overspentCapNeverProducesANegativeDailyShare() {
        close(0.0, BudgetMath.adjusted(300.0, 500.0, 10))
    }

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
    fun dayOneWithNoSpendingSplitsTheEverydayBudgetAcrossTheMonth() {
        val s = safe(30_000.0, listOf(planned("Food", 9_000.0)), dayOfMonth = 1, daysInMonth = 30)
        assertEquals(3_000_000L, s.everydayPaise)
        assertEquals(100_000L, s.plannedPaise) // Rs 1,000.00
        assertEquals(100_000L, s.adjustedPaise)
        assertEquals(100_000L, s.leftPaise(false))
        assertEquals(100_000L, s.leftPaise(true))
        assertEquals(30, s.daysLeft)
    }

    @Test
    fun spendingBeforeTodayLowersAdjustedOnly() {
        val s = safe(
            30_000.0, listOf(planned("Food", 9_000.0)),
            before = mapOf("Food" to 5_000.0), dayOfMonth = 11, daysInMonth = 30
        )
        assertEquals(100_000L, s.plannedPaise)
        assertEquals(125_000L, s.adjustedPaise) // (30000 - 5000) / 20 = 1250
        assertEquals(100_000L, s.leftPaise(false))
        assertEquals(125_000L, s.leftPaise(true))
    }

    @Test
    fun spendingTodayChangesLeftNotTheDailyAmount() {
        val s = safe(
            30_000.0, listOf(planned("Food", 9_000.0)),
            today = mapOf("Food" to 300.0), dayOfMonth = 1, daysInMonth = 30
        )
        assertEquals(100_000L, s.plannedPaise)
        assertEquals(100_000L, s.adjustedPaise)
        assertEquals(70_000L, s.leftPaise(false))
        assertEquals(70_000L, s.leftPaise(true))
    }

    @Test
    fun overspendingTodayGoesNegative() {
        val s = safe(
            30_000.0, listOf(planned("Food", 9_000.0)),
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
        assertEquals(100_000L, s.plannedPaise)
        assertEquals(2_500_000L, s.adjustedPaise) // Rs 25,000 on the final day
    }

    @Test
    fun nothingCountedStillComputesEverydayBudgetButFlagsNoHeads() {
        val s = safe(
            30_000.0,
            listOf(open("Fun"), committed("Rent", 6_000.0), planned("Hidden", 2_000.0, excluded = true))
        )
        assertFalse(s.hasCountedHeads)
        assertTrue(s.countedHeads.isEmpty())
        assertEquals(2_400_000L, s.everydayPaise)
        assertEquals(80_000L, s.plannedPaise)
        assertEquals(80_000L, s.adjustedPaise)
    }

    @Test
    fun everydayBudgetIsZeroWhenBillsUseTheWholeBudget() {
        val s = safe(5_000.0, listOf(committed("Rent", 5_000.0), planned("Food", 9_000.0)))
        assertEquals(0L, s.everydayPaise)
        assertEquals(0L, s.plannedPaise)
        assertEquals(0L, s.adjustedPaise)
        assertEquals(0L, s.leftPaise(false))
    }

    @Test
    fun aBillPaidTodayChangesNothing() {
        val s = safe(
            40_000.0,
            listOf(committed("Rent", 10_000.0), planned("Food", 9_000.0)),
            today = mapOf("Rent" to 10_000.0), dayOfMonth = 1, daysInMonth = 30
        )
        assertEquals(0L, s.spentTodayPaise)
        assertEquals(100_000L, s.plannedPaise)
        assertEquals(100_000L, s.leftPaise(false))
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
        assertEquals(100_000L, s.plannedPaise)
        assertEquals(100_000L, s.adjustedPaise)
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
        assertEquals(96_774L, s.plannedPaise) // 30000 / 31
        assertEquals(184_375L, s.adjustedPaise) // (30000 - 500) / 16
    }

    @Test
    fun refundTodayIncreasesWhatIsLeft() {
        val s = safe(
            30_000.0, listOf(planned("Food", 9_000.0)),
            today = mapOf("Food" to -200.0), dayOfMonth = 1, daysInMonth = 30
        )
        assertEquals(-20_000L, s.spentTodayPaise)
        assertEquals(120_000L, s.leftPaise(false))
        assertEquals(120_000L, s.leftPaise(true))
    }

    @Test
    fun plannedCapOnUncountedHeadIsDeductedFromEverydayBudget() {
        val s = safe(
            30_000.0,
            listOf(planned("Food", 9_000.0), planned("Insurance", 6_000.0)),
            monthlyOnly = setOf("Insurance"), dayOfMonth = 1, daysInMonth = 30
        )
        assertEquals(listOf("Food"), s.countedHeads)
        assertEquals(600_000L, s.uncountedLimitsPaise)
        assertEquals(2_400_000L, s.everydayPaise)
        assertEquals(80_000L, s.plannedPaise)
        assertEquals(80_000L, s.adjustedPaise)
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
