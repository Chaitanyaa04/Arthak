package com.arthak.app

import org.json.JSONArray
import org.json.JSONObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BackupDailyLimitsTest {
    private fun base(schema: Int): JSONObject = JSONObject()
        .put("app", "Arthak")
        .put("schema", schema)
        .put("exportedAt", 1_800_000_000_000L)
        .put(
            "accounts",
            JSONArray().put(
                JSONObject().put("id", 1L).put("name", "Cash").put("type", "CASH").put("opening", 0.0)
            )
        )
        .put("transactions", JSONArray())
        .put("budgets", JSONArray())
        .put(
            "categories",
            JSONArray()
                .put(JSONObject().put("name", "Food").put("kind", "EXPENSE"))
                .put(JSONObject().put("name", "Dining").put("kind", "EXPENSE"))
                .put(JSONObject().put("name", "Salary").put("kind", "INCOME"))
        )
        .put("recurring", JSONArray())

    private fun limit(head: String, month: String, amount: Double) = JSONObject()
        .put("head", head).put("month", month).put("amount", amount)

    @Test
    fun schema11ParsesDailyLimitsAndKeepsOnlyKnownExpenseHeads() {
        val json = base(11)
            .put(
                "dailyLimits",
                JSONArray()
                    .put(limit("Food", "2026-11", 120.5))
                    .put(limit("Food", "2026-12", 150.0))
                    .put(limit("Dining", "2026-12", 80.0))
                    .put(limit("Food", "2027-01", 99.0))
                    .put(limit("Missing", "2026-12", 50.0))
                    .put(limit("Salary", "2026-12", 500.0))
            )
            .put("monthlyOnly", JSONArray().put("Dining"))
            .toString()

        val parsed = BackupManager.parse(json, null)
        assertEquals(
            setOf(
                DailyLimit("Food", "2026-11", 120.5),
                DailyLimit("Food", "2026-12", 150.0),
                DailyLimit("Dining", "2026-12", 80.0),
                DailyLimit("Food", "2027-01", 99.0)
            ),
            parsed.dailyLimits.toSet()
        )
        assertEquals(setOf("Dining"), parsed.monthlyOnly)
    }

    @Test
    fun schema10BackupWithoutDailyLimitsStillParsesLegacyCapsAndSafeTodayChoice() {
        val json = base(10)
            .put("dailyCaps", JSONArray().put(JSONObject().put("name", "Food").put("amount", 200.0)))
            .put("monthlyOnly", JSONArray().put("Food"))
            .toString()

        val parsed = BackupManager.parse(json, null)
        assertTrue(parsed.dailyLimits.isEmpty())
        assertEquals(setOf("Food"), parsed.monthlyOnly)
        assertTrue(parsed.budgets.any { it.name == DAY_PREFIX + "Food" && it.amount == 200.0 })
    }

    @Test
    fun schema11WithoutDailyLimitsArrayDefaultsToNoTargets() {
        val parsed = BackupManager.parse(base(11).toString(), null)
        assertTrue(parsed.dailyLimits.isEmpty())
    }

    @Test
    fun unsupportedSchemaAndInvalidDailyTargetsAreRejected() {
        assertFailsWith<IllegalArgumentException> {
            BackupManager.parse(base(12).toString(), null)
        }
        assertFailsWith<IllegalArgumentException> {
            BackupManager.parse(
                base(11).put("dailyLimits", JSONArray().put(limit("Food", "2026-13", 10.0))).toString(),
                null
            )
        }
        assertFailsWith<IllegalArgumentException> {
            BackupManager.parse(
                base(11).put("dailyLimits", JSONArray().put(limit("Food", "2026-12", 0.0))).toString(),
                null
            )
        }
        assertFailsWith<IllegalArgumentException> {
            BackupManager.parse(
                base(11).put("dailyLimits", JSONArray().put(limit("Food", "2026-12", 1_000_000_001.0))).toString(),
                null
            )
        }
    }
}
