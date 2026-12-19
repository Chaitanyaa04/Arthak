package com.arthak.app

import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InsightsFormatTest {
    private val zone = ZoneId.of("Asia/Kolkata")

    private fun ms(d: LocalDate): Long = d.atStartOfDay(zone).toInstant().toEpochMilli()

    // ---- range subtitle ----

    @Test
    fun sameMonthKeepsOneMonthNameAndAFourDigitYear() {
        assertEquals(
            "7 - 13 Dec 2026 · 42 transactions",
            rangeSubtitle(ms(LocalDate.of(2026, 12, 7)), ms(LocalDate.of(2026, 12, 14)), 42, zone)
        )
    }

    @Test
    fun crossMonthRepeatsTheMonthName() {
        assertEquals(
            "28 Nov - 4 Dec 2026 · 42 transactions",
            rangeSubtitle(ms(LocalDate.of(2026, 11, 28)), ms(LocalDate.of(2026, 12, 5)), 42, zone)
        )
    }

    @Test
    fun crossYearShowsBothYearsInFull() {
        assertEquals(
            "28 Dec 2026 - 3 Jan 2027 · 42 transactions",
            rangeSubtitle(ms(LocalDate.of(2026, 12, 28)), ms(LocalDate.of(2027, 1, 4)), 42, zone)
        )
    }

    @Test
    fun singleDayShowsOneDateAndASingularCount() {
        assertEquals(
            "13 Dec 2026 · 1 transaction",
            rangeSubtitle(ms(LocalDate.of(2026, 12, 13)), ms(LocalDate.of(2026, 12, 14)), 1, zone)
        )
    }

    @Test
    fun countIsSingularOnlyAtOne() {
        val from = ms(LocalDate.of(2026, 12, 7))
        val to = ms(LocalDate.of(2026, 12, 14))
        assertTrue(rangeSubtitle(from, to, 0, zone).endsWith("0 transactions"))
        assertTrue(rangeSubtitle(from, to, 2, zone).endsWith("2 transactions"))
    }

    @Test
    fun allTimeHasNoRange() {
        assertEquals(
            "Everything you have recorded · 3 transactions",
            rangeSubtitle(0L, ms(LocalDate.of(2026, 12, 17)), 3, zone)
        )
    }

    // ---- period name ----

    @Test
    fun periodNameRecognisesStandardRanges() {
        val now = LocalDate.of(2026, 12, 16)
        assertEquals("Today", periodName(ms(now), ms(now.plusDays(1)), now, zone))
        assertEquals(
            "This month",
            periodName(ms(now.withDayOfMonth(1)), ms(now.plusMonths(1).withDayOfMonth(1)), now, zone)
        )
        assertEquals(
            "Last 30 days",
            periodName(ms(now.minusDays(29)), ms(now.plusDays(1)), now, zone)
        )
        assertEquals("All time", periodName(0L, ms(now.plusDays(1)), now, zone))
    }

    // ---- row subtitle ----

    private fun row(grouped: Boolean, category: String = "Food") =
        rowSubtitleText(
            dateMs = ms(LocalDate.of(2026, 12, 13)),
            type = "EXPENSE",
            category = category,
            accountName = "HDFC",
            excludeFromBudget = false,
            grouped = grouped,
            now = LocalDate.of(2026, 12, 16),
            zone = zone
        )

    @Test
    fun groupedRowsDropTheDateBecauseTheDayCardCarriesIt() {
        assertEquals("Food · HDFC", row(grouped = true))
    }

    @Test
    fun ungroupedRowsKeepTheDate() {
        assertEquals("13 Dec · Sun · Food · HDFC", row(grouped = false))
    }

    @Test
    fun untitledRowsStillShowHeadThenAccount() {
        assertEquals("Food · HDFC", row(grouped = true, category = "Food"))
    }

    @Test
    fun adjustmentNoteIsKept() {
        val text = rowSubtitleText(
            dateMs = ms(LocalDate.of(2026, 12, 13)),
            type = "EXPENSE",
            category = "Adjustment",
            accountName = "HDFC",
            excludeFromBudget = true,
            grouped = true,
            now = LocalDate.of(2026, 12, 16),
            zone = zone
        )
        assertEquals("HDFC · Adjustment", text)
    }

    // ---- net pill ----

    @Test
    fun netToneFollowsTheSign() {
        assertEquals(NetTone.NEGATIVE, netTone(-0.01))
        assertEquals(NetTone.ZERO, netTone(0.0))
        assertEquals(NetTone.POSITIVE, netTone(0.01))
    }

    // ---- row shapes ----

    @Test
    fun rowSlotCoversSingleFirstMiddleLast() {
        assertEquals(RowSlot.SINGLE, rowSlot(0, 1))
        assertEquals(RowSlot.FIRST, rowSlot(0, 3))
        assertEquals(RowSlot.MIDDLE, rowSlot(1, 3))
        assertEquals(RowSlot.LAST, rowSlot(2, 3))
    }

    @Test
    fun oneRowDayEndsInLastSoTheCardIsFullyRounded() {
        assertEquals(RowSlot.LAST, dayRowSlot(0, 1))
        assertEquals(RowSlot.MIDDLE, dayRowSlot(0, 3))
        assertEquals(RowSlot.LAST, dayRowSlot(2, 3))
    }

    // ---- themes ----

    @Test
    fun oledDayCardIsTransparentWithAHairlineBorder() {
        assertTrue(OledColors.dayCardFill.alpha < 0.001f)
        assertTrue(OledColors.dayCardBorder.alpha in 0.10f..0.20f)
    }

    @Test
    fun softDarkDayCardUsesRaisedFillAndNoBorder() {
        assertEquals(SoftDarkColors.raised, SoftDarkColors.dayCardFill)
        assertTrue(SoftDarkColors.dayCardBorder.alpha < 0.001f)
    }

    @Test
    fun paperDayCardUsesSurfaceFillAndNoBorder() {
        assertEquals(PaperColors.surface, PaperColors.dayCardFill)
        assertTrue(PaperColors.dayCardBorder.alpha < 0.001f)
    }

    // ---- swipe to hide ----

    @Test
    fun swipeBelowThresholdDoesNotHide() {
        assertTrue(!hideThresholdCrossed(0.49f))
        assertTrue(!hideThresholdCrossed(0f))
    }

    @Test
    fun swipeAtOrPastThresholdHidesExactlyOnce() {
        assertTrue(hideThresholdCrossed(0.5f))
        assertTrue(hideThresholdCrossed(0.8f))
        // The composable latches on this edge, so crossing state is a single boolean per drag.
        assertTrue(hideThresholdCrossed(0.6f) && !hideThresholdCrossed(0.4f))
    }

    @Test
    fun swipeLabelNamesTheActionItWouldRun() {
        assertEquals("Hide", swipeActionLabel(hidden = false))
        assertEquals("Unhide", swipeActionLabel(hidden = true))
    }

    // ---- cash-flow relative labels ----

    @Test
    fun weekdaySuffixIsNotTreatedAsARelativeLabel() {
        // "20 Nov · Wed" has a separator, but the weekday must stay as bright as the date.
        assertEquals(-1, relativeLabelDot("20 Nov · Wed"))
    }

    @Test
    fun relativeSuffixAloneIsFadedAfterTheDateAndWeekday() {
        val label = "20 Nov · Wed · Today"
        assertEquals(label.length - " · Today".length, relativeLabelDot(label))
        val yesterday = "19 Nov · Thu · Yesterday"
        assertEquals(yesterday.length - " · Yesterday".length, relativeLabelDot(yesterday))
    }

    @Test
    fun weekAndMonthRelativeSuffixesAreDetected() {
        val week = "14 Nov - 20 Nov · This week"
        assertEquals(week.length - " · This week".length, relativeLabelDot(week))
        val month = "November 2026 · Last month"
        assertEquals(month.length - " · Last month".length, relativeLabelDot(month))
        assertEquals(-1, relativeLabelDot("November 2026"))
    }

    // ---- trend cumulative balance ----

    @Test
    fun trendSeriesWalksOldestToNewestWithoutDoubleCountingTheWindow() {
        val zone = ZoneId.systemDefault()
        val now = LocalDate.of(2026, 12, 18)
        fun at(d: LocalDate, amount: Double, id: Long) =
            Txn(id = id, type = "INCOME", amount = amount, date = d.atStartOfDay(zone).toInstant().toEpochMilli(), accountId = 1)
        val rows = listOf(
            at(now.minusDays(15), 100.0, 1), // before the 15-day window
            at(now.minusDays(14), 10.0, 2),
            at(now.minusDays(7), 20.0, 3),
            at(now, 5.0, 4)
        )
        val series = trendSeries(rows, 15, now)
        assertEquals(listOf("4 Dec", "11 Dec", "18 Dec"), series.map { it.first })
        assertEquals(listOf(10.0, 30.0, 35.0), series.map { it.second })
    }

    // ---- balance trend over the selected period ----

    @Test
    fun balanceTrendStartsFromOpeningAndPriorActivity() {
        val now = LocalDate.of(2026, 12, 18)
        val from = now.minusDays(14)
        val to = now.plusDays(1)
        fun at(d: LocalDate, amount: Double, id: Long) =
            Txn(id = id, type = "INCOME", amount = amount, date = ms(d), accountId = 1)
        val rows = listOf(
            at(from.minusDays(3), 100.0, 1),
            at(from, 10.0, 2),
            at(now.minusDays(7), 20.0, 3),
            at(now, 5.0, 4)
        )
        val series = balanceTrendSeries(rows, 1000.0, ms(from), ms(to), now, zone)
        assertEquals(listOf("4 Dec", "11 Dec", "18 Dec"), series.map { it.first })
        assertEquals(listOf(1110.0, 1130.0, 1135.0), series.map { it.second })
    }

    @Test
    fun balanceTrendStillDrawsAPastCustomPeriod() {
        val from = LocalDate.of(2026, 1, 1)
        val to = from.plusDays(10)
        val spend = Txn(id = 1, type = "EXPENSE", amount = 50.0, date = ms(LocalDate.of(2026, 1, 3)), accountId = 1)
        val series = balanceTrendSeries(listOf(spend), 200.0, ms(from), ms(to), LocalDate.of(2026, 12, 18), zone)
        assertTrue(series.size > 1)
        assertEquals(150.0, series.last().second)
    }

    @Test
    fun balanceTrendAllTimeUsesTheFirstEntryAndTransfersNetOut() {
        val rows = listOf(
            Txn(id = 1, type = "INCOME", amount = 500.0, date = ms(LocalDate.of(2026, 2, 1)), accountId = 1),
            Txn(id = 2, type = "TRANSFER", amount = 200.0, date = ms(LocalDate.of(2026, 2, 2)), accountId = 1, toAccountId = 2),
            Txn(id = 3, type = "EXPENSE", amount = 30.0, date = ms(LocalDate.of(2026, 2, 3)), accountId = 2)
        )
        val series = balanceTrendSeries(rows, 1000.0, 0L, ms(LocalDate.of(2026, 2, 10)), LocalDate.of(2026, 12, 18), zone)
        assertEquals(listOf("2 Feb", "9 Feb"), series.map { it.first })
        assertEquals(listOf(1500.0, 1470.0), series.map { it.second })
    }

    // ---- totals ----

    private fun txn(type: String, amount: Double) =
        Txn(id = 1, type = type, amount = amount, date = ms(LocalDate.of(2026, 12, 13)), accountId = 1)

    @Test
    fun dayNetIsMoneyInMinusMoneyOut() {
        val rows = listOf(txn("INCOME", 500.0), txn("EXPENSE", 200.0), txn("EXPENSE", 50.0))
        assertEquals(250.0, dayNet(rows), 0.001)
    }

    @Test
    fun hidingARowLowersTheDayNetAndUnhidingRestoresIt() {
        val rows = listOf(
            txn("INCOME", 500.0),
            txn("EXPENSE", 200.0).copy(id = 2),
            txn("EXPENSE", 50.0).copy(id = 3)
        )
        val visible = rows.filterNot { it.id == 3L }
        assertEquals(300.0, dayNet(visible), 0.001)
        assertEquals(250.0, dayNet(rows), 0.001)
    }
}
