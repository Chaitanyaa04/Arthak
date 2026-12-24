package com.arthak.app

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MonthlyBudgetTest {

    private fun head(
        name: String, role: String = BudgetRole.OPEN, amount: Double = 0.0,
        dueDay: Int = 0, excluded: Boolean = false
    ) = MonthHead(name = name, role = role, amount = amount, dueDay = dueDay, excluded = excluded)

    @Test
    fun `not this commitment removes one expense from the settled amount`() {
        val now = LocalDate.of(2026, 12, 16)
        val zone = java.time.ZoneId.systemDefault()
        val day = now.withDayOfMonth(10).atStartOfDay(zone).toInstant().toEpochMilli()
        val heads = listOf(head("Rent", BudgetRole.COMMITTED, 1_000.0))
        val txns = listOf(
            Txn(type = "EXPENSE", amount = 400.0, date = day, category = "Rent", accountId = 1L, commitmentId = 1L),
            Txn(
                type = "EXPENSE", amount = 300.0, date = day, category = "Rent", accountId = 1L,
                commitmentId = 0L, commitmentOptOut = true
            )
        )
        val summary = budgetSummary(10_000.0, heads, emptyList(), txns, now)
        val row = summary.committedRows.single()
        assertEquals(CommitmentStatus.PARTLY_SETTLED, row.status)
        assertEquals(400.0, row.paid, 0.001)
        assertEquals(600.0, summary.unpaidCommitted, 0.001)
        // The opted-out expense still counts as money spent this month.
        assertEquals(700.0, summary.totalSpent, 0.001)
    }

    @Test
    fun `spending caps above the monthly budget save and show the calm over-plan card`() {
        assertFalse(monthSplit(10_000.0, 4_000.0, 6_000.0).over)
        val over = monthSplit(10_000.0, 4_000.0, 6_001.0)
        assertTrue(over.over)
        assertEquals(100L, over.overplannedPaise)
        assertEquals("₹0", over.amountText(SplitPart.EVERYTHING_ELSE))
        assertEquals("You've planned ₹1 more than your budget.", over.warningText)
        assertEquals("Raise budget to ₹10,500", over.raiseLabel)
        assertFalse(monthSplit(0.0, 4_000.0, 6_001.0).over)
        assertNull(cleanOverallBudget(0.0))
        assertEquals(10_000.0, cleanOverallBudget(10_000.0))
    }

    @Test
    fun `open pool is budget minus committed and planned caps`() {
        val heads = listOf(
            head("Rent", BudgetRole.COMMITTED, 8_000.0),
            head("Food", BudgetRole.PLANNED, 5_000.0),
            head("Fun", BudgetRole.OPEN)
        )
        val budget = monthlyBudget(
            month = "2026-12", budget = 20_000.0, heads = heads,
            commitments = mapOf("Rent" to MonthCommitment(1, "Rent", "2026-12", 8_000.0)),
            spentByHead = mapOf("Food" to 2_000.0, "Fun" to 1_500.0),
            today = LocalDate.of(2026, 12, 16)
        )
        assertEquals(7_000.0, budget.openPool, 0.001)
        assertEquals(1_500.0, budget.openSpent, 0.001)
    }

    @Test
    fun `planned overflow draws from open once`() {
        val heads = listOf(head("Food", BudgetRole.PLANNED, 5_000.0))
        val budget = monthlyBudget(
            month = "2026-12", budget = 10_000.0, heads = heads,
            commitments = emptyMap(), spentByHead = mapOf("Food" to 5_700.0),
            today = LocalDate.of(2026, 12, 16)
        )
        assertEquals(700.0, budget.plannedOverflow, 0.001)
        assertEquals(4_300.0, budget.openPool, 0.001)
    }

    @Test
    fun `refund reduces spend and commitment paid`() {
        val heads = listOf(head("Electricity", BudgetRole.COMMITTED, 2_000.0))
        val budget = monthlyBudget(
            month = "2026-12", budget = 10_000.0, heads = heads,
            commitments = mapOf("Electricity" to MonthCommitment(1, "Electricity", "2026-12", 2_000.0)),
            spentByHead = mapOf("Electricity" to 1_500.0),
            today = LocalDate.of(2026, 12, 16)
        )
        val row = budget.committedRows.single()
        assertEquals(CommitmentStatus.PARTLY_SETTLED, row.status)
        assertEquals(500.0, row.unpaid, 0.001)
        assertEquals(500.0, budget.unpaidCommitted, 0.001)
    }

    @Test
    fun `commitment statuses follow paid amount`() {
        assertEquals(CommitmentStatus.PENDING, commitmentStatus(2_000.0, 0.0))
        assertEquals(CommitmentStatus.PARTLY_SETTLED, commitmentStatus(2_000.0, 800.0))
        assertEquals(CommitmentStatus.SETTLED, commitmentStatus(2_000.0, 2_000.0))
        assertEquals(CommitmentStatus.SETTLED, commitmentStatus(2_000.0, 2_500.0))
    }

    @Test
    fun `settling below the ceiling frees the unused part for that month only`() {
        val heads = listOf(head("Rent", BudgetRole.COMMITTED, 4_000.0), head("Fun"))
        val budget = monthlyBudget(
            month = "2026-12", budget = 10_000.0, heads = heads,
            commitments = mapOf("Rent" to MonthCommitment(1, "Rent", "2026-12", 3_200.0, 5)),
            spentByHead = mapOf("Rent" to 3_200.0),
            settledByHead = mapOf("Rent" to 3_200.0),
            today = LocalDate.of(2026, 12, 16)
        )
        val row = budget.committedRows.single()
        assertEquals(CommitmentStatus.SETTLED, row.status)
        assertEquals(3_200.0, row.paid, 0.001)
        assertEquals(3_200.0, row.head.amount, 0.001)
        assertEquals(4_000.0, row.ceiling, 0.001)
        assertEquals(800.0, row.released, 0.001)
        assertEquals(0.0, row.overage, 0.001)
        assertEquals(0.0, row.unpaid, 0.001)
        assertTrue(row.settledBelowCeiling)
        assertTrue(row.canReopen)
        assertEquals(3_200.0, budget.committedTotal, 0.001)
        assertEquals(6_800.0, budget.openPool, 0.001)
        assertEquals("Settled · ₹800 unused → Flexible balance", billStatusLine(row))
    }

    @Test
    fun `settling above the ceiling counts the full paid and covers extra from flexible balance`() {
        val heads = listOf(head("Rent", BudgetRole.COMMITTED, 4_000.0), head("Fun"))
        val budget = monthlyBudget(
            month = "2026-12", budget = 10_000.0, heads = heads,
            commitments = mapOf("Rent" to MonthCommitment(1, "Rent", "2026-12", 4_000.0, 5)),
            spentByHead = mapOf("Rent" to 4_200.0),
            settledByHead = mapOf("Rent" to 4_200.0),
            today = LocalDate.of(2026, 12, 16)
        )
        val row = budget.committedRows.single()
        assertEquals(CommitmentStatus.SETTLED, row.status)
        assertEquals(4_200.0, row.head.amount, 0.001)
        assertEquals(4_000.0, row.ceiling, 0.001)
        assertEquals(0.0, row.released, 0.001)
        assertEquals(200.0, row.overage, 0.001)
        assertEquals(0.0, row.unpaid, 0.001)
        assertFalse(row.canReopen)
        assertEquals(4_200.0, budget.committedTotal, 0.001)
        assertEquals(5_800.0, budget.openPool, 0.001)
        assertEquals("Settled · ₹200 over, covered by Flexible balance", billStatusLine(row))
    }

    @Test
    fun `settling exactly at the ceiling frees nothing`() {
        val heads = listOf(head("Rent", BudgetRole.COMMITTED, 4_000.0))
        val budget = monthlyBudget(
            month = "2026-12", budget = 10_000.0, heads = heads,
            commitments = mapOf("Rent" to MonthCommitment(1, "Rent", "2026-12", 4_000.0, 5)),
            spentByHead = mapOf("Rent" to 4_000.0),
            settledByHead = mapOf("Rent" to 4_000.0),
            today = LocalDate.of(2026, 12, 16)
        )
        val row = budget.committedRows.single()
        assertEquals(CommitmentStatus.SETTLED, row.status)
        assertEquals(4_000.0, row.head.amount, 0.001)
        assertEquals(0.0, row.released, 0.001)
        assertEquals(0.0, row.overage, 0.001)
        assertFalse(row.canReopen)
        assertEquals("Settled", billStatusLine(row))
    }

    @Test
    fun `partial payment reserves the full standing ceiling`() {
        val heads = listOf(head("Rent", BudgetRole.COMMITTED, 4_000.0))
        val budget = monthlyBudget(
            month = "2026-12", budget = 10_000.0, heads = heads,
            commitments = mapOf("Rent" to MonthCommitment(1, "Rent", "2026-12", 4_000.0, 5)),
            spentByHead = mapOf("Rent" to 1_500.0),
            settledByHead = mapOf("Rent" to 1_500.0),
            today = LocalDate.of(2026, 12, 16)
        )
        val row = budget.committedRows.single()
        assertEquals(CommitmentStatus.PARTLY_SETTLED, row.status)
        assertEquals(4_000.0, row.head.amount, 0.001)
        assertEquals(2_500.0, row.unpaid, 0.001)
        assertEquals(0.0, row.released, 0.001)
        assertEquals(4_000.0, budget.committedTotal, 0.001)
        assertEquals(6_000.0, budget.openPool, 0.001)
        assertFalse(row.canReopen)
    }

    @Test
    fun `refund on a settled-below month reserves the ceiling again until settled`() {
        val heads = listOf(head("Rent", BudgetRole.COMMITTED, 4_000.0))
        val budget = monthlyBudget(
            month = "2026-12", budget = 10_000.0, heads = heads,
            commitments = mapOf("Rent" to MonthCommitment(1, "Rent", "2026-12", 3_200.0, 5)),
            spentByHead = mapOf("Rent" to 2_500.0),
            settledByHead = mapOf("Rent" to 2_500.0),
            today = LocalDate.of(2026, 12, 16)
        )
        val row = budget.committedRows.single()
        assertEquals(CommitmentStatus.PARTLY_SETTLED, row.status)
        assertEquals(4_000.0, row.head.amount, 0.001)
        assertEquals(1_500.0, row.unpaid, 0.001)
        assertEquals(0.0, row.released, 0.001)
        assertEquals(4_000.0, budget.committedTotal, 0.001)
        assertEquals(6_000.0, budget.openPool, 0.001)
        assertTrue(row.canReopen)
    }

    @Test
    fun `backdated committed expense for a month with no commitment row still settles`() {
        // The head carries the amount, so a missing month row falls back to it. This is exactly
        // what the lazy create does for a backdated entry.
        val heads = listOf(head("Water", BudgetRole.COMMITTED, 600.0))
        val past = monthlyBudget(
            month = "2026-11", budget = 0.0, heads = heads,
            commitments = emptyMap(), spentByHead = mapOf("Water" to 600.0),
            today = LocalDate.of(2026, 11, 20)
        )
        val row = past.committedRows.single()
        assertEquals(CommitmentStatus.SETTLED, row.status)
        assertEquals(0.0, past.unpaidCommitted, 0.001)
    }

    @Test
    fun `no budget means set your monthly budget`() {
        val heads = listOf(head("Food", BudgetRole.OPEN))
        val budget = monthlyBudget(
            month = "2026-12", budget = 0.0, heads = heads,
            commitments = emptyMap(), spentByHead = mapOf("Food" to 120.0),
            today = LocalDate.of(2026, 12, 16)
        )
        assertFalse(budget.hasBudget)
    }

    @Test
    fun `seed uses the old overall value when present`() {
        assertEquals(12_500.0, seedMonthlyBudget(12_500.0, 4_000.0, 3_000.0), 0.001)
    }

    @Test
    fun `seed with no caps rounds last month open spend up`() {
        assertEquals(1_500.0, seedMonthlyBudget(null, 0.0, 1_220.0), 0.001)
        assertEquals(0.0, seedMonthlyBudget(null, 0.0, 0.0), 0.001)
        assertEquals(2_000.0, seedMonthlyBudget(null, 1_000.0, 1_000.0), 0.001)
    }

    @Test
    fun `commitment due reminder fires two days before`() {
        val today = LocalDate.of(2026, 12, 10)
        assertTrue(dueSoon(12, today))
        assertFalse(dueSoon(13, today))
        assertFalse(dueSoon(0, today))
        // A due day beyond a short month clamps to the last day.
        assertTrue(dueSoon(31, LocalDate.of(2026, 2, 26)))
        assertFalse(dueSoon(28, LocalDate.of(2026, 2, 25)))
    }

    @Test
    fun `nudges fire once at eighty and once at the cap`() {
        assertNull(nudgeThreshold(799.0, 1_000.0))
        assertEquals(80, nudgeThreshold(800.0, 1_000.0))
        assertEquals(80, nudgeThreshold(950.0, 1_000.0))
        assertEquals(100, nudgeThreshold(1_000.0, 1_000.0))
        assertNull(nudgeThreshold(10.0, 0.0))
    }

    @Test
    fun `monthly summary keeps remaining and days left`() {
        val heads = listOf(head("Rent", BudgetRole.COMMITTED, 3_200.0), head("Food", BudgetRole.OPEN))
        val budget = monthlyBudget(
            month = "2026-12", budget = 10_000.0, heads = heads,
            commitments = mapOf("Rent" to MonthCommitment(1, "Rent", "2026-12", 3_200.0, 20)),
            spentByHead = mapOf("Food" to 1_800.0),
            today = LocalDate.of(2026, 12, 16)
        )
        assertEquals(8_200.0, budget.remaining, 0.001)
        assertEquals(16, budget.daysLeft)
        assertEquals(3_200.0, budget.unpaidCommitted, 0.001)
    }

    private fun date(day: Int): Long {
        val zone = java.time.ZoneId.systemDefault()
        return LocalDate.of(2026, 12, day).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    private val decFrom = date(1)
    private val janFrom = LocalDate.of(2027, 1, 1).atStartOfDay(java.time.ZoneId.systemDefault())
        .toInstant().toEpochMilli()

    @Test
    fun `income row in a shared head name never appears in expense entries`() {
        // An income head and an expense head can both be called Other.
        val cats = listOf(
            Category("Other", "INCOME"), Category("Other", "EXPENSE")
        )
        val heads = budgetHeads(cats, emptyList())
        val txns = listOf(
            Txn(type = "EXPENSE", amount = 500.0, date = date(5), category = "Other", accountId = 1L),
            Txn(type = "INCOME", amount = 2_000.0, date = date(6), category = "Other", accountId = 1L)
        )
        val byHead = budgetHeadEntries(txns, "Other", decFrom, janFrom, heads)
        assertEquals(listOf(500.0), byHead.map { it.amount })
        val open = budgetHeadEntries(txns, "", decFrom, janFrom, heads)
        assertEquals(listOf(500.0), open.map { it.amount })
        assertEquals(500.0, budgetSpentByHead(txns, decFrom, janFrom, heads)["Other"] ?: 0.0, 0.001)
    }

    @Test
    fun `listed rows sum to spent and include refunds with a negative amount`() {
        val heads = listOf(head("Food", BudgetRole.PLANNED, 5_000.0))
        val txns = listOf(
            Txn(type = "EXPENSE", amount = 500.0, date = date(4), category = "Food", accountId = 1L),
            Txn(type = "EXPENSE", amount = 120.0, date = date(7), category = "Food", accountId = 1L, isRefund = true),
            Txn(type = "EXPENSE", amount = 900.0, date = date(8), category = "Travel", accountId = 1L)
        )
        val entries = budgetHeadEntries(txns, "Food", decFrom, janFrom, heads)
        assertEquals(2, entries.size)
        assertTrue(entries.any { it.isRefund && it.amount == 120.0 })
        val listedNet = entries.sumOf { if (it.isRefund) -it.myAmount else it.myAmount }
        val spent = budgetSpentByHead(txns, decFrom, janFrom, heads)["Food"] ?: 0.0
        assertEquals(380.0, listedNet, 0.001)
        assertEquals(spent, listedNet, 0.001)
    }

    @Test
    fun `excluded-from-budget expense is not listed`() {
        val heads = listOf(head("Food", BudgetRole.PLANNED, 5_000.0))
        val txns = listOf(
            Txn(type = "EXPENSE", amount = 400.0, date = date(4), category = "Food", accountId = 1L),
            Txn(type = "EXPENSE", amount = 300.0, date = date(5), category = "Food", accountId = 1L, excludeFromBudget = true)
        )
        val entries = budgetHeadEntries(txns, "Food", decFrom, janFrom, heads)
        assertEquals(listOf(400.0), entries.map { it.amount })
    }

    @Test
    fun `a next-month or previous-month entry is not listed`() {
        val heads = listOf(head("Food", BudgetRole.PLANNED, 5_000.0))
        val prev = LocalDate.of(2026, 11, 30).atStartOfDay(java.time.ZoneId.systemDefault())
            .toInstant().toEpochMilli()
        val txns = listOf(
            Txn(type = "EXPENSE", amount = 200.0, date = prev, category = "Food", accountId = 1L),
            Txn(type = "EXPENSE", amount = 400.0, date = date(10), category = "Food", accountId = 1L),
            Txn(type = "EXPENSE", amount = 600.0, date = janFrom + 1_000L, category = "Food", accountId = 1L)
        )
        val entries = budgetHeadEntries(txns, "Food", decFrom, janFrom, heads)
        assertEquals(listOf(400.0), entries.map { it.amount })
    }

    @Test
    fun `open group lists only open non-excluded heads and ignores income`() {
        val heads = listOf(
            head("Food", BudgetRole.OPEN),
            head("Rent", BudgetRole.COMMITTED, 5_000.0),
            head("Insurance", BudgetRole.PLANNED, 2_000.0),
            head("Hidden", BudgetRole.OPEN, excluded = true)
        )
        val txns = listOf(
            Txn(type = "EXPENSE", amount = 300.0, date = date(3), category = "Food", accountId = 1L),
            Txn(type = "EXPENSE", amount = 300.0, date = date(3), category = "Rent", accountId = 1L),
            Txn(type = "EXPENSE", amount = 300.0, date = date(3), category = "Insurance", accountId = 1L),
            Txn(type = "EXPENSE", amount = 300.0, date = date(3), category = "Hidden", accountId = 1L),
            Txn(type = "INCOME", amount = 3_000.0, date = date(3), category = "Food", accountId = 1L)
        )
        val entries = budgetHeadEntries(txns, "", decFrom, janFrom, heads)
        assertEquals(listOf("Food"), entries.map { it.category }.distinct())
        assertEquals(1, entries.size)
    }

    @Test
    fun `an excluded head lists nothing under its own name`() {
        val heads = listOf(head("Hidden", BudgetRole.OPEN, excluded = true))
        val txns = listOf(
            Txn(type = "EXPENSE", amount = 300.0, date = date(3), category = "Hidden", accountId = 1L)
        )
        assertTrue(budgetHeadEntries(txns, "Hidden", decFrom, janFrom, heads).isEmpty())
    }
}
