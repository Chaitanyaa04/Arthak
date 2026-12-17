package com.mtracker.app

import android.content.SharedPreferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SafeTodayCardTest {
    private fun planned(name: String, amount: Double, excluded: Boolean = false) =
        MonthHead(name = name, role = BudgetRole.PLANNED, amount = amount, excluded = excluded)

    private fun committed(name: String, amount: Double) =
        MonthHead(name = name, role = BudgetRole.COMMITTED, amount = amount)

    private fun open(name: String) = MonthHead(name = name, role = BudgetRole.OPEN)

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
    fun wholeRupeesUseIndianGroupingAndShowPaiseOnlyWhenPresent() {
        assertEquals("₹0", rupees(0.0))
        assertEquals("₹373", rupees(373.0))
        assertEquals("₹8,500", rupees(8_500.0))
        assertEquals("₹21,000", rupees(21_000.0))
        assertEquals("₹1,00,000", rupees(1_00_000.0))
        assertEquals("₹373.50", rupeesPaise(37_350L))
        assertEquals("₹100.05", rupeesPaise(10_005L))
        assertEquals("−₹80", signedRupees(-80.0))
        assertEquals("+₹80", signedRupees(80.0))
        assertEquals("₹0", signedRupees(0.0))
        assertEquals("₹373 left", leftTodayText(37_300L))
        assertEquals("₹80 over", leftTodayText(-8_000L))
    }

    @Test
    fun cardStatesCoverNoBudgetNoHeadsAndReady() {
        val noBudget = safe(0.0, listOf(planned("Food", 5_000.0)))
        assertEquals(SafeTodayCardKind.NO_BUDGET, safeTodayCardState(noBudget, false).kind)

        val noHeads = safe(30_000.0, listOf(open("Fun"), committed("Rent", 6_000.0)))
        assertEquals(SafeTodayCardKind.NO_HEADS, safeTodayCardState(noHeads, false).kind)

        val zeroEveryday = safe(
            10_000.0,
            listOf(planned("Food", 5_000.0), committed("Rent", 10_000.0))
        )
        val zeroState = safeTodayCardState(zeroEveryday, false)
        assertEquals(SafeTodayCardKind.READY, zeroState.kind)
        assertEquals("₹0", zeroState.amountText)
        assertTrue(zeroState.everydayZero)
    }

    @Test
    fun cardShowsFormulaAndLeftForPlannedAndAdjusted() {
        val budget = 20_000.0
        val heads = listOf(
            planned("Food", 5_000.0),
            planned("Rent", 3_500.0),
            committed("Bills", 8_000.0)
        )
        val monthlyOnly = setOf("Rent")
        val s = safe(
            budget, heads, monthlyOnly,
            before = mapOf("Food" to 2_000.0),
            today = mapOf("Food" to 300.0),
            daysInMonth = 30, dayOfMonth = 20
        )
        val planned = safeTodayCardState(s, false)
        assertEquals("Food", s.countedHeads.single())
        assertEquals("₹8,500", rupeesPaise(s.everydayPaise))
        assertEquals("₹283.33", planned.amountText)
        assertEquals("₹8,500 ÷ 30d", planned.formulaMath)
        assertEquals("₹8,500 ÷ 30d · How?", planned.formulaLabel)
        // ₹283.33 - ₹300 = ₹16.67 over.
        assertEquals("₹16.67 over", planned.leftText)
        assertTrue(planned.over)
        assertEquals(1f, planned.barFraction)

        val adjusted = safeTodayCardState(s, true)
        assertEquals("₹590.90", adjusted.amountText)
        assertEquals("₹6,500 ÷ 11d", adjusted.formulaMath)
        assertEquals("₹290.90 left", adjusted.leftText)
        assertFalse(adjusted.over)
    }

    @Test
    fun spendingTodayChangesLeftNotTheDailyAmount() {
        val heads = listOf(planned("Food", 5_000.0))
        val before = safe(30_000.0, heads)
        val after = safe(30_000.0, heads, today = mapOf("Food" to 300.0))
        val beforeState = safeTodayCardState(before, false)
        val afterState = safeTodayCardState(after, false)
        assertEquals(beforeState.amountText, afterState.amountText)
        assertEquals("₹1,000 left", beforeState.leftText)
        assertEquals("₹700 left", afterState.leftText)
        assertEquals(0.3f, afterState.barFraction)
    }

    @Test
    fun overStateMarksTheCardForTheAmberTone() {
        val s = safe(
            30_000.0, listOf(planned("Food", 5_000.0)),
            today = mapOf("Food" to 1_200.0)
        )
        val state = safeTodayCardState(s, false)
        assertTrue(state.over)
        assertEquals("₹200 over", state.leftText)
        assertEquals(1f, state.barFraction)
    }

    @Test
    fun sheetUsesExactlyTheCardNumbersInBothModes() {
        val heads = listOf(
            planned("Food", 5_000.0),
            planned("Rent", 3_500.0),
            committed("Bills", 8_000.0)
        )
        val s = safe(
            20_000.0, heads, monthlyOnly = setOf("Rent"),
            before = mapOf("Food" to 2_000.0),
            today = mapOf("Food" to 300.0),
            daysInMonth = 30, dayOfMonth = 20
        )
        val how = safeTodayHow(s)
        val planned = safeTodayCardState(s, false)
        val adjusted = safeTodayCardState(s, true)

        assertEquals(planned.amountText, how.plannedPerDayText)
        assertEquals(planned.leftText, how.plannedLeftText)
        assertEquals(planned.formulaMath, how.plannedDivisionText)
        assertEquals(adjusted.amountText, how.adjustedPerDayText)
        assertEquals(adjusted.leftText, how.adjustedLeftText)
        assertEquals(adjusted.formulaMath, how.adjustedDivisionText)

        assertEquals("₹20,000", how.budgetText)
        assertEquals("−₹8,000", how.billsText)
        assertEquals("−₹3,500", how.uncountedLimitsText)
        assertEquals("₹8,500", how.everydayText)
        assertEquals("−₹2,000", how.spentBeforeText)
        assertEquals("₹6,500", how.leftForRestText)
        assertEquals("−₹300", how.plannedSpentTodayText)
        assertEquals("−₹300", how.adjustedSpentTodayText)
        assertEquals("Food", how.countedHeadsText)
    }

    @Test
    fun compactLayoutTriggersOnNarrowWidthOrLargeFontScaleAndShrinksOneStep() {
        assertTrue(safeCardCompact(239f, 1.0f))
        assertFalse(safeCardCompact(240f, 1.0f))
        assertFalse(safeCardCompact(300f, 1.3f))
        assertTrue(safeCardCompact(300f, 1.31f))
        assertEquals(36f, safeCardAmountSizeSp(false))
        assertEquals(32f, safeCardAmountSizeSp(true))
    }

    @Test
    fun themeTokensGiveOledAHairlineAndTheOtherThemesARaisedFill() {
        assertEquals(0f, OledColors.dayCardFill.alpha)
        assertTrue(OledColors.dayCardBorder.alpha > 0.1f && OledColors.dayCardBorder.alpha < 0.2f)

        assertEquals(SoftDarkColors.raised, SoftDarkColors.dayCardFill)
        assertEquals(0f, SoftDarkColors.dayCardBorder.alpha)
        assertEquals(PaperColors.surface, PaperColors.dayCardFill)
        assertEquals(0f, PaperColors.dayCardBorder.alpha)
    }

    @Test
    fun switchingModePersistsInPreferences() {
        val fake = FakeSharedPreferences()
        val prefs = AppPrefs(fake)
        assertFalse(prefs.adjustedDaily.value)
        prefs.setAdjustedDaily(true)
        assertTrue(prefs.adjustedDaily.value)
        assertTrue(fake.getBoolean("adjustdaily", false))
        assertTrue(AppPrefs(fake).adjustedDaily.value)
        prefs.setAdjustedDaily(false)
        assertFalse(AppPrefs(fake).adjustedDaily.value)
    }
}

