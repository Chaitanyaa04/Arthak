package com.arthak.app

import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LedgerRulesTest {
    private val zone: ZoneId = ZoneId.of("UTC")

    private fun txn(
        type: String = "EXPENSE", amount: Double = 100.0, date: Long = 1_700_000_000_000L,
        accountId: Long = 1L, toAccountId: Long? = null
    ) = Txn(type = type, amount = amount, date = date, accountId = accountId, toAccountId = toAccountId)

    private fun csvRow(
        date: String = "2026-01-01", type: String = "EXPENSE", amount: String = "100",
        merchant: String = "Cafe", note: String = "Lunch", category: String = "Food",
        account: String = "Cash", toAccount: String = "", tag: String = "", exclude: String = "false"
    ) = listOf(date, type, amount, merchant, note, category, account, toAccount, tag, exclude)

    private fun rejectReason(cells: List<String>): String =
        (LedgerRules.parseCsvTxn(cells, zone) as LedgerRules.CsvParsed.Invalid).reason

    @Test
    fun savedEntriesRejectOutOfRangeAmountsAndDates() {
        assertEquals("Amount must be greater than zero.", LedgerRules.txnError(txn(amount = 0.0)))
        assertEquals("Amount must be greater than zero.", LedgerRules.txnError(txn(amount = -5.0)))
        assertEquals("Amount must be greater than zero.", LedgerRules.txnError(txn(amount = Double.NaN)))
        assertEquals("Amount must be greater than zero.", LedgerRules.txnError(txn(amount = Double.POSITIVE_INFINITY)))
        assertEquals("Amount is too large.", LedgerRules.txnError(txn(amount = 1_000_000_000.01)))
        assertNull(LedgerRules.txnError(txn(amount = 1_000_000_000.0)))

        assertNull(LedgerRules.txnError(txn(date = 0L)))
        assertNull(LedgerRules.txnError(txn(date = 4_102_444_800_000L)))
        assertEquals("Date is out of range.", LedgerRules.txnError(txn(date = -1L)))
        assertEquals("Date is out of range.", LedgerRules.txnError(txn(date = 4_102_444_800_001L)))

        assertFailsWith<IllegalArgumentException> { LedgerRules.requireValid(txn(amount = Double.NaN)) }
        assertFailsWith<IllegalArgumentException> { LedgerRules.requireValid(txn(date = -1L)) }
    }

    @Test
    fun transfersNeedTwoDifferentRealAccounts() {
        assertEquals("Choose an account for the transfer.",
            LedgerRules.txnError(txn(type = "TRANSFER", accountId = 0L, toAccountId = 2L)))
        assertEquals("Choose a destination account.",
            LedgerRules.txnError(txn(type = "TRANSFER", accountId = 1L, toAccountId = null)))
        assertEquals("Choose a destination account.",
            LedgerRules.txnError(txn(type = "TRANSFER", accountId = 1L, toAccountId = 0L)))
        assertEquals("Pick two different accounts.",
            LedgerRules.txnError(txn(type = "TRANSFER", accountId = 1L, toAccountId = 1L)))
        assertNull(LedgerRules.txnError(txn(type = "TRANSFER", accountId = 1L, toAccountId = 2L)))
        assertNull(LedgerRules.txnError(txn(type = "INCOME", accountId = 1L, toAccountId = null)))
    }

    @Test
    fun csvRowsKeepPhysicalLineNumbersAcrossQuotedNewlinesAndBlankLines() {
        val csv = "date,type\n" +
            "2026-01-01,EXPENSE,\"a\nb\"\n" +
            "\n" +
            "bad,row\n"
        val rows = LedgerRules.parseCsvRows(csv)
        assertEquals(listOf(1, 2, 4, 5), rows.map { it.line })
        assertEquals(listOf("2026-01-01", "EXPENSE", "a\nb"), rows[1].cells)
        assertEquals(listOf(""), rows[2].cells)
        assertEquals(listOf("bad", "row"), rows[3].cells)
        assertEquals(rows.map { it.cells }, parseCsv(csv))
    }

    @Test
    fun csvRowStripsSafeTextApostrophesAndIgnoresUnusedDestination() {
        assertEquals("=x", LedgerRules.importText("'=x"))
        assertEquals("'=x", LedgerRules.importText("''=x"))
        assertEquals("plain", LedgerRules.importText("plain"))

        val parsed = LedgerRules.parseCsvTxn(
            csvRow(
                type = "expense", amount = "100.50",
                merchant = "'=SUM(A1)", note = "'+91", category = "'@Food",
                account = "'-Cash", toAccount = "'+Ignored", tag = "'#tag", exclude = "TRUE"
            ),
            zone
        ) as LedgerRules.CsvParsed.Valid
        val expectedDate = LocalDate.of(2026, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals("EXPENSE", parsed.txn.type)
        assertEquals(100.50, parsed.txn.amount)
        assertEquals(expectedDate, parsed.txn.date)
        assertEquals("=SUM(A1)", parsed.txn.merchant)
        assertEquals("+91", parsed.txn.note)
        assertEquals("@Food", parsed.txn.category)
        assertEquals("-Cash", parsed.txn.account)
        assertNull(parsed.txn.toAccount)
        assertEquals("#tag", parsed.txn.tag)
        assertTrue(parsed.txn.excludeFromBudget)

        val transfer = LedgerRules.parseCsvTxn(
            csvRow(type = "TRANSFER", account = "Cash", toAccount = "Bank"), zone
        ) as LedgerRules.CsvParsed.Valid
        assertEquals("Cash", transfer.txn.account)
        assertEquals("Bank", transfer.txn.toAccount)
        assertFalse(transfer.txn.excludeFromBudget)
    }

    @Test
    fun csvRowsRejectBadValuesTransfersAndShortRows() {
        assertEquals("Row has fewer than 10 columns.",
            rejectReason(listOf("2026-01-01", "EXPENSE", "100")))
        assertEquals("Unknown transaction type.", rejectReason(csvRow(type = "PERSON_OUT")))
        assertEquals("Invalid amount.", rejectReason(csvRow(amount = "abc")))
        assertEquals("Invalid amount.", rejectReason(csvRow(amount = "0")))
        assertEquals("Invalid amount.", rejectReason(csvRow(amount = "NaN")))
        assertEquals("Amount is too large.", rejectReason(csvRow(amount = "1000000000.01")))
        assertEquals("Invalid date.", rejectReason(csvRow(date = "2026-02-30")))
        assertEquals("Date is out of range.", rejectReason(csvRow(date = "1969-12-31")))
        assertEquals("Date is out of range.", rejectReason(csvRow(date = "2101-01-01")))
        assertEquals("Account is required.", rejectReason(csvRow(account = "   ")))
        assertEquals("Destination account is required.",
            rejectReason(csvRow(type = "TRANSFER", toAccount = "   ")))
        assertEquals("Pick two different accounts.",
            rejectReason(csvRow(type = "TRANSFER", account = "Cash", toAccount = " cash ")))

        val boundary = LedgerRules.parseCsvTxn(
            csvRow(date = "2100-01-01", amount = "1000000000"), zone
        ) as LedgerRules.CsvParsed.Valid
        assertEquals(1_000_000_000.0, boundary.txn.amount)
        assertEquals(4_102_444_800_000L, boundary.txn.date)
    }
}
