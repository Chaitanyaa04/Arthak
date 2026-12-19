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

    // ---- shared card format ----

    private val names = mapOf(1L to "HDFC", 2L to "SBI")
    private val people = mapOf(7L to "Rohan")
    private val fixedNow = LocalDate.of(2026, 12, 16)

    private fun row(
        grouped: Boolean,
        category: String = "Food",
        accountId: Long = 1L,
        note: String = "Lunch",
        merchant: String = "",
        excludeFromBudget: Boolean = false
    ) = txnCardSubtitle(
        t = Txn(
            id = 1, type = "EXPENSE", amount = 100.0, note = note, merchant = merchant,
            date = ms(LocalDate.of(2026, 12, 13)), category = category, accountId = accountId,
            excludeFromBudget = excludeFromBudget
        ),
        names = names,
        people = people,
        includeDate = !grouped,
        now = fixedNow,
        zone = zone
    )

    @Test
    fun groupedRowsDropTheDateBecauseTheDayCardCarriesIt() {
        assertEquals("Food · HDFC", row(grouped = true))
    }

    @Test
    fun ungroupedRowsPutTheDateLast() {
        assertEquals("Food · HDFC · 13 Dec · Sun", row(grouped = false))
    }

    @Test
    fun titlePriorityIsNoteThenMerchantThenHead() {
        val base = Txn(id = 1, type = "EXPENSE", amount = 10.0, date = ms(fixedNow), category = "Food", accountId = 1)
        assertEquals("Tea", txnTitle(base.copy(note = "Tea", merchant = "Cafe"), names, people))
        assertEquals("Cafe", txnTitle(base.copy(merchant = "Cafe"), names, people))
        assertEquals("Food", txnTitle(base, names, people))
    }

    @Test
    fun subtitleDropsSegmentsAlreadyInTheTitleAndKeepsOrder() {
        val t = Txn(
            id = 1, type = "EXPENSE", amount = 250.0, note = "Cafe", merchant = "Cafe",
            date = ms(LocalDate.of(2026, 12, 13)), category = "Food", accountId = 1,
            routeFrom = "Home", routeTo = "Office", tripId = 3,
            items = """{"i":[["Tea",100.0],["Cake",150.0]],"a":[]}""",
            tag = "work", isRefund = true, excludeFromBudget = true
        )
        assertEquals(
            "Food · HDFC · Home → Office · event: Goa · 2 items · #work · Refund · excluded",
            txnCardSubtitle(t, names, people, tripNames = mapOf(3L to "Goa"), now = fixedNow, zone = zone)
        )
    }

    @Test
    fun transferAndPeopleKeepTheirSpecialTitles() {
        val transfer = Txn(
            id = 1, type = "TRANSFER", amount = 500.0, note = "Monthly move",
            date = ms(LocalDate.of(2026, 12, 13)), accountId = 1, toAccountId = 2
        )
        assertEquals("HDFC → SBI", txnTitle(transfer, names, people))
        assertEquals("Monthly move", txnCardSubtitle(transfer, names, people, now = fixedNow, zone = zone))

        val lent = Txn(
            id = 2, type = "PERSON_OUT", amount = 250.0, note = "Movie tickets",
            date = ms(LocalDate.of(2026, 12, 13)), category = "People", accountId = 1, personId = 7, owed = 250.0
        )
        assertEquals("Lent to Rohan", txnTitle(lent, names, people))
        assertEquals("HDFC · Movie tickets", txnCardSubtitle(lent, names, people, now = fixedNow, zone = zone))
    }

    @Test
    fun personHistoryKeepsShareAndNotes() {
        val split = attachSplit("", SplitInfo(groupId = 5, shares = mapOf(7L to 200.0), oneRow = true))
        val t = Txn(
            id = 1, type = "EXPENSE", amount = 600.0, note = "Dinner", date = ms(LocalDate.of(2026, 12, 13)),
            category = "Food", accountId = 1, items = split
        )
        assertEquals(200.0, personShareFor(t, 7L), 0.001)
        assertEquals(
            "Food · HDFC · bill ${inr(600.0)} · share ${inr(200.0)}",
            txnCardSubtitle(t, names, people, personId = 7L, now = fixedNow, zone = zone)
        )
    }

    @Test
    fun adjustmentIsNotRepeatedWhenItIsAlreadyTheTitle() {
        val text = txnCardSubtitle(
            t = Txn(
                id = 1, type = "EXPENSE", amount = 10.0, date = ms(LocalDate.of(2026, 12, 13)),
                category = "Adjustment", accountId = 1, excludeFromBudget = true
            ),
            names = names, people = people, now = fixedNow, zone = zone
        )
        assertEquals("HDFC", text)
    }

    @Test
    fun dayLabelsShareOneDateFormatAcrossTheApp() {
        val now = LocalDate.of(2026, 12, 18)
        assertEquals("18 Dec · Fri · Today", shortDayWithWeekday(ms(now), now, zone))
        assertEquals("17 Dec · Thu · Yesterday", shortDayWithWeekday(ms(now.minusDays(1)), now, zone))
        assertEquals("16 Dec · Wed", shortDayWithWeekday(ms(now.minusDays(2)), now, zone))
        val today = LocalDate.now()
        assertEquals(shortDayWithWeekday(ms(today), today, zone), dayHeading(ms(today), today, zone))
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