internal class FakeEditor(private val data: MutableMap<String, Any?>) : SharedPreferences.Editor {
    private val pending = mutableMapOf<String, Any?>()
    private val removed = mutableSetOf<String>()
    private var cleared = false

    override fun putString(key: String?, value: String?): SharedPreferences.Editor =
        applyPut(key, value)
    override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor =
        applyPut(key, values?.toSet())
    override fun putInt(key: String?, value: Int): SharedPreferences.Editor = applyPut(key, value)
    override fun putLong(key: String?, value: Long): SharedPreferences.Editor = applyPut(key, value)
    override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = applyPut(key, value)
    override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = applyPut(key, value)
    override fun remove(key: String?): SharedPreferences.Editor {
        key?.let { removed += it }
        return this
    }
    override fun clear(): SharedPreferences.Editor {
        cleared = true
        return this
    }
    override fun commit(): Boolean {
        apply()
        return true
    }
    override fun apply() {
        if (cleared) data.clear()
        data.keys.removeAll(removed)
        data.putAll(pending)
    }
    private fun applyPut(key: String?, value: Any?): SharedPreferences.Editor {
        if (key != null) pending[key] = value
        return this
    }
}

internal class FakeSharedPreferences : SharedPreferences {
    private val data = mutableMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = data.toMutableMap()
    override fun getString(key: String?, defValue: String?): String? =
        if (data.containsKey(key)) data[key] as? String ?: defValue else defValue
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        if (data.containsKey(key)) (data[key] as? Set<*>).orEmpty().map { it.toString() }.toMutableSet()
        else defValues
    override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        (data[key] as? Boolean) ?: defValue
    override fun contains(key: String?): Boolean = data.containsKey(key)
    override fun edit(): SharedPreferences.Editor = FakeEditor(data)
    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?
    ) {}
    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?
    ) {}
}
