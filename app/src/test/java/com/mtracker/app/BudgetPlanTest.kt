package com.mtracker.app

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
        val allCounted = safeToday(30_000.0, heads, emptySet(), emptyMap(), emptyMap(), 30, 10)
        assertEquals(listOf("Food", "Rent", "Gym"), allCounted.countedHeads)
        assertEquals(0L, allCounted.uncountedLimitsPaise)
        assertEquals(toPaise(30_000.0), allCounted.everydayPaise)
        assertEquals(toPaise(1_000.0), allCounted.perDayPaise(false))

        val foodNotCounted = safeToday(
            30_000.0, heads, setOf("Food"), emptyMap(), emptyMap(), 30, 10
        )
        assertEquals(listOf("Rent", "Gym"), foodNotCounted.countedHeads)
        assertEquals(toPaise(5_000.0), foodNotCounted.uncountedLimitsPaise)
        assertEquals(toPaise(25_000.0), foodNotCounted.everydayPaise)

        val fromPrefs = FakeSharedPreferences()
        val prefs = AppPrefs(fromPrefs)
        prefs.setMonthlyOnlyHead("Food", monthlyOnlyValueFor(countInSafeToday = false))
        val reloaded = AppPrefs(fromPrefs).monthlyOnlyHeads.value
        val safe = safeToday(30_000.0, heads, reloaded, emptyMap(), emptyMap(), 30, 10)
        assertEquals(listOf("Rent", "Gym"), safe.countedHeads)
        assertEquals(listOf("Food"), notCountedHeadNames(heads, reloaded))
    }

    @Test
    fun dailyCapRoundTripsThroughTheBudgetsList() {
        val none = emptyList<Budget>()
        assertTrue(withDailyCap(none, "Food", 0.0).isEmpty())
        assertEquals(emptyList<Budget>(), withDailyCap(none, "Food", -5.0))

        val set = withDailyCap(none, "Food", 500.0)
        assertEquals(listOf(Budget("D|Food", 500.0)), set)
        assertEquals(mapOf("Food" to 500.0), dailyCapsByHead(set))

        val replaced = withDailyCap(set, "Food", 450.0)
        assertEquals(1, replaced.size)
        assertEquals(mapOf("Food" to 450.0), dailyCapsByHead(replaced))

        val cleared = withDailyCap(replaced, "Food", 0.0)
        assertTrue(cleared.isEmpty())

        val mixed = listOf(
            Budget(OVERALL, 30_000.0),
            Budget("D|Food", 500.0),
            Budget("D|Rent", 100.0),
            Budget(DAY_OVERALL, 999.0),
            Budget("D|Gym", 0.0)
        )
        assertEquals(mapOf("Food" to 500.0, "Rent" to 100.0), dailyCapsByHead(mixed))
        assertEquals("D|Food", dailyCapBudgetName("Food"))
    }

    @Test
    fun countedHeadRowsShowSpentOfCapAndTheBar() {
        val heads = listOf(
            planned("Food", 5_000.0),
            planned("Rent", 1_500.0),
            planned("Gym", 900.0),
            committed("EMI", 8_000.0),
            open("Fun")
        )
        val monthlyOnly = setOf("Gym")
        val today = mapOf(
            "Food" to 300.0,
            "Rent" to 120.0,
            "Gym" to 900.0,
            "EMI" to 8_000.0,
            "Fun" to 400.0
        )
        val caps = mapOf("Food" to 500.0, "Rent" to 100.0)
        val rows = dayCountedRows(heads, monthlyOnly, today, caps)

        assertEquals(listOf("Food", "Rent"), rows.map { it.name })
        val food = rows[0]
        assertTrue(food.hasCap)
        assertEquals("₹300/500", food.spentOfCapText)
        approx(0.6f, food.barFraction)
        assertFalse(food.over)

        val rent = rows[1]
        assertTrue(rent.hasCap)
        assertTrue(rent.over)
        assertEquals("₹120/100", rent.spentOfCapText)
        assertEquals(1f, rent.barFraction)

        val noCaps = dayCountedRows(heads, monthlyOnly, today, emptyMap())
        assertEquals(listOf("Food", "Rent"), noCaps.map { it.name })
        assertFalse(noCaps[0].hasCap)
        assertEquals("", noCaps[0].spentOfCapText)

        // Not counted only lists Limits the user chose not to count, never Bills or Everything else.
        assertEquals(listOf("Gym"), notCountedHeadNames(heads, setOf("Gym", "EMI", "Fun", "Missing")))
        assertEquals(emptyList<String>(), notCountedHeadNames(heads, emptySet()))
    }

    @Test
    fun monthSplitLegendIsLiveAndOverPlanningNeverBlocksSaving() {
        val normal = monthSplit(30_000.0, 8_000.0, 5_500.0)
        assertFalse(normal.over)
        assertNull(normal.warningText)
        assertNull(normal.raiseLabel)
        assertEquals(listOf("Bills", "Limits", "Everything else"), normal.lines.map { it.label })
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
        assertEquals("Lower a limit", BudgetCopy.LOWER_A_LIMIT)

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
    fun roleNamesUseBillsLimitsAndEverythingElse() {
        assertEquals("Bills", roleDisplayName(BudgetRole.COMMITTED))
        assertEquals("Limits", roleDisplayName(BudgetRole.PLANNED))
        assertEquals("Everything else", roleDisplayName(BudgetRole.OPEN))
        assertEquals("Bill: I pay this exact amount (rent, EMI)", BudgetCopy.BILL_CHOICE)
        assertEquals("Limit: I want to stay under this (food, travel)", BudgetCopy.LIMIT_CHOICE)
    }

    @Test
    fun budgetCopyPassesTheWordingLint() {
        val all = BudgetCopy.allStrings.joinToString(" \n ").lowercase()
        listOf("pool", "allocation", "exceed", "commitment").forEach { banned ->
            assertFalse(all.contains(banned), "Budget copy still contains '$banned'")
        }
        listOf(
            "Bills", "Limits", "Everything else",
            "Bill: I pay this exact amount (rent, EMI)",
            "Limit: I want to stay under this (food, travel)",
            "Count in Safe today",
            "Turn on for heads you spend on most days. Turn off for things you buy now and then.",
            "You've planned ",
            " more than your budget.",
            "Raise budget to ",
            "Lower a limit",
            "Today · Counted heads",
            "Not counted"
        ).forEach { required ->
            assertTrue(
                BudgetCopy.allStrings.any { it.contains(required) },
                "Missing required Budget copy: $required"
            )
        }
    }
}
