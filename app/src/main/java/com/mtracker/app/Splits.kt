package com.mtracker.app

import org.json.JSONArray
import org.json.JSONObject
import kotlin.isFinite

/**
 * Split metadata lives inside the existing `items` JSON column, so old backups and
 * installed databases keep working without a migration. Bill lines use "i"/"a"; this uses "s".
 *
 * oneRow marks the new model: one expense carries the whole bill and every share.
 * noteOnly keeps people attached for memory without creating any debt.
 * supersedes records an older group already folded into this row, so its recycled
 * sibling rows can never be restored again and double-count money or balances.
 * Old rows have none of these fields and stay on the original per-person-row model.
 */
data class SplitInfo(
    val groupId: Long,
    val shares: Map<Long, Double>,
    val noteOnly: Boolean = false,
    val oneRow: Boolean = false,
    val supersedes: Long = 0L
)

fun parseSplit(json: String): SplitInfo? {
    return try {
        val s = JSONObject(json).optJSONObject("s") ?: return null
        val groupId = s.optLong("g", 0L)
        if (groupId == 0L) return null
        val noteOnly = s.optBoolean("n", false)
        val oneRow = s.optBoolean("o", false)
        val supersedes = s.optLong("f", 0L)
        // One bad share must not hide the whole group: edit/delete still find every sibling row.
        val shares = buildMap<Long, Double> {
            s.optJSONArray("p")?.let { rows ->
                for (i in 0 until rows.length()) runCatching {
                    val row = rows.getJSONArray(i)
                    val id = row.getLong(0)
                    val amount = row.getDouble(1)
                    if (id != 0L && amount.isFinite() && amount >= 0.0) put(id, amount)
                }
            }
        }
        SplitInfo(groupId, shares, noteOnly, oneRow, supersedes)
    } catch (_: Exception) {
        null
    }
}

/** Group id is read on its own so a damaged share list cannot orphan sibling rows. */
fun splitGroupId(json: String): Long = try {
    JSONObject(json).optJSONObject("s")?.optLong("g", 0L) ?: 0L
} catch (_: Exception) {
    0L
}

/** Adds or removes split metadata without losing an itemised bill breakdown. */
fun attachSplit(json: String, split: SplitInfo?): String {
    val o = try {
        if (json.isBlank()) JSONObject() else JSONObject(json)
    } catch (_: Exception) {
        JSONObject()
    }
    if (split == null) o.remove("s") else {
        val rows = JSONArray()
        split.shares.toSortedMap().forEach { (id, amount) -> rows.put(JSONArray().put(id).put(amount)) }
        val node = JSONObject().put("g", split.groupId).put("p", rows)
        if (split.noteOnly) node.put("n", true)   // absent on old data, so it stays a normal split
        if (split.oneRow) node.put("o", true)     // absent on old data, so old rows keep their own maths
        if (split.supersedes != 0L) node.put("f", split.supersedes)
        o.put("s", node)
    }
    return if (o.length() == 0) "" else o.toString()
}

/**
 * Income can name the people behind it without ever creating a due. The ids live beside any
 * split data in `items`, so old backups and installed databases keep working with no migration.
 */
fun incomePeople(json: String): List<Long> = try {
    val rows = JSONObject(json).optJSONArray("ip")
    if (rows == null) emptyList() else buildList {
        for (i in 0 until rows.length()) {
            runCatching { rows.getLong(i) }.getOrNull()?.takeIf { it != 0L }?.let { add(it) }
        }
    }.distinct()
} catch (_: Exception) {
    emptyList()
}

fun attachIncomePeople(json: String, ids: Collection<Long>): String {
    val o = try {
        if (json.isBlank()) JSONObject() else JSONObject(json)
    } catch (_: Exception) {
        JSONObject()
    }
    val clean = ids.filter { it != 0L }.distinct()
    if (clean.isEmpty()) o.remove("ip") else {
        val rows = JSONArray()
        clean.forEach { rows.put(it) }
        o.put("ip", rows)
    }
    return if (o.length() == 0) "" else o.toString()
}

/** Removing a person must also unlink them from income rows, never just from personId. */
fun detachIncomePerson(json: String, id: Long): String =
    attachIncomePeople(json, incomePeople(json).filter { it != id })
