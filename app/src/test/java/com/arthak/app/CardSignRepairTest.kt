package com.arthak.app

import org.json.JSONObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CardSignRepairTest {
    private val card = Account(1, "Card", "CARD", 0.0)
    private val bank = Account(2, "Bank", "BANK", 0.0)

    private fun adjustRow(
        id: Long,
        accountId: Long = 1,
        from: Double,
        to: Double,
        changedAt: Long = id * 1_000L,
        sign: Int? = null
    ): ChangeHistory {
        val payload = JSONObject().put("from", from).put("to", to)
        if (sign != null) payload.put("sign", sign)
        return ChangeHistory(
            id = id, entity = "ACCOUNT", entityId = accountId,
            action = "BALANCE_ADJUST", payload = payload.toString(), changedAt = changedAt
        )
    }

    private fun repairRow(id: Long, repairedHistoryId: Long): ChangeHistory =
        ChangeHistory(
            id = id, entity = "ACCOUNT", entityId = 1,
            action = CardSignRepair.ACTION_REPAIRED,
            payload = JSONObject().put("from", -500.0).put("to", 500.0)
                .put("repaired", repairedHistoryId).toString(),
            changedAt = 9_000L
        )

    @Test
    fun cardFormConventionRoundTripsOwedAndCredit() {
        // Positive field entry = owed => stored as a negative ledger balance.
        assertEquals(-500.0, CardSignRepair.storedCardAmount(500.0))
        assertEquals(-500.0, CardSignRepair.displayCardAmount(500.0))
        // Negative field entry = credit => stored as a positive ledger balance.
        assertEquals(500.0, CardSignRepair.storedCardAmount(-500.0))
        assertEquals(500.0, CardSignRepair.displayCardAmount(-500.0))
        for (v in listOf(0.0, 1.5, -1.5, 12_345.67, -99_999.0)) {
            assertEquals(v, CardSignRepair.displayCardAmount(CardSignRepair.storedCardAmount(v)), 0.0)
            assertEquals(v, CardSignRepair.storedCardAmount(CardSignRepair.displayCardAmount(v)), 0.0)
        }
    }

    @Test
    fun identifiesOnlyUnmarkedCardMovesFromCreditToOwed() {
        val history = listOf(
            adjustRow(1, from = 200.0, to = -500.0),             // buggy card credit -> debt
            adjustRow(2, from = -300.0, to = -900.0),           // already owed before
            adjustRow(3, from = 400.0, to = -400.0, sign = 1),  // post-fix intentional move
            adjustRow(4, accountId = 2, from = 200.0, to = -500.0), // not a card
            adjustRow(5, from = -100.0, to = 300.0)             // owed -> credit
        )
        val found = CardSignRepair.candidates(history, listOf(card, bank))
        assertEquals(listOf(1L), found.map { it.historyId })
        assertEquals("Card", found.single().accountName)
        assertEquals(1_000.0, found.single().delta, 0.001)
    }

    @Test
    fun repairedRowsAreNotOfferedAgain() {
        val history = listOf(
            adjustRow(1, from = 200.0, to = -500.0),
            repairRow(2, repairedHistoryId = 1)
        )
        assertTrue(CardSignRepair.candidates(history, listOf(card)).isEmpty())
    }

    @Test
    fun repairDeltaRestoresIntendedCreditAfterBuggyAdjustment() {
        // Card had +200 credit, user meant to set +500 credit. The buggy form recorded
        // target -500, so the adjustment was an EXPENSE of 700 (200 - 700 = -500).
        val candidate = CardSignRepair.candidates(
            listOf(adjustRow(1, from = 200.0, to = -500.0)), listOf(card)
        ).single()
        val buggyAdjustment = Txn(
            id = 1, type = "EXPENSE", amount = 700.0, date = 0L, accountId = 1,
            category = "Adjustment", excludeFromBudget = true
        )
        val credit = Txn(
            id = 2, type = "INCOME", amount = 200.0, date = 0L, accountId = 1
        )
        val repair = Txn(
            id = 3, type = "INCOME", amount = candidate.delta, date = 0L, accountId = 1,
            category = "Adjustment", excludeFromBudget = true
        )
        val before = LedgerMath.balances(listOf(credit, buggyAdjustment), listOf(card))[1] ?: 0.0
        assertEquals(-500.0, before, 0.005)
        val after = LedgerMath.balances(listOf(credit, buggyAdjustment, repair), listOf(card))[1] ?: 0.0
        assertEquals(500.0, after, 0.005) // intended credit target = -to = +500
    }

    @Test
    fun multipleSelectedRowsSumTheirCorrectionsInOrder() {
        val history = listOf(
            adjustRow(2, from = 500.0, to = -300.0, changedAt = 2_000L),
            adjustRow(1, from = 100.0, to = -200.0, changedAt = 1_000L)
        )
        val found = CardSignRepair.candidates(history, listOf(card))
        assertEquals(listOf(1L, 2L), found.map { it.historyId })
        // -2 * (-200) + -2 * (-300) = 400 + 600
        assertEquals(1_000.0, CardSignRepair.totalDelta(found), 0.001)
    }
}
