package com.mtracker.app

/** Pure people rules shared by the repository, view model, and JVM unit tests. */
object PeopleMath {
    /** Backup restore rejects names over 100 characters, so keep every write inside that limit. */
    fun name(raw: String): String = raw.trim().take(100)

    /** Auto-generated settlement rows. Removing one leaves its group/trip debt settled with no money trail. */
    fun isSettlement(t: Txn): Boolean = t.type == "PERSON_IN" || t.type == "PERSON_OUT" || t.type == "PERSON_ADJ"

    /**
     * personId -> balance. Positive = they owe you, negative = you owe them.
     * Old splits carry `owed` on a person row; new one-row splits carry shares on the "you" row.
     * A person row is never double-counted from metadata, and note-only rows never create dues.
     */
    fun balances(txns: List<Txn>): Map<Long, Double> = buildMap {
        txns.forEach { t ->
            if (t.personId != 0L) {
                put(t.personId, (get(t.personId) ?: 0.0) + t.owed)
            } else if (t.type == "EXPENSE") {
                val sp = parseSplit(t.items)
                if (sp?.oneRow == true && !sp.noteOnly) {
                    sp.shares.forEach { (id, amount) ->
                        if (id != 0L && amount != 0.0) put(id, (get(id) ?: 0.0) + amount)
                    }
                }
            }
        }
    }

    /**
     * What a repayment can settle. A positive balance is money owed to you. A negative one is
     * money you owe, which a receipt can never "repay" — it can only add to it. Zero balances
     * stay separate so the form can still record money that leaves someone in credit.
     */
    data class RepaymentPlan(
        val dues: Map<Long, Double>,
        val youOwe: List<Long>,
        val noDues: List<Long>
    ) {
        val duesTotal: Double get() = dues.values.sum()
        /** True when a Repayment choice would do the opposite of its name. */
        val blocked: Boolean get() = dues.isEmpty() && youOwe.isNotEmpty()
    }

    fun repaymentPlan(selected: Collection<Long>, balances: Map<Long, Double>): RepaymentPlan {
        val dues = linkedMapOf<Long, Double>()
        val youOwe = mutableListOf<Long>()
        val noDues = mutableListOf<Long>()
        selected.distinct().sorted().forEach { id ->
            val b = balances[id] ?: 0.0
            when {
                b > 0.005 -> dues[id] = b
                b < -0.005 -> youOwe += id
                else -> noDues += id
            }
        }
        return RepaymentPlan(dues, youOwe, noDues)
    }

    /**
     * Splits one receipt across the people it settles. Open dues are the weights, so a friend
     * paying two shares clears both in the right proportion. With nothing owed the money is
     * spread evenly. The returned amounts always add up to the receipt.
     */
    fun repaymentSplit(amount: Double, dues: Map<Long, Double>): Map<Long, Double> {
        if (amount <= 0.0 || dues.isEmpty()) return emptyMap()
        val ids = dues.keys.sorted()
        val weights = ids.associateWith { dues.getValue(it).coerceAtLeast(0.0) }
        val total = weights.values.sum()
        val out = linkedMapOf<Long, Double>()
        if (total <= 0.005) {
            val each = round2(amount / ids.size)
            ids.forEachIndexed { i, id ->
                out[id] = if (i == ids.lastIndex) round2(amount - each * (ids.size - 1)) else each
            }
            return out
        }
        var left = amount
        ids.forEachIndexed { i, id ->
            val share = if (i == ids.lastIndex) round2(left)
            else round2(amount * weights.getValue(id) / total)
            out[id] = share.coerceAtLeast(0.0)
            left = round2(left - out.getValue(id))
        }
        return out
    }
}
