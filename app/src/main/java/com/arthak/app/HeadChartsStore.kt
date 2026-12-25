package com.arthak.app

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** At most this many chart cards per head (or in Insights), and heads with saved charts. */
internal const val MAX_HEAD_CHARTS = 12
internal const val MAX_CHART_HEADS = 500
internal const val MAX_BACKUP_CHART_RECORDS = MAX_CHART_HEADS * MAX_HEAD_CHARTS

private val CHART_ID_REGEX = Regex("[A-Za-z0-9_-]{1,64}")

internal fun validChartId(id: String): Boolean = CHART_ID_REGEX.matches(id)

internal fun newHeadChartId(): String = UUID.randomUUID().toString()

private fun cleanHead(raw: String): String = HeadsMath.cleanName(raw)

/** Display/backup safe chart list: keeps order, drops invalid entries and duplicate ids. */
internal fun cleanHeadChartList(charts: List<HeadChart>): List<HeadChart> {
    val seen = HashSet<String>()
    val out = ArrayList<HeadChart>()
    for (chart in charts) {
        if (out.size >= MAX_HEAD_CHARTS) break
        if (!validChartId(chart.id) || !seen.add(chart.id)) continue
        out += chart
    }
    return out
}

/** Insights cards use the same shape as head cards but only global-friendly chart kinds. */
internal fun cleanInsightChartList(charts: List<HeadChart>): List<HeadChart> =
    cleanHeadChartList(charts.filter { isInsightChartType(it.type) })

/** Serialises the saved Insights chart cards (a flat array, separate from per-head cards). */
fun encodeInsightCharts(charts: List<HeadChart>): String {
    val arr = JSONArray()
    cleanInsightChartList(charts).forEach { chart ->
        arr.put(
            JSONObject()
                .put("id", chart.id)
                .put("type", chart.type.key)
                .put("period", chart.period.key)
        )
    }
    return arr.toString()
}

/** Tolerant reader for the saved Insights cards; corrupt or unknown entries are skipped. */
fun decodeInsightCharts(raw: String?): List<HeadChart> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        val seen = HashSet<String>()
        val out = ArrayList<HeadChart>()
        val end = minOf(arr.length(), MAX_HEAD_CHARTS)
        for (i in 0 until end) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "")
            if (!validChartId(id) || !seen.add(id)) continue
            val type = HeadChartType.fromKey(o.optString("type", "")) ?: continue
            if (!isInsightChartType(type)) continue
            val period = ChartPeriod.fromKey(o.optString("period", "")) ?: continue
            out += HeadChart(id, type, period)
        }
        out
    }.getOrDefault(emptyList())
}

/** Backup array entries for the Insights tab: id, type and period. */
fun insightChartsBackupArray(charts: List<HeadChart>): JSONArray {
    val arr = JSONArray()
    cleanInsightChartList(charts).forEach { chart ->
        arr.put(
            JSONObject()
                .put("id", chart.id)
                .put("type", chart.type.key)
                .put("period", chart.period.key)
        )
    }
    return arr
}

/** Strict validation for restored Insights cards. Unknown kinds are rejected like bad ids. */
internal fun parseBackupInsightCharts(arr: JSONArray): List<HeadChart> {
    require(arr.length() <= MAX_HEAD_CHARTS) { "Backup exceeds insight chart limits." }
    val seen = HashSet<String>()
    val out = ArrayList<HeadChart>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: throw IllegalArgumentException("Invalid insight chart.")
        val id = o.optString("id", "")
        require(validChartId(id)) { "Invalid insight chart id." }
        require(seen.add(id)) { "Duplicate insight chart in backup." }
        val type = HeadChartType.fromKey(o.optString("type", ""))
            ?: throw IllegalArgumentException("Invalid insight chart type.")
        require(isInsightChartType(type)) { "Invalid insight chart type." }
        val period = ChartPeriod.fromKey(o.optString("period", ""))
            ?: throw IllegalArgumentException("Invalid insight chart period.")
        out += HeadChart(id, type, period)
    }
    return out
}

