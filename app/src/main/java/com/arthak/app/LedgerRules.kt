package com.arthak.app

import java.time.LocalDate
import java.time.ZoneId

/** Validation limits shared by saved entries, CSV import and backups. */
object LedgerRules {
    const val MIN_DATE_MS = 0L
    const val MAX_DATE_MS = 4_102_444_800_000L // 2100-01-01 UTC
    const val MAX_AMOUNT = 1_000_000_000.0

    /** Returns the first invalid field message, or null when [t] can be stored safely. */
    fun txnError(t: Txn): String? {
        if (!t.amount.isFinite() || t.amount <= 0.0) return "Amount must be greater than zero."
        if (t.amount > MAX_AMOUNT) return "Amount is too large."
        if (t.date !in MIN_DATE_MS..MAX_DATE_MS) return "Date is out of range."
        if (t.type == "TRANSFER") {
            if (t.accountId == 0L) return "Choose an account for the transfer."
            val to = t.toAccountId
            if (to == null || to == 0L) return "Choose a destination account."
            if (to == t.accountId) return "Pick two different accounts."
        }
        return null
    }

    fun requireValid(t: Txn) {
        txnError(t)?.let { throw IllegalArgumentException(it) }
    }

    /** Removes the single leading apostrophe that `safeTextCell` adds to guarded CSV text cells. */
    fun importText(raw: String): String = if (raw.startsWith("'")) raw.substring(1) else raw

    data class CsvRow(val line: Int, val cells: List<String>)

    data class CsvReject(val line: Int, val reason: String)

    data class CsvImportResult(val imported: Int, val rejected: List<CsvReject> = emptyList())

    data class CsvTxn(
        val type: String, val amount: Double, val date: Long,
        val merchant: String, val note: String, val category: String,
        val account: String, val toAccount: String?, val tag: String,
        val excludeFromBudget: Boolean
    )

    sealed interface CsvParsed {
        data class Valid(val txn: CsvTxn) : CsvParsed
        data class Invalid(val reason: String) : CsvParsed
    }

    /** CSV rows with the physical 1-based line each row starts on, so rejects can name it. */
    fun parseCsvRows(text: String): List<CsvRow> {
        val rows = mutableListOf<CsvRow>()
        var row = mutableListOf<String>()
        val sb = StringBuilder()
        var inQ = false
        var line = 1
        var rowLine = 1
        var i = 0
        fun finishRow() {
            row.add(sb.toString()); sb.clear()
            rows.add(CsvRow(rowLine, row)); row = mutableListOf()
        }
        while (i < text.length) {
            val ch = text[i]
            if (inQ) {
                if (ch == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { sb.append('"'); i++ } else inQ = false
                } else {
                    sb.append(ch)
                    if (ch == '\n') line++
                }
            } else {
                when (ch) {
                    '"' -> inQ = true
                    ',' -> { row.add(sb.toString()); sb.clear() }
                    '\n' -> { finishRow(); line++; rowLine = line }
                    '\r' -> {}
                    else -> sb.append(ch)
                }
            }
            i++
        }
        if (sb.isNotEmpty() || row.isNotEmpty()) {
            row.add(sb.toString()); rows.add(CsvRow(rowLine, row))
        }
        return rows
    }

    fun parseCsvTxn(cells: List<String>, zone: ZoneId): CsvParsed {
        if (cells.size < 10) return CsvParsed.Invalid("Row has fewer than 10 columns.")
        val type = cells[1].trim().uppercase()
        if (type !in setOf("EXPENSE", "INCOME", "TRANSFER")) return CsvParsed.Invalid("Unknown transaction type.")
        val amount = cells[2].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
            ?: return CsvParsed.Invalid("Invalid amount.")
        if (amount > MAX_AMOUNT) return CsvParsed.Invalid("Amount is too large.")
        val date = try {
            LocalDate.parse(cells[0].trim()).atStartOfDay(zone).toInstant().toEpochMilli()
        } catch (e: Exception) {
            return CsvParsed.Invalid("Invalid date.")
        }
        if (date !in MIN_DATE_MS..MAX_DATE_MS) return CsvParsed.Invalid("Date is out of range.")
        val account = importText(cells[6]).trim().take(100)
        if (account.isBlank()) return CsvParsed.Invalid("Account is required.")
        val toAccount = if (type == "TRANSFER") {
            val dest = importText(cells[7]).trim().take(100)
            if (dest.isBlank()) return CsvParsed.Invalid("Destination account is required.")
            if (dest.equals(account, ignoreCase = true)) return CsvParsed.Invalid("Pick two different accounts.")
            dest
        } else null
        val category = importText(cells[5]).ifBlank { "Other" }.take(80)
        return CsvParsed.Valid(
            CsvTxn(
                type = type, amount = amount, date = date,
                merchant = importText(cells[3]).take(120),
                note = importText(cells[4]).take(500),
                category = category,
                account = account, toAccount = toAccount,
                tag = importText(cells[8]).take(60),
                excludeFromBudget = cells[9].trim().equals("true", ignoreCase = true)
            )
        )
    }
}

/** Backwards-compatible cell-only view of the CSV parser. */
fun parseCsv(text: String): List<List<String>> = LedgerRules.parseCsvRows(text).map { it.cells }
