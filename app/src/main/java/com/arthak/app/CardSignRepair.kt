package com.arthak.app

import org.json.JSONObject

/**
 * The credit-card form used to send negative (credit) input through `-abs(input)`. A card that
 * was reconciled from credit into debt therefore left a `BALANCE_ADJUST` audit row whose old
 * balance was positive (credit in the ledger) and whose new balance was negative (owed).
 *
 * This file is deliberately pure so the identification and correction arithmetic can be tested
 * without Room. A repair never edits or deletes the original adjustment: it adds one new
 * excluded-from-budget adjustment per selected audit row to move that card's ledger back to
 * the credit the user meant, then records its own `BALANCE_REPAIR` audit entry.
 */
object CardSignRepair {
    private const val EPS = 0.004
    const val ACTION_REPAIRED = "BALANCE_REPAIR"
    /** Written by the corrected reconcile path so legitimate later credit-to-debt rows are never offered. */
    const val FIXED_SIGN = 1

    data class Candidate(
        val historyId: Long,
        val accountId: Long,
        val accountName: String,
        val changedAt: Long,
        /** Ledger balance after the buggy account save, i.e. before its adjustment. */
        val from: Double,
        /** Buggy target the adjustment moved to: negative, meaning owed. */
        val to: Double,
        /** Positive ledger delta that restores the intended credit target (-to). */
        val delta: Double = round2(-2.0 * to)
    )

    /** Card form display convention: positive field value = amount owed. */
    fun displayCardAmount(balance: Double): Double = -balance

    /** Card form storage convention: a positive field value stores a negative ledger balance. */
    fun storedCardAmount(input: Double): Double = -input

    private fun repairedIds(history: List<ChangeHistory>): Set<Long> = history.asSequence()
        .filter { it.entity == "ACCOUNT" && it.action == ACTION_REPAIRED }
        .mapNotNull { h ->
            runCatching { JSONObject(h.payload).optLong("repaired", 0L) }
                .getOrNull()?.takeIf { it > 0L }
        }
        .toSet()

    /**
     * Audit rows that show a card going from credit (positive ledger balance) to owed (negative
     * ledger balance). Rows already answered by a repair are skipped, and cards that are no
     * longer of type CARD are not guessed at.
     */
    fun candidates(history: List<ChangeHistory>, accounts: List<Account>): List<Candidate> {
        val cards = accounts.filter { it.type == "CARD" }.associateBy { it.id }
        val done = repairedIds(history)
        return history.asSequence()
            .filter { it.entity == "ACCOUNT" && it.action == "BALANCE_ADJUST" && it.id !in done }
            .mapNotNull { h ->
                val card = cards[h.entityId] ?: return@mapNotNull null
                val o = runCatching { JSONObject(h.payload) }.getOrNull() ?: return@mapNotNull null
                if (!o.has("from") || !o.has("to")) return@mapNotNull null
                // Rows written after the sign fix carry this marker and are always intentional.
                if (o.optInt("sign", 0) >= FIXED_SIGN) return@mapNotNull null
                val from = o.optDouble("from", Double.NaN)
                val to = o.optDouble("to", Double.NaN)
                if (!from.isFinite() || !to.isFinite()) return@mapNotNull null
                if (from > EPS && to < -EPS) {
                    Candidate(h.id, card.id, card.name, h.changedAt, from, to)
                } else null
            }
            .sortedBy { it.changedAt }
            .toList()
    }

    /** Total ledger movement for a selection; applied per row so each audit entry stays traceable. */
    fun totalDelta(candidates: List<Candidate>): Double = round2(candidates.sumOf { it.delta })
}
