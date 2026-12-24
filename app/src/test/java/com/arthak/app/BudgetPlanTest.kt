package com.arthak.app

import java.time.LocalDate
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BudgetPlanTest {
    private fun planned(name: String, amount: Double, excluded: Boolean = false) =
        MonthHead(name = name, role = BudgetRole.PLANNED, amount = amount, excluded = excluded)

    private fun committed(name: String, amount: Double) =
        MonthHead(name = name, role = BudgetRole.COMMITTED, amount = amount)

    private fun open(name: String) = MonthHead(name = name, role = BudgetRole.OPEN)

    private fun approx(expected: Float, actual: Float, delta: Float = 0.0001f) =
        assertTrue(abs(expected - actual) <= delta, "expected $expected but was $actual")

    @Test
    fun spentOfTotalShowsTheRupeeSignOnceAndPaiseOnlyWhenPresent() {
        assertEquals("₹1,200/5,000", spentOfTotal(1_200.0, 5_000.0))
        assertEquals("₹1,234.50/8,500", spentOfTotalPaise(123_450L, 850_000L))
        assertEquals("₹0/0", spentOfTotal(0.0, 0.0))
        assertEquals("₹1,00,000.25/2,00,000", spentOfTotalPaise(10_000_025L, 20_000_000L))
        assertEquals("18,400", rupeesNumberPaise(1_840_000L))
    }

    @Test
    fun leftOfTotalDaysLeftAndLastMonthUseTheSharedFormats() {
        val left = leftOfTotalPaise(1_840_000L, 3_000_000L)
        assertEquals("₹18,400 left", left.leftText)
        assertEquals("/30,000", left.totalText)

        val over = leftOfTotal(-1_500.0, 12_000.0)
        assertEquals("₹1,500 over", over.leftText)
        assertEquals("/12,000", over.totalText)

        assertEquals("11d left", daysLeftText(11))
        assertEquals("1d left", daysLeftText(1))
        assertEquals("Last day", daysLeftText(0))
        assertEquals("Last day", daysLeftText(-1))

        assertNull(lastMonthHint(0L))
        assertNull(lastMonthHint(-10L))
        assertEquals("Last month ₹1,200", lastMonthHint(120_000L))
        assertEquals("Last month ₹9,99,999.50", lastMonthHint(99_999_950L))
    }

    @Test
    fun useLastMonthRoundsUpToTheNextHundredRupees() {
        assertNull(useLastMonthLabel(0L))
        assertEquals("Use ₹100", useLastMonthLabel(1L))
        assertEquals("Use ₹1,200", useLastMonthLabel(120_000L))
        assertEquals("Use ₹1,300", useLastMonthLabel(120_001L))
        assertEquals("Use ₹1,300", useLastMonthLabel(123_450L))
        assertEquals(10_000L, roundUpTo100Paise(1L))
        assertEquals(120_000L, roundUpTo100Paise(119_001L))
        assertEquals(130_000L, roundUpTo100Paise(120_001L))
    }

    @Test
    fun tabsDefaultToMonthAndPersistRoundTrip() {
        val fresh = FakeSharedPreferences()
        val prefs = AppPrefs(fresh)
        assertEquals("MONTH", prefs.budgetView.value)

        prefs.setBudgetView("DAY")
        assertEquals("DAY", prefs.budgetView.value)
        assertEquals("DAY", fresh.getString("budgetview", null))
        assertEquals("DAY", AppPrefs(fresh).budgetView.value)

        prefs.setBudgetView("MONTH")
        assertEquals("MONTH", prefs.budgetView.value)
        assertEquals("MONTH", AppPrefs(fresh).budgetView.value)

        val old = FakeSharedPreferences()
        old.edit().putString("budgetview", "DAY").apply()
        assertEquals("DAY", AppPrefs(old).budgetView.value)
    }

    @Test
    fun countInSafeTodayWritesMonthlyOnlyInvertedAndPersists() {
        val fake = FakeSharedPreferences()
        val prefs = AppPrefs(fake)
        assertTrue(countsInSafeToday(prefs.monthlyOnlyHeads.value, "Food"))

        // Switching Count in Safe today off stores the head as monthly-only.
        val storedOff = monthlyOnlyValueFor(countInSafeToday = false)
        assertTrue(storedOff)
        prefs.setMonthlyOnlyHead("Food", storedOff)
        assertEquals(setOf("Food"), prefs.monthlyOnlyHeads.value)
        assertEquals(setOf("Food"), AppPrefs(fake).monthlyOnlyHeads.value)
        assertFalse(countsInSafeToday(AppPrefs(fake).monthlyOnlyHeads.value, "Food"))

        // Switching it back on removes the head from monthly-only.
        prefs.setMonthlyOnlyHead("Food", monthlyOnlyValueFor(countInSafeToday = true))
        assertTrue(prefs.monthlyOnlyHeads.value.isEmpty())
        assertTrue(AppPrefs(fake).monthlyOnlyHeads.value.isEmpty())

        // Names with spaces and punctuation still round-trip through preferences.
        val name = "Eating out & cafés / 2"
        prefs.setMonthlyOnlyHead(name, true)
        assertEquals(setOf(name), AppPrefs(fake).monthlyOnlyHeads.value)
        assertEquals(name, decodePrefToken(encodePrefToken(name)))
    }

    @Test
    fun countInSafeTodayChangesTheSafeTodayNumber() {
        val heads = listOf(planned("Food", 5_000.0), planned("Rent", 1_500.0), planned("Gym", 900.0))
        val before = mapOf("Food" to 4_000.0)
        val allCounted = safeToday(30_000.0, heads, emptySet(), before, emptyMap(), 30, 10)
        assertEquals(listOf("Food", "Rent", "Gym"), allCounted.countedHeads)
        assertEquals(toPaise(7_400.0), allCounted.limitPaise)
        assertEquals(toPaise(3_400.0), allCounted.remainingBeforeTodayPaise)
        // (5000 + 1500 + 900) / 30 = 246.66/day.
        assertEquals(24_666L, allCounted.plannedPaise)
        // (4000 + 1500 + 900) / 21 days left = 161.90/day.
        assertEquals(16_190L, allCounted.perDayPaise(true))

        val foodNotCounted = safeToday(
            30_000.0, heads, setOf("Food"), before, emptyMap(), 30, 10
        )
        assertEquals(listOf("Rent", "Gym"), foodNotCounted.countedHeads)
        // Food's spend and Limit are excluded; only Rent + Gym stay in the division.
        assertEquals(toPaise(2_400.0), foodNotCounted.limitPaise)
        assertEquals(toPaise(2_400.0), foodNotCounted.remainingBeforeTodayPaise)
        assertEquals(8_000L, foodNotCounted.plannedPaise) // 2400 / 30
        assertEquals(11_428L, foodNotCounted.perDayPaise(true)) // 2400 / 21

        val fromPrefs = FakeSharedPreferences()
        val prefs = AppPrefs(fromPrefs)
        prefs.setMonthlyOnlyHead("Food", monthlyOnlyValueFor(countInSafeToday = false))
        val reloaded = AppPrefs(fromPrefs).monthlyOnlyHeads.value
        val safe = safeToday(30_000.0, heads, reloaded, before, emptyMap(), 30, 10)
        assertEquals(listOf("Rent", "Gym"), safe.countedHeads)
        assertEquals(listOf("Food"), notCountedHeadNames(heads, reloaded))
    }

    @Test
    fun dayTabRowsListEverySelectableLimitHeadWithBalanceAndCountedState() {
        val heads = listOf(
            planned("Food", 5_000.0),
            planned("Rent", 1_500.0),
            planned("Gym", 900.0),
            committed("EMI", 8_000.0),
            open("Fun")
        )
        val monthlyOnly = setOf("Gym")
        val before = mapOf("Food" to 1_000.0)
        val today = mapOf(
            "Food" to 300.0,
            "Rent" to 120.0,
            "Gym" to 900.0,
            "EMI" to 8_000.0,
            "Fun" to 400.0
        )
        val rows = daySafeHeadRows(heads, monthlyOnly, before, today)

        // Every Limit head can be toggled directly; Bills and Everything else stay out.
        assertEquals(listOf("Food", "Gym", "Rent"), rows.map { it.name })
        assertTrue(rows[0].counted)
        assertFalse(rows[1].counted)
        assertTrue(rows[2].counted)
        assertEquals(toPaise(5_000.0) - toPaise(1_000.0) - toPaise(300.0), rows[0].remainingPaise)
        assertEquals(toPaise(300.0), rows[0].todayPaise)
        assertEquals(toPaise(1_380.0), rows[2].remainingPaise)

        // Not counted only lists Limits the user chose not to count, never Bills or Everything else.
        assertEquals(listOf("Gym"), notCountedHeadNames(heads, setOf("Gym", "EMI", "Fun", "Missing")))
        assertEquals(emptyList<String>(), notCountedHeadNames(heads, emptySet()))

        // Standing daily targets ride along, ignoring non-positive values, and each row keeps
        // the balance before today for the Adjusted division.
        val withTargets = daySafeHeadRows(
            heads, monthlyOnly, before, today,
            mapOf("Food" to 150.0, "Gym" to -5.0, "EMI" to 50.0)
        ).associateBy { it.name }
        assertEquals(15_000L, withTargets.getValue("Food").dailyTargetPaise)
        assertEquals(toPaise(5_000.0) - toPaise(1_000.0), withTargets.getValue("Food").remainingBeforeTodayPaise)
        assertEquals(0L, withTargets.getValue("Gym").dailyTargetPaise)
        assertFalse(withTargets.containsKey("EMI"))
    }

    @Test
    fun monthSplitLegendIsLiveAndOverPlanningNeverBlocksSaving() {
        val normal = monthSplit(30_000.0, 8_000.0, 5_500.0)
        assertFalse(normal.over)
        assertNull(normal.warningText)
        assertNull(normal.raiseLabel)
        assertEquals(listOf("Bills & dues", "Spending caps", "Flexible balance"), normal.lines.map { it.label })
        assertEquals(listOf("₹8,000", "₹5,500", "₹16,500"), normal.lines.map { it.amountText })
        approx(8_000f / 30_000f, normal.fraction(SplitPart.BILLS))
        approx(5_500f / 30_000f, normal.fraction(SplitPart.LIMITS))
        approx(16_500f / 30_000f, normal.fraction(SplitPart.EVERYTHING_ELSE))
        approx(1f, normal.lines.sumOf { it.fraction.toDouble() }.toFloat())

        val over = monthSplit(12_000.0, 8_000.0, 5_500.0)
        assertTrue(over.over)
        assertEquals(0L, over.everythingElsePaise)
        assertEquals("₹0", over.amountText(SplitPart.EVERYTHING_ELSE))
        assertEquals(0f, over.fraction(SplitPart.EVERYTHING_ELSE))
        approx(8_000f / 13_500f, over.fraction(SplitPart.BILLS))
        approx(5_500f / 13_500f, over.fraction(SplitPart.LIMITS))
        approx(1f, over.fraction(SplitPart.BILLS) + over.fraction(SplitPart.LIMITS))
        assertEquals("You've planned ₹1,500 more than your budget.", over.warningText)
        assertEquals(13_500.0, over.raiseToRupees)
        assertEquals("Raise budget to ₹13,500", over.raiseLabel)
        assertEquals("Lower a cap", BudgetCopy.LOWER_A_LIMIT)

        // Saving a budget below Bills + Limits is accepted; the card reports the over-plan instead.
        assertEquals(12_000.0, cleanOverallBudget(12_000.0))
        assertNull(cleanOverallBudget(0.0))
        assertFailsWith<IllegalArgumentException> { cleanOverallBudget(-1.0) }
        assertFailsWith<IllegalArgumentException> { cleanOverallBudget(Double.NaN) }

        val heads = listOf(committed("Rent", 8_000.0), planned("Food", 5_500.0))
        val summary = monthlyBudget(
            month = "2026-12",
            budget = 12_000.0,
            heads = heads,
            commitments = emptyMap(),
            spentByHead = emptyMap(),
            today = LocalDate.of(2026, 12, 16)
        )
        val shown = monthSplit(summary.budget, summary.committedTotal, summary.plannedTotal)
        assertTrue(shown.over)
        assertEquals("You've planned ₹1,500 more than your budget.", shown.warningText)
        assertEquals("Raise budget to ₹13,500", shown.raiseLabel)
    }

    @Test
    fun raiseBudgetRoundsBillsAndLimitsUpToTheNextFiveHundred() {
        val over = monthSplit(10_000.0, 6_000.0, 4_320.0)
        assertTrue(over.over)
        assertEquals(32_000L, over.overplannedPaise)
        assertEquals("You've planned ₹320 more than your budget.", over.warningText)
        assertEquals(10_500.0, over.raiseToRupees)
        assertEquals("Raise budget to ₹10,500", over.raiseLabel)
    }

    @Test
    fun roleNamesUseBillsDuesSpendingCapsAndFlexibleBalance() {
        assertEquals("Bills & dues", roleDisplayName(BudgetRole.COMMITTED))
        assertEquals("Spending caps", roleDisplayName(BudgetRole.PLANNED))
        assertEquals("Flexible balance", roleDisplayName(BudgetRole.OPEN))
        assertEquals(
            "Bill & due: a regular payment, exact or up to a ceiling (rent, EMI)",
            BudgetCopy.BILL_CHOICE
        )
        assertEquals(
            "Spending cap: I want to stay under this (food, travel)",
            BudgetCopy.LIMIT_CHOICE
        )
    }

    @Test
    fun budgetCopyPassesTheWordingLint() {
        val all = BudgetCopy.allStrings.joinToString(" \n ").lowercase()
        listOf("pool", "allocation", "exceed", "commitment", "daily cap").forEach { banned ->
            assertFalse(all.contains(banned), "Budget copy still contains '$banned'")
        }
        listOf(
            "Bills & dues", "Spending caps", "Flexible balance",
            "Bill & due: a regular payment, exact or up to a ceiling (rent, EMI)",
            "Spending cap: I want to stay under this (food, travel)",
            "Count in Safe today",
            "Turn on for heads you spend on most days. Turn off for things you buy now and then.",
            "You've planned ",
            " more than your budget.",
            "Raise budget to ",
            "Lower a cap",
            "Heads in Safe today",
            "Not counted",
            "Tap to include or turn off a head. Touch and hold for a daily target.",
            "Set a daily amount for this head. It can only lower this head's share of Safe today, never raise it.",
            "It stays for later months until you clear it.",
            "A daily target can only lower a head's share of Safe today, never raise it. It stays for later months until you clear it.",
            "Only Spending caps turned on for Safe today are included. Bills & dues, Flexible balance and excluded heads never count.",
            "See Safe today under Budgets → Day",
            "Full & final", "Mark settled", "Reopen",
            " unused → Flexible balance", " over, covered by Flexible balance",
            "Log the payment as an expense in this head, then mark it full & final here.",
            "The bill ceiling stays for next month.",
            "Reopen to reserve the full ceiling again.",
            "Enter at least what is already logged, or edit those entries first.",
            "Open Budgets → Day to turn spending caps on or off."
        ).forEach { required ->
            assertTrue(
                BudgetCopy.allStrings.any { it.contains(required) },
                "Missing required Budget copy: $required"
            )
        }
        assertTrue(BudgetCopy.safeTodayInfoPoints.contains(BudgetCopy.SAFE_TODAY_TARGETS_INFO))
    }
}