/** Serialises the per-head chart cards for SharedPreferences. */
fun encodeHeadCharts(charts: Map<String, List<HeadChart>>): String {
    val root = JSONObject()
    var heads = 0
    for ((rawHead, list) in charts) {
        val head = cleanHead(rawHead)
        if (head.isEmpty()) continue
        val clean = cleanHeadChartList(list)
        if (clean.isEmpty()) continue
        val arr = JSONArray()
        clean.forEach { chart ->
            arr.put(
                JSONObject()
                    .put("id", chart.id)
                    .put("type", chart.type.key)
                    .put("period", chart.period.key)
            )
        }
        root.put(head, arr)
        heads++
        if (heads >= MAX_CHART_HEADS) break
    }
    return root.toString()
}

/** Reads saved charts tolerantly: corrupt entries or an unknown future value are skipped. */
fun decodeHeadCharts(raw: String?): Map<String, List<HeadChart>> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
        val root = JSONObject(raw)
        val out = LinkedHashMap<String, List<HeadChart>>()
        val keys = root.keys()
        while (keys.hasNext()) {
            if (out.size >= MAX_CHART_HEADS) break
            val head = cleanHead(keys.next())
            if (head.isEmpty()) continue
            val arr = root.optJSONArray(head) ?: continue
            val seen = HashSet<String>()
            val list = ArrayList<HeadChart>()
            val end = minOf(arr.length(), MAX_HEAD_CHARTS)
            for (i in 0 until end) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "")
                if (!validChartId(id) || !seen.add(id)) continue
                val type = HeadChartType.fromKey(o.optString("type", "")) ?: continue
                val period = ChartPeriod.fromKey(o.optString("period", "")) ?: continue
                list += HeadChart(id, type, period)
            }
            if (list.isNotEmpty()) out[head] = list
        }
        out
    }.getOrDefault(emptyMap())
}

/** Optional backup array entries: head, id, type and period come in the existing schema. */
fun chartsBackupArray(charts: Map<String, List<HeadChart>>): JSONArray {
    val arr = JSONArray()
    var total = 0
    for ((rawHead, list) in charts) {
        if (total >= MAX_BACKUP_CHART_RECORDS) break
        val head = cleanHead(rawHead)
        if (head.isEmpty()) continue
        for (chart in cleanHeadChartList(list)) {
            if (total >= MAX_BACKUP_CHART_RECORDS) break
            arr.put(
                JSONObject()
                    .put("head", head)
                    .put("id", chart.id)
                    .put("type", chart.type.key)
                    .put("period", chart.period.key)
            )
            total++
        }
    }
    return arr
}

/** Strict validation for backup restore. Unknown heads are dropped like other ledger links. */
internal fun parseBackupCharts(
    arr: JSONArray,
    expenseHeads: Set<String>? = null
): Map<String, List<HeadChart>> {
    require(arr.length() <= MAX_BACKUP_CHART_RECORDS) { "Backup exceeds chart limits." }
    val out = LinkedHashMap<String, MutableList<HeadChart>>()
    val seen = HashSet<Pair<String, String>>()
    for (i in 0 until arr.length()) {
        val o = arr.getJSONObject(i)
        val head = cleanHead(o.getString("head"))
        require(head.isNotEmpty()) { "Invalid chart head." }
        val id = o.getString("id")
        require(validChartId(id)) { "Invalid chart id." }
        val type = HeadChartType.fromKey(o.getString("type"))
            ?: throw IllegalArgumentException("Invalid chart type.")
        val period = ChartPeriod.fromKey(o.getString("period"))
            ?: throw IllegalArgumentException("Invalid chart period.")
        if (expenseHeads != null && head !in expenseHeads) continue
        require(seen.add(head to id)) { "Duplicate chart card in backup." }
        val list = out.getOrPut(head) { ArrayList() }
        require(list.size < MAX_HEAD_CHARTS) { "Too many charts for one head in backup." }
        list += HeadChart(id, type, period)
        require(out.size <= MAX_CHART_HEADS) { "Too many chart heads in backup." }
    }
    return out.mapValues { it.value.toList() }
}
