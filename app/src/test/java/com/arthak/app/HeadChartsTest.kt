package com.arthak.app

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HeadChartsTest {
    private val zone: ZoneId = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 25)

    private fun ms(day: LocalDate): Long = day.atStartOfDay(zone).toInstant().toEpochMilli()
    private fun day(d: LocalDate): Long = ms(d) + 12 * 3_600_000L

    private fun planned(name: String, amount: Double, excluded: Boolean = false) =
        MonthHead(name = name, role = BudgetRole.PLANNED, amount = amount, excluded = excluded)

    private fun open(name: String) = MonthHead(name = name, role = BudgetRole.OPEN)

    private fun heads() = listOf(planned("Food", 3_000.0), open("Other"), planned("Excluded", 1_000.0, excluded = true))

    private fun expense(
        amount: Double, d: LocalDate, head: String = "Food", merchant: String = "",
        refund: Boolean = false, excluded: Boolean = false, type: String = "EXPENSE"
    ) = Txn(
        type = type, amount = amount, merchant = merchant, date = day(d),
        category = head, accountId = 1L, excludeFromBudget = excluded, isRefund = refund
    )

    private fun close(expected: Double, actual: Double) = assertEquals(expected, actual, 0.001)

    @Test
    fun oneMonthColumnsKeepNetSpendAndRespectVisibleSpendRules() {
        val rows = listOf(
            expense(500.0, today),
            expense(300.0, LocalDate.of(2026, 11, 26)),
            expense(100.0, LocalDate.of(2026, 12, 20), refund = true),
            expense(200.0, LocalDate.of(2026, 11, 25)),
            expense(999.0, today, excluded = true),
            expense(100.0, today, head = "Other"),
            expense(5000.0, today, type = "INCOME")
        )
        val data = buildHeadChart(
            HeadChartType.COLUMNS, ChartPeriod.ONE_M, "Food", rows, today, heads(), zone = zone
        ) as ColumnChartData

        assertEquals(30, data.points.size)
        assertEquals(3, data.txnCount)
        close(700.0, data.total)
        close(500.0, data.maxValue)
        close(-100.0, data.minValue)
        assertEquals("26 Nov", data.points.first().label)
        close(300.0, data.points.first().value)
        assertEquals("25 Dec", data.points.last().label)
        close(500.0, data.points.last().value)
        close(-100.0, data.points.first { it.label == "20 Dec" }.value)

        // Excluded heads never produce a chart series.
        val excluded = buildHeadChart(
            HeadChartType.COLUMNS, ChartPeriod.ONE_M, "Excluded", rows, today, heads(), zone = zone
        ) as ColumnChartData
        assertFalse(excluded.hasData)
        assertEquals(0, excluded.txnCount)
        close(0.0, excluded.total)
    }

    @Test
    fun paceAddsRunningNetSpendWithDailyAverageReference() {
        val rows = listOf(
            expense(300.0, LocalDate.of(2026, 11, 26)),
            expense(100.0, LocalDate.of(2026, 12, 20), refund = true),
            expense(500.0, today)
        )
        val data = buildHeadChart(
            HeadChartType.PACE, ChartPeriod.ONE_M, "Food", rows, today, heads(), zone = zone
        ) as PaceChartData

        assertEquals(30, data.points.size)
        assertEquals(30, data.elapsedDays)
        assertEquals(3, data.txnCount)
        close(700.0, data.total)
        close(700.0 / 30.0, data.dailyAverage)
        close(300.0, data.points.first().value)
        close(-100.0, data.points[24].secondary)
        close(200.0, data.points[24].value)
        close(700.0, data.points.last().value)
        close(700.0, data.maxValue)
        close(0.0, data.minValue)
    }

    @Test
    fun periodWindowsBucketDaysWeeksAndMonths() {
        val rows = listOf(expense(100.0, today))
        val oneMonth = buildHeadChart(HeadChartType.COLUMNS, ChartPeriod.ONE_M, "Food", rows, today, heads(), zone = zone) as ColumnChartData
        val threeMonths = buildHeadChart(HeadChartType.COLUMNS, ChartPeriod.THREE_M, "Food", rows, today, heads(), zone = zone) as ColumnChartData
        val sixMonths = buildHeadChart(HeadChartType.COLUMNS, ChartPeriod.SIX_M, "Food", rows, today, heads(), zone = zone) as ColumnChartData
        val oneYear = buildHeadChart(HeadChartType.COLUMNS, ChartPeriod.ONE_Y, "Food", rows, today, heads(), zone = zone) as ColumnChartData

        assertEquals(30, oneMonth.points.size)
        assertEquals(13, threeMonths.points.size)
        assertEquals(27, sixMonths.points.size)
        assertEquals(12, oneYear.points.size)
        assertEquals("Dec 2025", oneYear.points.first().label)
        assertEquals("Nov 2026", oneYear.points.last().label)
        close(100.0, oneYear.points.last().value)
        assertEquals(1, oneYear.points.last().count)
    }

    @Test
    fun merchantsGroupTrimmedAndBlankNamesAndIgnoreNegativeNets() {
        val rows = listOf(
            expense(300.0, today, merchant = "Swiggy"),
            expense(100.0, today, merchant = " Swiggy "),
            expense(150.0, today, merchant = "Swiggy", refund = true),
            expense(200.0, today, merchant = "Zomato"),
            expense(50.0, today, merchant = ""),
            expense(30.0, today, merchant = "Neg"),
            expense(80.0, today, merchant = "Neg", refund = true)
        )
        val data = buildHeadChart(
            HeadChartType.MERCHANTS, ChartPeriod.ONE_M, "Food", rows, today, heads(), zone = zone
        ) as MerchantChartData

        assertEquals(7, data.txnCount)
        close(450.0, data.total)
        assertEquals(listOf("Swiggy", "Zomato", "No merchant"), data.points.map { it.label })
        assertEquals(listOf(250.0, 200.0, 50.0), data.points.map { it.value })
        assertEquals("Swiggy", data.topMerchant?.label)
        close(250.0, data.topMerchant?.value ?: 0.0)
        assertEquals(3, data.points.first().count)
    }

    @Test
    fun merchantsLimitToSixWithDeterministicTieOrder() {
        val rows = listOf(
            expense(10.0, today, merchant = "A"),
            expense(10.0, today, merchant = "B"),
            expense(20.0, today, merchant = "C"),
            expense(20.0, today, merchant = "D"),
            expense(30.0, today, merchant = "E"),
            expense(30.0, today, merchant = "F"),
            expense(40.0, today, merchant = "G")
        )
        val data = buildHeadChart(
            HeadChartType.MERCHANTS, ChartPeriod.ONE_M, "Food", rows, today, heads(), zone = zone
        ) as MerchantChartData
        assertEquals(6, data.points.size)
        assertEquals(listOf("G", "E", "F", "C", "D", "A"), data.points.map { it.label })
    }

    @Test
    fun calendarCountsBusiestDayAndActiveDays() {
        val rows = listOf(
            expense(500.0, today),
            expense(200.0, today.minusDays(1)),
            expense(300.0, LocalDate.of(2026, 11, 26)),
            expense(100.0, LocalDate.of(2026, 12, 20), refund = true)
        )
        val data = buildHeadChart(
            HeadChartType.CALENDAR, ChartPeriod.ONE_M, "Food", rows, today, heads(), zone = zone
        ) as CalendarChartData

        assertEquals(30, data.days.size)
        assertEquals(4, data.activeDays)
        assertEquals(4, data.txnCount)
        close(900.0, data.total)
        close(500.0, data.maxValue)
        assertEquals(today, data.busiest?.date)
        close(500.0, data.busiest?.value ?: 0.0)
        assertEquals("25 Dec", data.days.last().label)
        assertEquals(LocalDate.of(2026, 11, 26), data.fromDate)
        assertEquals(LocalDate.of(2026, 12, 26), data.toDateExclusive)
    }

    @Test
    fun spreadCountsPositiveEntriesByBandAndComputesAverageAndMedian() {
        val rows = listOf(
            expense(50.0, today), expense(100.0, today), expense(150.0, today),
            expense(200.0, today), expense(500.0, today), expense(700.0, today),
            expense(1_500.0, today), expense(3_000.0, today), expense(7_000.0, today),
            expense(10_000.0, today), expense(12_000.0, today),
            expense(999.0, today, refund = true)
        )
        val data = buildHeadChart(
            HeadChartType.SPREAD, ChartPeriod.ONE_M, "Food", rows, today, heads(), zone = zone
        ) as SpreadChartData

        assertEquals(11, data.entryCount)
        assertEquals(7, data.bands.size)
        assertEquals(listOf("Under 100", "100-500", "500-1k", "1k-2k", "2k-5k", "5k-10k", "10k+"),
            data.bands.map { it.label })
        assertEquals(listOf(1, 3, 2, 1, 1, 1, 2), data.bands.map { it.count })
        close(50.0, data.bands[0].secondary)
        close(450.0, data.bands[1].secondary)
        close(1_200.0, data.bands[2].secondary)
        close(35_200.0, data.total)
        close(35_200.0 / 11.0, data.average)
        close(700.0, data.median)
    }

    @Test
    fun budgetBarNeedsPositiveCapAndTracksNetSpentAgainstScaledCap() {
        val rows = listOf(
            expense(1_500.0, today),
            expense(700.0, today, refund = true)
        )
        val month = buildHeadChart(
            HeadChartType.BUDGET, ChartPeriod.ONE_M, "Food", rows, today, heads(),
            monthlyCap = 1_000.0, zone = zone
        ) as BudgetChartData
        close(800.0, month.spent)
        close(1_000.0, month.budget)
        close(0.8, month.fraction)
        assertFalse(month.overBudget)
        close(0.0, month.over)

        val quarter = buildHeadChart(
            HeadChartType.BUDGET, ChartPeriod.THREE_M, "Food", rows, today, heads(),
            monthlyCap = 1_000.0, zone = zone
        ) as BudgetChartData
        close(3_000.0, quarter.budget)
        close(800.0 / 3_000.0, quarter.fraction)
        assertEquals(3, quarter.months)

        val over = buildHeadChart(
            HeadChartType.BUDGET, ChartPeriod.ONE_M, "Food",
            listOf(expense(6_500.0, today)), today, heads(), monthlyCap = 1_000.0, zone = zone
        ) as BudgetChartData
        assertTrue(over.overBudget)
        close(6.5, over.fraction)
        close(5_500.0, over.over)

        assertNull(buildHeadChart(HeadChartType.BUDGET, ChartPeriod.ONE_M, "Food", rows, today, heads(), monthlyCap = 0.0, zone = zone))
        assertNull(buildHeadChart(HeadChartType.BUDGET, ChartPeriod.ONE_M, "Food", rows, today, heads(), monthlyCap = -1.0, zone = zone))
        assertNull(buildHeadChart(HeadChartType.BUDGET, ChartPeriod.ONE_M, "Food", rows, today, heads(), monthlyCap = Double.NaN, zone = zone))
    }

    @Test
    fun emptyRefundOnlyAndSingleEntryNeverDivideByZero() {
        val emptyCols = buildHeadChart(HeadChartType.COLUMNS, ChartPeriod.ONE_M, "Food", emptyList(), today, heads(), zone = zone) as ColumnChartData
        assertFalse(emptyCols.hasData)
        close(0.0, emptyCols.total)
        assertEquals(30, emptyCols.points.size)
        close(0.0, emptyCols.maxValue)
        close(0.0, emptyCols.minValue)

        val emptyPace = buildHeadChart(HeadChartType.PACE, ChartPeriod.ONE_M, "Food", emptyList(), today, heads(), zone = zone) as PaceChartData
        assertFalse(emptyPace.hasData)
        close(0.0, emptyPace.dailyAverage)

        val emptyMerchants = buildHeadChart(HeadChartType.MERCHANTS, ChartPeriod.ONE_M, "Food", emptyList(), today, heads(), zone = zone) as MerchantChartData
        assertFalse(emptyMerchants.hasData)
        assertNull(emptyMerchants.topMerchant)

        val emptyCalendar = buildHeadChart(HeadChartType.CALENDAR, ChartPeriod.ONE_M, "Food", emptyList(), today, heads(), zone = zone) as CalendarChartData
        assertFalse(emptyCalendar.hasData)
        assertNull(emptyCalendar.busiest)
        close(0.0, emptyCalendar.maxValue)

        val emptySpread = buildHeadChart(HeadChartType.SPREAD, ChartPeriod.ONE_M, "Food", emptyList(), today, heads(), zone = zone) as SpreadChartData
        assertFalse(emptySpread.hasData)
        close(0.0, emptySpread.average)
        close(0.0, emptySpread.median)

        val refund = listOf(expense(500.0, today, refund = true))
        val cols = buildHeadChart(HeadChartType.COLUMNS, ChartPeriod.ONE_M, "Food", refund, today, heads(), zone = zone) as ColumnChartData
        assertTrue(cols.hasData)
        close(-500.0, cols.total)
        close(-500.0, cols.points.last().value)
        close(-500.0, cols.minValue)
        close(0.0, cols.maxValue)

        val pace = buildHeadChart(HeadChartType.PACE, ChartPeriod.ONE_M, "Food", refund, today, heads(), zone = zone) as PaceChartData
        close(-500.0, pace.points.last().value)
        close(-500.0, pace.minValue)
        close(-500.0 / 30.0, pace.dailyAverage)

        val spread = buildHeadChart(HeadChartType.SPREAD, ChartPeriod.ONE_M, "Food", refund, today, heads(), zone = zone) as SpreadChartData
        assertFalse(spread.hasData)
        assertEquals(0, spread.entryCount)

        val budget = buildHeadChart(HeadChartType.BUDGET, ChartPeriod.ONE_M, "Food", refund, today, heads(), monthlyCap = 1_000.0, zone = zone) as BudgetChartData
        close(-500.0, budget.spent)
        close(0.0, budget.fraction)
        assertFalse(budget.overBudget)

        val single = buildHeadChart(HeadChartType.COLUMNS, ChartPeriod.ONE_M, "Food", listOf(expense(42.0, today)), today, heads(), zone = zone) as ColumnChartData
        assertEquals(1, single.txnCount)
        close(42.0, single.total)
        close(42.0, single.maxValue)
    }

    @Test
    fun localTimezoneBoundariesDecideWhichDayAndWindowCounts() {
        val ny = ZoneId.of("America/New_York")
        // 04:30Z on 26 Nov is still 25 Nov in New York; 05:30Z is 26 Nov local.
        val beforeLocalMidnight = LocalDate.of(2026, 11, 26).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() + 4 * 3_600_000L + 30 * 60_000L
        val afterLocalMidnight = LocalDate.of(2026, 11, 26).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() + 5 * 3_600_000L + 30 * 60_000L
        val rows = listOf(
            Txn(type = "EXPENSE", amount = 100.0, date = beforeLocalMidnight, category = "Food", accountId = 1L),
            Txn(type = "EXPENSE", amount = 200.0, date = afterLocalMidnight, category = "Food", accountId = 1L)
        )
        val data = buildHeadChart(
            HeadChartType.COLUMNS, ChartPeriod.ONE_M, "Food", rows, today, heads(), zone = ny
        ) as ColumnChartData
        close(200.0, data.total)
        assertEquals(1, data.txnCount)
        close(200.0, data.points.first().value)

        // The day after today ends the local window and never counts yet.
        val tomorrow = LocalDate.of(2026, 12, 26).atStartOfDay(ny).toInstant().toEpochMilli() + 60_000L
        val withFuture = buildHeadChart(
            HeadChartType.COLUMNS, ChartPeriod.ONE_M, "Food",
            rows + Txn(type = "EXPENSE", amount = 900.0, date = tomorrow, category = "Food", accountId = 1L),
            today, heads(), zone = ny
        ) as ColumnChartData
        close(200.0, withFuture.total)
    }

    @Test
    fun unknownBlankAndExcludedHeadsProduceNoSeries() {
        val rows = listOf(
            expense(500.0, today),
            expense(500.0, today, head = "Ghost"),
            expense(500.0, today, head = "")
        )
        listOf("", "Ghost", "Excluded").forEach { name ->
            val columns = buildHeadChart(
                HeadChartType.COLUMNS, ChartPeriod.ONE_M, name, rows, today, heads(), zone = zone
            ) as ColumnChartData
            assertFalse(columns.hasData)
            assertEquals(0, columns.txnCount)
            close(0.0, columns.total)
            close(0.0, columns.points.sumOf { it.value })

            val budget = buildHeadChart(
                HeadChartType.BUDGET, ChartPeriod.ONE_M, name, rows, today, heads(),
                monthlyCap = 1_000.0, zone = zone
            ) as BudgetChartData
            assertEquals(0, budget.txnCount)
            close(0.0, budget.spent)
            close(1_000.0, budget.budget)
            close(0.0, budget.fraction)
        }
    }

    @Test
    fun everyPeriodBucketSumsToNetSpendWithoutDroppingDays() {
        // The 6M window ending 25 Dec 2026 starts 26 Jun 2026.
        val edge = LocalDate.of(2026, 6, 26)
        val rows = listOf(
            expense(100.0, edge),
            expense(200.0, today),
            expense(50.0, today, refund = true)
        )
        ChartPeriod.entries.forEach { period ->
            val columns = buildHeadChart(
                HeadChartType.COLUMNS, period, "Food", rows, today, heads(), zone = zone
            ) as ColumnChartData
            close(columns.total, columns.points.sumOf { it.value })
            assertEquals(columns.txnCount, columns.points.sumOf { it.count })

            val pace = buildHeadChart(
                HeadChartType.PACE, period, "Food", rows, today, heads(), zone = zone
            ) as PaceChartData
            close(pace.total, pace.points.last().value)
            assertEquals(pace.txnCount, pace.points.sumOf { it.count })

            val calendar = buildHeadChart(
                HeadChartType.CALENDAR, period, "Food", rows, today, heads(), zone = zone
            ) as CalendarChartData
            close(calendar.total, calendar.days.sumOf { it.value })
        }
        val six = buildHeadChart(
            HeadChartType.COLUMNS, ChartPeriod.SIX_M, "Food", rows, today, heads(), zone = zone
        ) as ColumnChartData
        assertEquals(27, six.points.size)
        assertEquals(3, six.txnCount)
        close(250.0, six.total)
        // The first bucket starts on the window's first day, so its edge entry is never dropped.
        close(100.0, six.points.first().value)

        val three = buildHeadChart(
            HeadChartType.COLUMNS, ChartPeriod.THREE_M, "Food", rows, today, heads(), zone = zone
        ) as ColumnChartData
        assertEquals(2, three.txnCount)
        close(150.0, three.total)
    }

    // ---------- storage and prefs ----------

    @Test
    fun headChartsEncodeDecodeRoundTripAllowsDuplicatesAndCapsPerHead() {
        val first = HeadChart("a1", HeadChartType.COLUMNS, ChartPeriod.ONE_M)
        val duplicateType = HeadChart("a2", HeadChartType.COLUMNS, ChartPeriod.ONE_M)
        val budget = HeadChart("a3", HeadChartType.BUDGET, ChartPeriod.ONE_Y)
        val encoded = encodeHeadCharts(
            mapOf("Food" to listOf(first, duplicateType, budget), "Rent" to listOf(HeadChart("b1", HeadChartType.PACE, ChartPeriod.THREE_M)))
        )
        val decoded = decodeHeadCharts(encoded)
        assertEquals(listOf(first, duplicateType, budget), decoded["Food"])
        assertEquals(listOf(HeadChart("b1", HeadChartType.PACE, ChartPeriod.THREE_M)), decoded["Rent"])

        // Invalid and corrupt entries are dropped rather than crashing the screen.
        val corrupt = JSONObject()
            .put("Food", JSONArray()
                .put(JSONObject().put("id", "keep").put("type", "PACE").put("period", "6M"))
                .put(JSONObject().put("id", "keep").put("type", "COLUMNS").put("period", "1M"))
                .put(JSONObject().put("id", "bad type").put("type", "COLUMNS").put("period", "1M"))
                .put(JSONObject().put("id", "unknown").put("type", "SANKEY").put("period", "1M"))
                .put(JSONObject().put("id", "badperiod").put("type", "PACE").put("period", "2W")))
            .put("Rent", "not-an-array")
            .toString()
        assertEquals(
            mapOf("Food" to listOf(HeadChart("keep", HeadChartType.PACE, ChartPeriod.SIX_M))),
            decodeHeadCharts(corrupt)
        )
        assertTrue(decodeHeadCharts("not json").isEmpty())
        assertTrue(decodeHeadCharts(null).isEmpty())

        val thirteen = (0 until 13).map { HeadChart("id$it", HeadChartType.COLUMNS, ChartPeriod.ONE_M) }
        val capped = encodeHeadCharts(mapOf("Food" to thirteen))
        assertEquals(12, decodeHeadCharts(capped).getValue("Food").size)

        // New chart kinds round-trip through the same storage keys.
        val expanded = listOf(
            HeadChart("p1", HeadChartType.PIE, ChartPeriod.THREE_M),
            HeadChart("r1", HeadChartType.RING, ChartPeriod.SIX_M),
            HeadChart("rd1", HeadChartType.RADAR, ChartPeriod.ONE_Y)
        )
        assertEquals(expanded, decodeHeadCharts(encodeHeadCharts(mapOf("Food" to expanded)))["Food"])
    }

    @Test
    fun prefsChartMutationsPersistDuplicateCardsMoveRemoveAndRestore() {
        val fake = FakeSharedPreferences()
        val prefs = AppPrefs(fake)
        assertTrue(prefs.headCharts.value.isEmpty())

        assertTrue(prefs.addHeadChart("Food", HeadChartType.COLUMNS, ChartPeriod.ONE_M))
        assertTrue(prefs.addHeadChart("Food", HeadChartType.COLUMNS, ChartPeriod.ONE_M))
        assertTrue(prefs.addHeadChart("Food", HeadChartType.MERCHANTS, ChartPeriod.THREE_M))
        assertTrue(prefs.addHeadChart("Rent", HeadChartType.PACE, ChartPeriod.SIX_M))
        val food = prefs.headCharts.value.getValue("Food")
        assertEquals(3, food.size)
        assertEquals(food[0].type, food[1].type)
        assertEquals(food[0].period, food[1].period)
        assertTrue(food[0].id != food[1].id)
        assertEquals(4, prefs.headCharts.value.values.flatten().map { it.id }.toSet().size)

        val secondId = food[1].id
        assertTrue(prefs.setHeadChartPeriod("Food", secondId, ChartPeriod.ONE_Y))
        assertEquals(ChartPeriod.ONE_Y, prefs.headCharts.value.getValue("Food")[1].period)
        assertFalse(prefs.setHeadChartPeriod("Food", secondId, ChartPeriod.ONE_Y))

        assertTrue(prefs.moveHeadChart("Food", secondId, -1))
        assertEquals(listOf(secondId, food[0].id, food[2].id), prefs.headCharts.value.getValue("Food").map { it.id })
        assertFalse(prefs.moveHeadChart("Food", secondId, -1))
        assertTrue(prefs.moveHeadChart("Food", secondId, 1))
        assertEquals(food[0].id, prefs.headCharts.value.getValue("Food")[0].id)

        val reloaded = AppPrefs(fake)
        assertEquals(prefs.headCharts.value, reloaded.headCharts.value)

        val charts = prefs.headCharts.value.getValue("Food")
        val removedIndex = 1
        val removed = prefs.removeHeadChart("Food", charts[removedIndex].id)
        assertNotNull(removed)
        assertEquals(2, prefs.headCharts.value.getValue("Food").size)
        assertTrue(prefs.restoreHeadChart("Food", removedIndex, removed!!))
        assertEquals(charts, prefs.headCharts.value.getValue("Food"))
        assertFalse(prefs.restoreHeadChart("Food", removedIndex, removed))

        // Removing the last card on a head drops the head and the stored key when all are gone.
        prefs.removeHeadChart("Rent", prefs.headCharts.value.getValue("Rent").single().id)
        assertFalse(prefs.headCharts.value.containsKey("Rent"))
        prefs.headCharts.value.getValue("Food").forEach { prefs.removeHeadChart("Food", it.id) }
        assertTrue(prefs.headCharts.value.isEmpty())
        assertNull(fake.getString("headcharts", null))

        assertEquals(12, (0 until 15).count { prefs.addHeadChart("Dining", HeadChartType.SPREAD, ChartPeriod.ONE_M) })
    }

    @Test
    fun restoreReplacesChartsAndLegacyBackupWithoutChartsClearsThem() {
        val fake = FakeSharedPreferences()
        val prefs = AppPrefs(fake)
        prefs.addHeadChart("Old", HeadChartType.PACE, ChartPeriod.ONE_M)
        val restored = mapOf(
            "Food" to listOf(
                HeadChart("restored-1", HeadChartType.COLUMNS, ChartPeriod.THREE_M),
                HeadChart("restored-2", HeadChartType.BUDGET, ChartPeriod.SIX_M)
            )
        )
        prefs.reconcileAfterRestore(
            monthlyOnly = emptySet(), accountIds = emptySet(), txnIds = emptySet(), insightKeys = emptySet(),
            charts = restored
        )
        assertEquals(restored, prefs.headCharts.value)
        assertEquals(restored, AppPrefs(fake).headCharts.value)

        // An older backup has no charts array, so restoring it clears old chart cards.
        prefs.reconcileAfterRestore(emptySet(), emptySet(), emptySet(), emptySet())
        assertTrue(prefs.headCharts.value.isEmpty())
        assertTrue(AppPrefs(fake).headCharts.value.isEmpty())
    }

    // ---------- backup ----------

    private fun backupBase(schema: Int = 11): JSONObject = JSONObject()
        .put("app", "Arthak")
        .put("schema", schema)
        .put("exportedAt", 1_800_000_000_000L)
        .put(
            "accounts",
            JSONArray().put(JSONObject().put("id", 1L).put("name", "Cash").put("type", "CASH").put("opening", 0.0))
        )
        .put("transactions", JSONArray())
        .put("budgets", JSONArray())
        .put(
            "categories",
            JSONArray()
                .put(JSONObject().put("name", "Food").put("kind", "EXPENSE"))
                .put(JSONObject().put("name", "Dining").put("kind", "EXPENSE"))
                .put(JSONObject().put("name", "Salary").put("kind", "INCOME"))
        )
        .put("recurring", JSONArray())

    private fun chartJson(head: String, id: String, type: String, period: String) = JSONObject()
        .put("head", head).put("id", id).put("type", type).put("period", period)

    @Test
    fun backupChartsRoundTripAndParseFiltersUnknownOrIncomeHeads() {
        val original = mapOf(
            "Food" to listOf(
                HeadChart("c1", HeadChartType.COLUMNS, ChartPeriod.ONE_M),
                HeadChart("c2", HeadChartType.COLUMNS, ChartPeriod.ONE_M)
            ),
            "Dining" to listOf(HeadChart("c3", HeadChartType.PACE, ChartPeriod.ONE_Y))
        )
        val array = chartsBackupArray(original)
        assertEquals(3, array.length())
        val parsed = parseBackupCharts(array, setOf("Food", "Dining"))
        assertEquals(original, parsed)

        val backup = backupBase()
            .put("charts", JSONArray()
                .put(chartJson("Food", "c1", "COLUMNS", "1M"))
                .put(chartJson("Food", "c2", "BUDGET", "3M"))
                .put(chartJson("Dining", "c3", "SPREAD", "6M"))
                .put(chartJson("Missing", "c4", "PACE", "1Y"))
                .put(chartJson("Salary", "c5", "CALENDAR", "1M")))
        val result = BackupManager.parse(backup.toString(), null)
        assertEquals(
            mapOf(
                "Food" to listOf(
                    HeadChart("c1", HeadChartType.COLUMNS, ChartPeriod.ONE_M),
                    HeadChart("c2", HeadChartType.BUDGET, ChartPeriod.THREE_M)
                ),
                "Dining" to listOf(HeadChart("c3", HeadChartType.SPREAD, ChartPeriod.SIX_M))
            ),
            result.charts
        )
    }

    @Test
    fun legacyBackupWithoutChartsParsesToEmptyCharts() {
        val result = BackupManager.parse(backupBase(10).toString(), null)
        assertTrue(result.charts.isEmpty())
        val schema11 = BackupManager.parse(backupBase(11).toString(), null)
        assertTrue(schema11.charts.isEmpty())
    }

    @Test
    fun invalidBackupChartsAreRejected() {
        assertFailsWith<IllegalArgumentException> {
            BackupManager.parse(
                backupBase().put("charts", JSONArray().put(chartJson("Food", "c1", "SANKEY", "1M"))).toString(),
                null
            )
        }
        assertFailsWith<IllegalArgumentException> {
            BackupManager.parse(
                backupBase().put("charts", JSONArray().put(chartJson("Food", "c1", "PACE", "2W"))).toString(),
                null
            )
        }
        assertFailsWith<IllegalArgumentException> {
            BackupManager.parse(
                backupBase().put("charts", JSONArray().put(chartJson("Food", "bad id", "PACE", "1M"))).toString(),
                null
            )
        }
        assertFailsWith<IllegalArgumentException> {
            BackupManager.parse(
                backupBase().put("charts", JSONArray()
                    .put(chartJson("Food", "dup", "COLUMNS", "1M"))
                    .put(chartJson("Food", "dup", "PACE", "3M"))).toString(),
                null
            )
        }
        assertFailsWith<IllegalArgumentException> {
            val thirteen = JSONArray()
            (0 until 13).forEach { thirteen.put(chartJson("Food", "id$it", "COLUMNS", "1M")) }
            BackupManager.parse(backupBase().put("charts", thirteen).toString(), null)
        }
        assertFailsWith<IllegalArgumentException> {
            BackupManager.parse(
                backupBase().put("charts", JSONArray().put(chartJson("", "c1", "COLUMNS", "1M"))).toString(),
                null
            )
        }
    }

    // ---------- pie, ring and radar ----------

    @Test
    fun pieCombinesTopSixNetSharesIntoOtherAndDropsNegativeGroups() {
        val rows = listOf(
            expense(600.0, today, merchant = "A"),
            expense(100.0, today, merchant = "A", refund = true),
            expense(200.0, today, merchant = " B "),
            expense(170.0, today, merchant = "C"),
            expense(160.0, today, merchant = "D"),
            expense(150.0, today, merchant = "E"),
            expense(140.0, today, merchant = "F"),
            expense(130.0, today, merchant = "G"),
            expense(120.0, today, merchant = "H"),
            expense(50.0, today, merchant = ""),
            expense(40.0, today, merchant = "Neg"),
            expense(100.0, today, merchant = "Neg", refund = true)
        )
        val data = buildHeadChart(
            HeadChartType.PIE, ChartPeriod.ONE_M, "Food", rows, today, heads(), zone = zone
        ) as ShareChartData
        assertFalse(data.ring)
        assertEquals(12, data.txnCount)
        close(1_620.0, data.total)
        assertEquals(listOf("A", "B", "C", "D", "E", "F", "Other"), data.slices.map { it.label })
        assertEquals(listOf(500.0, 200.0, 170.0, 160.0, 150.0, 140.0, 300.0), data.slices.map { it.value })
        assertEquals(listOf(2, 1, 1, 1, 1, 1, 3), data.slices.map { it.count })
        assertTrue(data.hasData)

        val empty = buildHeadChart(
            HeadChartType.PIE, ChartPeriod.ONE_M, "Food", emptyList(), today, heads(), zone = zone
        ) as ShareChartData
        assertTrue(empty.slices.isEmpty())
        assertFalse(empty.hasData)
    }

    @Test
    fun ringUsesNetWeekdaySharesAndRadarBuildsMondayToSundayAxes() {
        val rows = listOf(
            expense(500.0, today, merchant = "Swiggy"),
            expense(100.0, today, merchant = "Swiggy", refund = true),
            expense(250.0, today.minusDays(1), merchant = "Uber"),
            expense(50.0, today.minusDays(4), merchant = "Bus")
        )
        val ring = buildHeadChart(
            HeadChartType.RING, ChartPeriod.ONE_M, "Food", rows, today, heads(), zone = zone
        ) as ShareChartData
        assertTrue(ring.ring)
        assertEquals(listOf("Fri", "Thu", "Mon"), ring.slices.map { it.label })
        assertEquals(listOf(400.0, 250.0, 50.0), ring.slices.map { it.value })
        assertEquals(listOf(2, 1, 1), ring.slices.map { it.count })
        close(700.0, ring.total)

        val radar = buildHeadChart(
            HeadChartType.RADAR, ChartPeriod.ONE_M, "Food", rows, today, heads(), zone = zone
        ) as RadarChartData
        assertEquals(listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"), radar.axes.map { it.label })
        assertEquals(listOf(50.0, 0.0, 0.0, 250.0, 400.0, 0.0, 0.0), radar.axes.map { it.value })
        close(700.0, radar.total)
        close(400.0, radar.maxValue)
        assertEquals(4, radar.txnCount)
        assertTrue(radar.hasData)

        val refundOnly = buildHeadChart(
            HeadChartType.RADAR, ChartPeriod.ONE_M, "Food",
            listOf(expense(100.0, today, refund = true)), today, heads(), zone = zone
        ) as RadarChartData
        close(-100.0, refundOnly.total)
        close(0.0, refundOnly.maxValue)
        assertFalse(refundOnly.hasData)

        val empty = buildHeadChart(
            HeadChartType.RING, ChartPeriod.ONE_M, "Food", emptyList(), today, heads(), zone = zone
        ) as ShareChartData
        assertFalse(empty.hasData)
    }

    // ---------- Insights charts ----------

    @Test
    fun insightChartsUseVisibleNetSpendAndTheChosenRange() {
        val from = today.minusDays(6)
        val to = today.plusDays(1)
        val rows = listOf(
            expense(500.0, today, head = "Food", merchant = "Swiggy"),
            expense(100.0, today, head = "Food", merchant = "Swiggy", refund = true),
            expense(300.0, today.minusDays(1), head = "Travel", merchant = "Uber"),
            expense(50.0, today.minusDays(1), head = "Travel", merchant = ""),
            expense(999.0, today, head = "Food", excluded = true),
            expense(5_000.0, today, head = "Salary", type = "INCOME"),
            expense(200.0, today.minusDays(10), head = "Food", merchant = "Old")
        )
        assertEquals(from to to, insightChartRange(rows, ms(from), ms(to), zone))

        val columns = buildInsightChart(HeadChartType.COLUMNS, rows, from, to, zone) as ColumnChartData
        assertEquals(7, columns.points.size)
        assertEquals(4, columns.txnCount)
        close(750.0, columns.total)
        close(400.0, columns.maxValue)
        close(0.0, columns.minValue)

        val pace = buildInsightChart(HeadChartType.PACE, rows, from, to, zone) as PaceChartData
        assertEquals(7, pace.elapsedDays)
        close(750.0, pace.total)
        close(750.0 / 7.0, pace.dailyAverage)
        close(750.0, pace.points.last().value)
        assertEquals("25 Dec", pace.points.last().label)

        val merchants = buildInsightChart(HeadChartType.MERCHANTS, rows, from, to, zone) as MerchantChartData
        assertEquals(listOf("Swiggy", "Uber", "No merchant"), merchants.points.map { it.label })
        assertEquals(listOf(400.0, 300.0, 50.0), merchants.points.map { it.value })
        close(750.0, merchants.total)

        val calendar = buildInsightChart(HeadChartType.CALENDAR, rows, from, to, zone) as CalendarChartData
        assertEquals(7, calendar.days.size)
        assertEquals(2, calendar.activeDays)
        close(750.0, calendar.total)
        assertEquals(from, calendar.fromDate)
        assertEquals(to, calendar.toDateExclusive)

        val spread = buildInsightChart(HeadChartType.SPREAD, rows, from, to, zone) as SpreadChartData
        assertEquals(3, spread.entryCount)
        close(850.0, spread.total)

        val pie = buildInsightChart(HeadChartType.PIE, rows, from, to, zone) as ShareChartData
        assertFalse(pie.ring)
        assertEquals(listOf("Food", "Travel"), pie.slices.map { it.label })
        assertEquals(listOf(400.0, 350.0), pie.slices.map { it.value })
        close(750.0, pie.total)

        val ring = buildInsightChart(HeadChartType.RING, rows, from, to, zone) as ShareChartData
        assertTrue(ring.ring)
        assertEquals(listOf("Swiggy", "Uber", "No merchant"), ring.slices.map { it.label })
        assertEquals(listOf(400.0, 300.0, 50.0), ring.slices.map { it.value })
        close(750.0, ring.total)

        val radar = buildInsightChart(HeadChartType.RADAR, rows, from, to, zone) as RadarChartData
        assertEquals(listOf(0.0, 0.0, 0.0, 350.0, 400.0, 0.0, 0.0), radar.axes.map { it.value })
        close(750.0, radar.total)
        assertEquals(4, radar.txnCount)

        assertNull(buildInsightChart(HeadChartType.BUDGET, rows, from, to, zone))
    }

    @Test
    fun insightChartRangeHandlesAllTimeEmptyAndEmptyCharts() {
        val from = today.minusDays(6)
        val to = today.plusDays(1)
        val rows = listOf(
            expense(50.0, today.minusDays(10), head = "Food"),
            expense(100.0, today, head = "Food"),
            expense(500.0, today.plusDays(3), head = "Food")
        )
        // All time starts on the first visible spend day before the end bound.
        assertEquals(today.minusDays(10) to to, insightChartRange(rows, 0L, ms(to), zone))
        // No spend yet falls back to a 30-day window ending at the range end.
        assertEquals(to.minusDays(30) to to, insightChartRange(emptyList(), 0L, ms(to), zone))
        // A reversed or empty range becomes a single day, never a crash.
        assertEquals(today.minusDays(1) to today, insightChartRange(rows, ms(today), ms(today), zone))

        INSIGHT_CHART_TYPES.forEach { type ->
            val data = buildInsightChart(type, emptyList(), from, to, zone)
            assertNotNull(data)
            assertFalse(data!!.hasData, "$type should be empty without entries")
        }
        assertNull(buildInsightChart(HeadChartType.BUDGET, emptyList(), from, to, zone))
    }

    // ---------- Insights chart storage and prefs ----------

    @Test
    fun insightChartStorageSeedsDefaultsAndFiltersUnsupportedKinds() {
        val defaults = defaultInsightCharts()
        assertEquals(defaults, decodeInsightCharts(encodeInsightCharts(defaults)))
        assertEquals(
            listOf(HeadChart("keep", HeadChartType.PIE, ChartPeriod.ONE_M)),
            decodeInsightCharts(
                JSONArray()
                    .put(JSONObject().put("id", "keep").put("type", "PIE").put("period", "1M"))
                    .put(JSONObject().put("id", "keep").put("type", "RING").put("period", "1M"))
                    .put(JSONObject().put("id", "budget").put("type", "BUDGET").put("period", "1M"))
                    .put(JSONObject().put("id", "unknown").put("type", "SANKEY").put("period", "1M"))
                    .put(JSONObject().put("id", "bad id").put("type", "RADAR").put("period", "1M"))
                    .put(JSONObject().put("id", "badp").put("type", "RADAR").put("period", "2W"))
                    .toString()
            )
        )
        assertTrue(decodeInsightCharts(null).isEmpty())

        val thirteen = (0 until 13).map { HeadChart("i$it", HeadChartType.PIE, ChartPeriod.ONE_M) }
        assertEquals(12, decodeInsightCharts(encodeInsightCharts(thirteen)).size)
    }

    @Test
    fun prefsInsightChartsSeedOnceMoveRemoveRestoreAndKeepExplicitEmpty() {
        val fake = FakeSharedPreferences()
        val prefs = AppPrefs(fake)
        val seeded = defaultInsightCharts()
        assertEquals(seeded, prefs.insightCharts.value)
        assertTrue(prefs.addInsightChart(HeadChartType.PIE))
        assertTrue(prefs.addInsightChart(HeadChartType.PIE))
        assertTrue(prefs.insightCharts.value.count { it.type == HeadChartType.PIE } >= 3)
        assertFalse(prefs.addInsightChart(HeadChartType.BUDGET))

        val firstId = prefs.insightCharts.value.first().id
        assertTrue(prefs.moveInsightChart(firstId, 1))
        assertEquals(firstId, prefs.insightCharts.value[1].id)
        assertTrue(prefs.moveInsightChart(firstId, -5))
        assertEquals(firstId, prefs.insightCharts.value.first().id)
        assertFalse(prefs.moveInsightChart(firstId, -1))

        val index = 2
        val removed = prefs.removeInsightChart(prefs.insightCharts.value[index].id)
        assertNotNull(removed)
        val afterRemove = prefs.insightCharts.value
        assertTrue(prefs.restoreInsightChart(index, removed!!))
        assertEquals(firstId, prefs.insightCharts.value.first().id)
        assertEquals(afterRemove.size + 1, prefs.insightCharts.value.size)
        assertFalse(prefs.restoreInsightChart(index, removed))
        assertEquals(prefs.insightCharts.value, AppPrefs(fake).insightCharts.value)

        while (prefs.insightCharts.value.size < MAX_HEAD_CHARTS) {
            assertTrue(prefs.addInsightChart(HeadChartType.RADAR, ChartPeriod.THREE_M))
        }
        assertFalse(prefs.addInsightChart(HeadChartType.COLUMNS))

        prefs.insightCharts.value.toList().forEach { prefs.removeInsightChart(it.id) }
        assertTrue(prefs.insightCharts.value.isEmpty())
        assertEquals("[]", fake.getString("insightcharts", null))
        assertTrue(AppPrefs(fake).insightCharts.value.isEmpty())
    }

    @Test
    fun backupInsightChartsRoundTripValidateAndRestore() {
        val original = listOf(
            HeadChart("i1", HeadChartType.PIE, ChartPeriod.ONE_M),
            HeadChart("i2", HeadChartType.RING, ChartPeriod.THREE_M),
            HeadChart("i3", HeadChartType.RADAR, ChartPeriod.ONE_Y)
        )
        val array = insightChartsBackupArray(original)
        assertEquals(3, array.length())
        assertEquals(original, parseBackupInsightCharts(array))
        // Unsupported per-head kinds never leak into the Insights backup array.
        assertEquals(
            original,
            parseBackupInsightCharts(insightChartsBackupArray(original + HeadChart("b1", HeadChartType.BUDGET, ChartPeriod.ONE_M)))
        )

        val parsed = BackupManager.parse(backupBase().put("insightCharts", array).toString(), null)
        assertEquals(original, parsed.insightCharts)
        assertTrue(BackupManager.parse(backupBase().toString(), null).insightCharts.isEmpty())

        fun entry(id: String, type: String, period: String = "1M") =
            JSONObject().put("id", id).put("type", type).put("period", period)
        assertFailsWith<IllegalArgumentException> {
            parseBackupInsightCharts(JSONArray().put(entry("x", "BUDGET")))
        }
        assertFailsWith<IllegalArgumentException> {
            parseBackupInsightCharts(JSONArray().put(entry("x", "SANKEY")))
        }
        assertFailsWith<IllegalArgumentException> {
            parseBackupInsightCharts(JSONArray().put(entry("bad id", "PIE")))
        }
        assertFailsWith<IllegalArgumentException> {
            parseBackupInsightCharts(JSONArray().put(entry("x", "PIE", "2W")))
        }
        assertFailsWith<IllegalArgumentException> {
            parseBackupInsightCharts(JSONArray().put(entry("dup", "PIE")).put(entry("dup", "RING")))
        }
        assertFailsWith<IllegalArgumentException> {
            val thirteen = JSONArray()
            (0 until 13).forEach { thirteen.put(entry("i$it", "PIE")) }
            parseBackupInsightCharts(thirteen)
        }
        // The full parser rejects the same invalid board entries.
        assertFailsWith<IllegalArgumentException> {
            BackupManager.parse(
                backupBase().put("insightCharts", JSONArray().put(entry("x", "BUDGET"))).toString(), null
            )
        }

        val fake = FakeSharedPreferences()
        val prefs = AppPrefs(fake)
        assertTrue(prefs.insightCharts.value.isNotEmpty())
        prefs.reconcileAfterRestore(
            monthlyOnly = emptySet(), accountIds = emptySet(), txnIds = emptySet(), insightKeys = emptySet(),
            charts = emptyMap(), insightCharts = original
        )
        assertEquals(original, prefs.insightCharts.value)
        assertEquals(original, AppPrefs(fake).insightCharts.value)
        prefs.reconcileAfterRestore(
            monthlyOnly = emptySet(), accountIds = emptySet(), txnIds = emptySet(), insightKeys = emptySet(),
            charts = emptyMap(), insightCharts = emptyList()
        )
        assertTrue(prefs.insightCharts.value.isEmpty())
        assertTrue(AppPrefs(fake).insightCharts.value.isEmpty())
    }
}
