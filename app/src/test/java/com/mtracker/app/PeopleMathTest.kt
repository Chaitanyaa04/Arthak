package com.mtracker.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class PeopleMathTest {
    @Test
    fun personNamesStayWithinBackupLimits() {
        assertEquals("Asha", PeopleMath.name("  Asha  "))
        assertEquals(100, PeopleMath.name("x".repeat(140)).length)
        assertTrue(PeopleMath.name("   ").isEmpty())
    }

    @Test
    fun balancesIgnoreYouAndSumBothDirections() {
        val txns = listOf(
            Txn(type = "EXPENSE", amount = 100.0, date = 0L, accountId = 1, personId = 0, owed = 40.0),
            Txn(type = "EXPENSE", amount = 100.0, date = 0L, accountId = 1, personId = 2, owed = 60.0),
            Txn(type = "PERSON_IN", amount = 20.0, date = 0L, accountId = 1, personId = 2, owed = -20.0),
            Txn(type = "PERSON_OUT", amount = 10.0, date = 0L, accountId = 1, personId = 3, owed = 10.0)
        )
        val b = PeopleMath.balances(txns)
        assertEquals(2, b.size)
        assertEquals(40.0, b[2])
        assertEquals(10.0, b[3])
    }

    @Test
    fun accountArchivalKeepsSettlementRows() {
        val ordinary = Txn(type = "EXPENSE", amount = 100.0, date = 0L, accountId = 1)
        val out = Txn(type = "PERSON_OUT", amount = 50.0, date = 0L, accountId = 1)
        val inside = Txn(type = "PERSON_IN", amount = 50.0, date = 0L, accountId = 1)
        val adj = Txn(type = "PERSON_ADJ", amount = 50.0, date = 0L, accountId = 0)
        assertTrue(!PeopleMath.isSettlement(ordinary))
        assertTrue(PeopleMath.isSettlement(out) && PeopleMath.isSettlement(inside) && PeopleMath.isSettlement(adj))
    }

    @Test
    fun detachedSplitStillCountsOnlyYourShare() {
        val t = Txn(type = "EXPENSE", amount = 100.0, date = 0L, accountId = 1, personId = 0, owed = 60.0)
        assertEquals(40.0, t.myAmount)
        assertEquals(-100.0, t.accountDelta())
    }

    @Test
    fun settlementRowsMoveMoneyAndUpdateTheBalance() {
        val lent = Txn(type = "PERSON_OUT", amount = 50.0, date = 0L, accountId = 1, personId = 2, owed = 50.0)
        val repaid = Txn(type = "PERSON_IN", amount = 50.0, date = 0L, accountId = 1, personId = 2, owed = -50.0)
        assertEquals(-50.0, lent.accountDelta())
        assertEquals(50.0, repaid.accountDelta())
        assertEquals(0.0, PeopleMath.balances(listOf(lent, repaid))[2]!!)
    }

    @Test
    fun oneConsolidatedRowKeepsYourShareAndEveryDebt() {
        val bill = Txn(
            type = "EXPENSE", amount = 100.0, date = 0L, accountId = 1,
            items = attachSplit("", SplitInfo(7, mapOf(2L to 30.0, 3L to 20.0), oneRow = true))
        )
        assertEquals(50.0, bill.myAmount)
        assertEquals(-100.0, bill.accountDelta())
        val b = PeopleMath.balances(listOf(bill))
        assertEquals(30.0, b[2])
        assertEquals(20.0, b[3])
        assertEquals(2, b.size)
    }

    @Test
    fun noteOnlyRowCreatesNoDebts() {
        val bill = Txn(
            type = "EXPENSE", amount = 100.0, date = 0L, accountId = 1,
            items = attachSplit("", SplitInfo(8, mapOf(2L to 0.0), noteOnly = true, oneRow = true))
        )
        assertEquals(100.0, bill.myAmount)
        assertTrue(PeopleMath.balances(listOf(bill)).isEmpty())
        assertTrue(parseSplit(bill.items)!!.noteOnly)
    }

    @Test
    fun oldPersonRowIsNotCountedTwiceFromMetadata() {
        val old = Txn(
            type = "EXPENSE", amount = 30.0, date = 0L, accountId = 1, personId = 2, owed = 30.0,
            items = attachSplit("", SplitInfo(9, mapOf(2L to 30.0)))
        )
        assertEquals(30.0, PeopleMath.balances(listOf(old))[2])
    }

    @Test
    fun oldYouRowKeepsItsOwnAmountDespiteShareMetadata() {
        val oldYou = Txn(
            type = "EXPENSE", amount = 40.0, date = 0L, accountId = 1,
            items = attachSplit("", SplitInfo(10, mapOf(2L to 60.0)))
        )
        assertEquals(40.0, oldYou.myAmount)
        assertTrue(PeopleMath.balances(listOf(oldYou)).isEmpty())
    }

    @Test
    fun newFlagsSurviveTheItemsJsonRoundTrip() {
        val one = parseSplit(
            attachSplit("", SplitInfo(11, mapOf(2L to 10.0), noteOnly = true, oneRow = true, supersedes = 9L))
        )!!
        assertTrue(one.oneRow && one.noteOnly)
        assertEquals(9L, one.supersedes)
        val old = parseSplit(attachSplit("", SplitInfo(12, mapOf(2L to 10.0))))!!
        assertFalse(old.oneRow)
        assertFalse(old.noteOnly)
        assertEquals(0L, old.supersedes)
    }

    @Test
    fun repaymentSplitFollowsOpenDuesAndKeepsTheReceiptTotal() {
        val alloc = PeopleMath.repaymentSplit(150.0, mapOf(1L to 100.0, 2L to 100.0))
        assertEquals(75.0, alloc.getValue(1L))
        assertEquals(75.0, alloc.getValue(2L))
        assertEquals(150.0, alloc.values.sum(), 0.001)
    }

    @Test
    fun repaymentSplitGivesTheRestToTheLastPersonWhenDuesDoNotDivide() {
        val alloc = PeopleMath.repaymentSplit(100.0, mapOf(1L to 1.0, 2L to 1.0, 3L to 1.0))
        assertEquals(100.0, alloc.values.sum(), 0.001)
        assertEquals(3, alloc.size)
    }

    @Test
    fun repaymentSplitSpreadsEvenlyWhenNothingIsOwed() {
        val alloc = PeopleMath.repaymentSplit(100.0, mapOf(1L to 0.0, 2L to 0.0))
        assertEquals(50.0, alloc.getValue(1L))
        assertEquals(50.0, alloc.getValue(2L))
        assertEquals(100.0, alloc.values.sum(), 0.001)
    }

    @Test
    fun repaymentSplitIgnoresEmptyReceiptsAndPeople() {
        assertTrue(PeopleMath.repaymentSplit(0.0, mapOf(1L to 10.0)).isEmpty())
        assertTrue(PeopleMath.repaymentSplit(50.0, emptyMap()).isEmpty())
    }

    @Test
    fun repaymentPlanSeparatesDuesFromPeopleYouOwe() {
        val plan = PeopleMath.repaymentPlan(
            listOf(1L, 2L, 3L), mapOf(1L to 250.0, 2L to -80.0, 3L to 0.0)
        )
        assertEquals(mapOf(1L to 250.0), plan.dues)
        assertEquals(listOf(2L), plan.youOwe)
        assertEquals(listOf(3L), plan.noDues)
        assertEquals(250.0, plan.duesTotal)
        assertFalse(plan.blocked)
    }

    @Test
    fun repaymentIsBlockedWhenYouOnlyOweThem() {
        val plan = PeopleMath.repaymentPlan(listOf(2L, 3L), mapOf(2L to -80.0, 3L to 0.0))
        assertTrue(plan.dues.isEmpty())
        assertEquals(listOf(2L), plan.youOwe)
        assertTrue(plan.blocked)
    }

    @Test
    fun repaymentPlanAllowsCreditOnlyWhenNobodyIsOwedEitherWay() {
        val plan = PeopleMath.repaymentPlan(listOf(4L), mapOf(4L to 0.0))
        assertTrue(plan.dues.isEmpty())
        assertTrue(plan.youOwe.isEmpty())
        assertFalse(plan.blocked)
    }

    @Test
    fun repaymentOfMixedGroupNeverCreditsThePersonYouOwe() {
        val plan = PeopleMath.repaymentPlan(listOf(1L, 2L), mapOf(1L to 100.0, 2L to -300.0))
        val alloc = PeopleMath.repaymentSplit(100.0, plan.dues)
        assertEquals(100.0, alloc.getValue(1L))
        assertFalse(2L in alloc)
    }
}
