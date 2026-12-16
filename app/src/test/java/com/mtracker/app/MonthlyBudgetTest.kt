package com.mtracker.app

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
        assertEquals(600.0, summary.setAside, 0.001)
        // The opted-out expense still counts as money spent this month.
        assertEquals(700.0, summary.totalSpent, 0.001)
    }

    @Test
    fun `allocations may not exceed the monthly budget`() {
        assertTrue(allocationsFit(10_000.0, 4_000.0, 6_000.0))
        assertFalse(allocationsFit(10_000.0, 4_000.0, 6_001.0))
        assertTrue(allocationsFit(0.0, 4_000.0, 6_001.0))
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
        assertEquals(500.0, budget.setAside, 0.001)
    }

    @Test
    fun `commitment statuses follow paid amount`() {
        assertEquals(CommitmentStatus.PENDING, commitmentStatus(2_000.0, 0.0))
        assertEquals(CommitmentStatus.PARTLY_SETTLED, commitmentStatus(2_000.0, 800.0))
        assertEquals(CommitmentStatus.SETTLED, commitmentStatus(2_000.0, 2_000.0))
        assertEquals(CommitmentStatus.SETTLED, commitmentStatus(2_000.0, 2_500.0))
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
        assertEquals(0.0, budget.evenSafe, 0.001)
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
    fun `safe today is yours to spend over the days left`() {
        val heads = listOf(head("Rent", BudgetRole.COMMITTED, 3_200.0), head("Food", BudgetRole.OPEN))
        val budget = monthlyBudget(
            month = "2026-12", budget = 10_000.0, heads = heads,
            commitments = mapOf("Rent" to MonthCommitment(1, "Rent", "2026-12", 3_200.0, 20)),
            spentByHead = mapOf("Food" to 1_800.0),
            today = LocalDate.of(2026, 12, 16)
        )
        // Budget 10000, spent 1800, commitment unpaid 3200, so yours = 5000.
        assertEquals(5_000.0, budget.yoursToSpend, 0.001)
        assertEquals(16, budget.daysLeft)
        assertEquals(312.5, budget.adjustedSafe, 0.001)
        assertEquals(6_800.0 / 31.0, budget.evenSafe, 0.001)
        assertEquals(3_200.0, budget.setAside, 0.001)
    }
}
