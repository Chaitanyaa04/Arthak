package com.mtracker.app

import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CardCycleMathTest {
    private val zone: ZoneId = ZoneId.of("UTC")
    private val card = Account(1, "Card", "CARD", -1_000.0)
    private val bank = Account(2, "Bank", "BANK", 50_000.0)

    private fun day(y: Int, m: Int, d: Int): Long =
        LocalDate.of(y, m, d).atStartOfDay(zone).toInstant().toEpochMilli()

    private fun day(y: Int, m: Int, d: Int, hour: Int, minute: Int): Long =
        LocalDate.of(y, m, d).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun date(y: Int, m: Int, d: Int): LocalDate = LocalDate.of(y, m, d)

    private fun setting(
        effective: Long = day(2025, 1, 1), statementDay: Int = 25,
        dueRule: String = CardCycleMath.DAYS_AFTER, dueValue: Int = 20,
        notify: Boolean = false, notifyDays: Int = 3
    ) = CardCycleSetting(1, effective, statementDay, dueRule, dueValue, notify, notifyDays)

    private fun expense(amount: Double, at: Long, id: Long = 0) =
        Txn(id = id, type = "EXPENSE", amount = amount, date = at, accountId = 1)

    private fun refund(amount: Double, at: Long) =
        Txn(type = "INCOME", amount = amount, date = at, accountId = 1)

    private fun payment(amount: Double, at: Long, id: Long = 0, from: Long = 2) =
        Txn(id = id, type = "TRANSFER", amount = amount, date = at, accountId = from, toAccountId = 1)

    private fun bill(
        txns: List<Txn>, settings: List<CardCycleSetting> = listOf(setting()),
        metas: List<StatementMeta> = emptyList(), today: LocalDate = date(2025, 12, 20),
        account: Account = card
    ) = CardCycleMath.calculate(account, txns, settings, metas, today, zone)

    @Test
    fun outstandingMatchesLedgerAndStatementRemainders() {
        val txns = listOf(
            expense(2_000.0, day(2025, 10, 10)),
            refund(500.0, day(2025, 10, 20)),
            expense(1_000.0, day(2025, 10, 26)),
            payment(1_500.0, day(2025, 11, 5)),
            expense(500.0, day(2025, 11, 10))
        )
        val b = bill(txns)
        val ledger = -(LedgerMath.balances(txns, listOf(card))[1] ?: 0.0)
        assertEquals(ledger, b.outstanding, 0.005)
        val derived = b.statements.sumOf { it.remaining } + b.unbilled
        assertEquals(b.outstanding, derived, 0.005)
        assertEquals(2_500.0, b.outstanding, 0.005)
        assertEquals(2_500.0, b.closedRemaining, 0.005)
        assertEquals(0.0, b.cycleSpend, 0.005)
    }

    @Test
    fun paymentsApplyOldestFirstAndRecordTheCoveringDate() {
        val txns = listOf(
            expense(2_000.0, day(2025, 10, 10)),
            expense(1_000.0, day(2025, 10, 26)),
            payment(1_500.0, day(2025, 11, 5)),
            expense(500.0, day(2025, 11, 10))
        )
        val b = bill(txns)
        val opening = b.statements.first()
        assertEquals(CardCycleMath.Status.PAID, opening.status)
        assertEquals(day(2025, 11, 5), opening.paidOn)
        val oct = b.statements.first { it.label == "Oct statement" }
        assertEquals(1_500.0, oct.remaining, 0.005)
        assertEquals(CardCycleMath.Status.PARTLY_PAID, oct.status)
        val nov = b.statements.first { it.label == "Nov statement" }
        assertEquals(1_500.0, nov.remaining, 0.005)
        assertEquals(CardCycleMath.Status.UNPAID, nov.status)
        assertEquals(b.statements.first { it.label == "Oct statement" }, b.nextDue)
        assertEquals(b.statements.first { it.label == "Nov statement" }, b.previous)
    }

    @Test
    fun aStatementDayAtMonthEndClampsInShortMonths() {
        val b = bill(
            listOf(expense(700.0, day(2025, 2, 27))),
            settings = listOf(setting(effective = day(2025, 1, 1), statementDay = 31, dueValue = 5)),
            today = date(2025, 2, 28)
        )
        val feb = b.statements.first { it.label == "Feb statement" }
        assertEquals(700.0, feb.billed, 0.005)
        assertEquals(day(2025, 3, 5), feb.dueDate)
        assertEquals(0.0, b.unbilled, 0.005)
    }

    @Test
    fun aTransactionOnTheCloseDateBelongsToThatStatement() {
        val b = bill(
            listOf(expense(300.0, day(2025, 3, 10)), expense(200.0, day(2025, 3, 11))),
            settings = listOf(setting(effective = day(2025, 1, 1), statementDay = 10, dueValue = 15)),
            today = date(2025, 3, 20)
        )
        val mar = b.statements.first { it.label == "Mar statement" }
        assertEquals(300.0, mar.billed, 0.005)
        assertEquals(200.0, b.unbilled, 0.005)
        assertEquals(200.0, b.cycleSpend, 0.005)
    }

    @Test
    fun refundsInAClosedCycleReduceItsBill() {
        val b = bill(
            listOf(
                expense(1_000.0, day(2025, 3, 2)),
                refund(250.0, day(2025, 3, 8))
            ),
            settings = listOf(setting(effective = day(2025, 1, 1), statementDay = 10, dueValue = 15)),
            today = date(2025, 3, 20)
        )
        val mar = b.statements.first { it.label == "Mar statement" }
        assertEquals(750.0, mar.billed, 0.005)
        assertEquals(1_750.0, b.outstanding, 0.005)
    }

    @Test
    fun aBackdatedEntryChangesOnlyTheCycleItBelongsTo() {
        val txns = mutableListOf(
            expense(1_000.0, day(2025, 4, 2)),
            expense(2_000.0, day(2025, 4, 12))
        )
        val settings = listOf(setting(effective = day(2025, 1, 1), statementDay = 10, dueValue = 15))
        val before = bill(txns, settings, today = date(2025, 4, 20))
        txns += expense(400.0, day(2025, 4, 5))
        val after = bill(txns, settings, today = date(2025, 4, 20))
        assertEquals(before.statements.size, after.statements.size)
        assertEquals(1_000.0, before.statements.first { !it.opening }.billed, 0.005)
        assertEquals(1_400.0, after.statements.first { !it.opening }.billed, 0.005)
        assertEquals(2_000.0, after.unbilled, 0.005)
    }

    @Test
    fun aPaymentBeforeCloseStillClearsTheOldestBill() {
        val b = bill(
            listOf(
                expense(1_000.0, day(2025, 2, 2)),
                payment(600.0, day(2025, 2, 20)),
                expense(300.0, day(2025, 3, 2))
            ),
            settings = listOf(setting(effective = day(2025, 1, 1), statementDay = 10, dueValue = 15)),
            today = date(2025, 3, 20)
        )
        val mar = b.statements.first { it.label == "Mar statement" }
        assertEquals(300.0, mar.billed, 0.005)
        assertEquals(300.0, mar.remaining, 0.005)
        assertEquals(1_700.0, b.outstanding, 0.005)
        // 600 cleared part of the opening debt; 400 remains, plus the Feb and Mar bills.
        assertEquals(1_700.0, b.statements.sumOf { it.remaining } + b.unbilled, 0.005)
    }

    @Test
    fun overpaymentLeavesTheCardInCredit() {
        val b = bill(
            listOf(
                expense(1_000.0, day(2025, 2, 2)),
                payment(1_250.0, day(2025, 2, 20))
            ),
            settings = listOf(setting(effective = day(2025, 1, 1), statementDay = 10, dueValue = 15)),
            today = date(2025, 3, 20),
            account = Account(1, "Card", "CARD", 0.0)
        )
        assertEquals(-250.0, b.outstanding, 0.005)
        assertEquals(250.0, b.credit, 0.005)
        assertEquals("Adds ₹500 credit", CardCycleMath.previewPayment(b, 500.0))
    }

    @Test
    fun multipleUnpaidStatementsKeepTheirOwnDueDates() {
        val b = bill(
            listOf(
                expense(1_000.0, day(2025, 3, 2)),
                expense(2_000.0, day(2025, 4, 2)),
                expense(3_000.0, day(2025, 5, 2))
            ),
            settings = listOf(setting(effective = day(2025, 1, 1), statementDay = 10, dueValue = 15)),
            today = date(2025, 6, 20)
        )
        val unpaid = b.statements.filter { !it.opening && it.remaining > 0.005 }
        assertEquals(3, unpaid.size)
        assertEquals(listOf(day(2025, 3, 25), day(2025, 4, 25), day(2025, 5, 25)), unpaid.map { it.dueDate })
        // Two oldest are overdue, so the card tile warns from the oldest one.
        assertEquals(unpaid.first(), b.nextDue)
        assertEquals(unpaid.last(), b.previous)
        assertTrue((b.dueInDays ?: 0) < 0)
    }

    @Test
    fun aMidYearChangeAppliesFromTheNextBoundary() {
        val old = setting(effective = day(2025, 1, 1), statementDay = 25)
        val new = setting(effective = day(2025, 3, 15), statementDay = 5)
        val b = bill(
            listOf(
                expense(100.0, day(2025, 1, 2)),
                expense(100.0, day(2025, 2, 2)),
                expense(100.0, day(2025, 3, 2)),
                expense(100.0, day(2025, 4, 2))
            ),
            settings = listOf(old, new),
            today = date(2025, 4, 20)
        )
        val ends = b.statements.filter { !it.opening }.map { it.periodEnd }
        assertTrue(day(2025, 1, 25) in ends)
        assertTrue(day(2025, 2, 25) in ends)
        // No bill had closed when the change was saved on 15 March, so the new 5th owns March
        // even though 5 March had already passed. April then closes on the 5th too.
        assertTrue(day(2025, 3, 5) in ends)
        assertFalse(day(2025, 3, 25) in ends)
        assertTrue(day(2025, 4, 5) in ends)
    }

    @Test
    fun changingToAnEarlierCloseAfterItPassedUsesTheNewCutoff() {
        // The card was on the 15th and the user changes it to the 13th on the 15th. The
        // 15th bill had not closed before the change, so the 13th owns December and the
        // 14th–15th purchases stay in the open cycle.
        val old = setting(effective = day(2025, 1, 1), statementDay = 15)
        val new = setting(effective = day(2025, 12, 15), statementDay = 13)
        val b = bill(
            listOf(
                expense(100.0, day(2025, 11, 20)),
                expense(200.0, day(2025, 12, 10)),
                expense(50.0, day(2025, 12, 15, 10, 0))
            ),
            settings = listOf(old, new),
            today = date(2025, 12, 15)
        )
        val dec = b.statements.first { it.label == "Dec statement" }
        assertEquals(day(2025, 12, 13), dec.periodEnd)
        assertEquals(300.0, dec.billed, 0.005)
        assertEquals(50.0, b.unbilled, 0.005)
        assertFalse(b.statements.any { it.periodEnd == day(2025, 12, 15) })
        assertEquals(b.outstanding, b.closedRemaining + b.unbilled, 0.005)
    }

    @Test
    fun aChangeAfterTheOldCloseLeavesThatClosedStatementAlone() {
        // The 15th bill had already closed when the change was saved on the 20th, so the
        // new 13th rule starts with January instead of rewriting December.
        val old = setting(effective = day(2025, 1, 1), statementDay = 15)
        val new = setting(effective = day(2025, 12, 20), statementDay = 13)
        val b = bill(
            listOf(
                expense(100.0, day(2025, 12, 10)),
                expense(50.0, day(2025, 12, 16))
            ),
            settings = listOf(old, new),
            today = date(2025, 12, 20)
        )
        val ends = b.statements.filter { !it.opening }.map { it.periodEnd }
        assertTrue(day(2025, 12, 15) in ends)
        assertFalse(day(2025, 12, 13) in ends)
    }

    @Test
    fun aPurchaseOnTheStatementDayAfterMidnightStillBelongsToThatStatement() {
        val b = bill(
            listOf(expense(700.0, day(2025, 12, 13, 18, 30))),
            settings = listOf(setting(effective = day(2025, 1, 1), statementDay = 13)),
            today = date(2025, 12, 15)
        )
        val dec = b.statements.first { it.label == "Dec statement" }
        assertEquals(700.0, dec.billed, 0.005)
        assertEquals(0.0, b.unbilled, 0.005)
    }

    @Test
    fun dueDateCanBeADayOfTheMonthOrDaysAfterTheClose() {
        val monthDue = bill(
            listOf(expense(100.0, day(2025, 1, 2))),
            settings = listOf(setting(effective = day(2025, 1, 1), statementDay = 5, dueRule = CardCycleMath.DAY_OF_MONTH, dueValue = 25)),
            today = date(2025, 1, 20)
        )
        assertEquals(day(2025, 1, 25), monthDue.statements.first { it.label == "Jan statement" }.dueDate)

        val nextMonthDue = bill(
            listOf(expense(100.0, day(2025, 1, 2))),
            settings = listOf(setting(effective = day(2025, 1, 1), statementDay = 25, dueRule = CardCycleMath.DAY_OF_MONTH, dueValue = 5)),
            today = date(2025, 2, 20)
        )
        assertEquals(day(2025, 2, 5), nextMonthDue.statements.first { it.label == "Jan statement" }.dueDate)
    }

    @Test
    fun aCardWithoutSettingsKeepsTheOldBalanceAndNoStatements() {
        val txns = listOf(expense(500.0, day(2025, 2, 2)))
        val b = bill(txns, settings = emptyList())
        assertFalse(b.hasCycle)
        assertTrue(b.statements.isEmpty())
        assertEquals(1_500.0, b.outstanding, 0.005)
        assertEquals(0.0, b.closedRemaining, 0.005)
    }

    @Test
    fun minimumDueAppearsOnlyWhereItWasEntered() {
        val settings = listOf(setting(effective = day(2025, 1, 1), statementDay = 10, dueValue = 15))
        val b = bill(
            listOf(expense(1_000.0, day(2025, 3, 2))),
            settings,
            metas = listOf(StatementMeta(1, day(2025, 3, 10), 100.0)),
            today = date(2025, 3, 20)
        )
        assertEquals(100.0, b.statements.first { !it.opening }.minimumDue)
        val without = bill(
            listOf(expense(1_000.0, day(2025, 3, 2))),
            settings,
            today = date(2025, 3, 20)
        )
        assertNull(without.statements.first { !it.opening }.minimumDue)
    }

    @Test
    fun deletingARepaymentRestoresTheRemainingBill() {
        val settings = listOf(setting(effective = day(2025, 1, 1), statementDay = 10, dueValue = 15))
        val base = listOf(expense(1_000.0, day(2025, 3, 2)))
        val paid = bill(base + payment(400.0, day(2025, 3, 12)), settings, today = date(2025, 3, 20))
        val unpaid = bill(base, settings, today = date(2025, 3, 20))
        assertEquals(600.0, paid.statements.first().remaining, 0.005)
        assertEquals(1_000.0, unpaid.statements.first().remaining, 0.005)
    }

    @Test
    fun aRefundHeavierThanItsCycleBecomesCreditAndStillBalances() {
        val txns = listOf(
            expense(300.0, day(2025, 10, 10)),
            refund(500.0, day(2025, 10, 12)),
            expense(1_000.0, day(2025, 11, 10))
        )
        val b = bill(txns, account = Account(1, "Card", "CARD", 0.0))
        val ledger = -(LedgerMath.balances(txns, listOf(Account(1, "Card", "CARD", 0.0)))[1] ?: 0.0)
        assertEquals(ledger, b.outstanding, 0.005)
        assertEquals(b.outstanding, b.closedRemaining + b.unbilled, 0.005)
        assertEquals(CardCycleMath.Status.PAID, b.statements.first { it.label == "Oct statement" }.status)
        assertEquals(-200.0, b.unbilled, 0.005)
    }

    @Test
    fun previewCopyCoversClearingPartlyPayingSpillingAndCredit() {
        val b = bill(
            listOf(
                expense(1_500.0, day(2025, 10, 10)),
                expense(500.0, day(2025, 11, 10))
            ),
            settings = listOf(setting(effective = day(2025, 1, 1), statementDay = 10, dueValue = 15)),
            today = date(2025, 12, 20)
        )
        // Opening 1,000 + Oct 1,500 + Nov 500 = 3,000 outstanding.
        assertEquals("Partly pays Opening balance · ₹500 remaining", CardCycleMath.previewPayment(b, 500.0))
        assertEquals("Clears Opening balance · ₹1,500 left on Oct statement", CardCycleMath.previewPayment(b, 1_000.0))
        assertEquals("Clears all bills", CardCycleMath.previewPayment(b, 3_000.0))
        assertEquals("Clears all bills · ₹500 credit", CardCycleMath.previewPayment(b, 3_500.0))
        assertEquals("Enter an amount", CardCycleMath.previewPayment(b, 0.0))
    }

    @Test
    fun roundNumbersAndOpeningCreditStayConsistent() {
        val creditCard = Account(1, "Card", "CARD", 200.0)
        val b = bill(
            listOf(expense(300.0, day(2025, 3, 2))),
            settings = listOf(setting(effective = day(2025, 1, 1), statementDay = 10, dueValue = 15)),
            today = date(2025, 3, 20),
            account = creditCard
        )
        assertEquals(100.0, b.outstanding, 0.005)
        val opening = b.statements.first { it.opening }
        assertEquals(-200.0, opening.billed, 0.005)
        assertNotNull(opening)
        assertEquals(null, opening.dueDate)
    }
}
