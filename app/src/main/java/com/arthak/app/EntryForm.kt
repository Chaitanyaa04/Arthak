package com.arthak.app

/** User-controlled layout of the transaction entry sheet. Stored locally; no network. */
enum class EntryPlacement { SHOW, MORE, HIDE }

data class EntryLayout(
    val order: List<String> = EntryForm.DEFAULT_ORDER,
    val modes: Map<String, EntryPlacement> = EntryForm.DEFAULT_MODES
)

object EntryForm {
    const val TITLE = "TITLE"
    const val AMOUNT = "AMOUNT"
    const val HEAD = "HEAD"
    const val MERCHANT = "MERCHANT"
    const val ACCOUNT = "ACCOUNT"
    const val FOR = "FOR"
    const val TAG = "TAG"
    const val DATE = "DATE"
    const val EXCLUDE = "EXCLUDE"
    const val REPEAT = "REPEAT"

    val FIELDS: List<Pair<String, String>> = listOf(
        TITLE to "Title", AMOUNT to "Amount", HEAD to "Head / category",
        MERCHANT to "Merchant", ACCOUNT to "Account", FOR to "Split & people",
        TAG to "Tag", DATE to "Date", EXCLUDE to "Exclude from budget", REPEAT to "Repeat"
    )

    /** The three entry views each keep their own field layout. */
    val TYPES: List<String> = listOf("EXPENSE", "INCOME", "TRANSFER")

    /** The order you asked for: amount and head stay near the top, detail fields fall under More. */
    val DEFAULT_ORDER: List<String> = FIELDS.map { it.first }
    val DEFAULT_MODES: Map<String, EntryPlacement> = mapOf(
        TITLE to EntryPlacement.SHOW, AMOUNT to EntryPlacement.SHOW, HEAD to EntryPlacement.SHOW,
        MERCHANT to EntryPlacement.SHOW, ACCOUNT to EntryPlacement.SHOW,
        FOR to EntryPlacement.MORE, TAG to EntryPlacement.MORE, DATE to EntryPlacement.MORE,
        EXCLUDE to EntryPlacement.MORE, REPEAT to EntryPlacement.MORE
    )

    /** Income starts with the account; fields that cannot apply to income stay hidden. */
    private val INCOME_ORDER = listOf(
        TITLE, AMOUNT, ACCOUNT, HEAD, DATE, MERCHANT, TAG, REPEAT, FOR, EXCLUDE
    )
    private val INCOME_MODES = mapOf(
        TITLE to EntryPlacement.SHOW, AMOUNT to EntryPlacement.SHOW,
        ACCOUNT to EntryPlacement.SHOW, HEAD to EntryPlacement.SHOW,
        DATE to EntryPlacement.MORE, MERCHANT to EntryPlacement.MORE,
        TAG to EntryPlacement.MORE, REPEAT to EntryPlacement.MORE,
        FOR to EntryPlacement.HIDE, EXCLUDE to EntryPlacement.HIDE
    )

    /** A transfer only needs money, accounts, date and an optional note. */
    private val TRANSFER_ORDER = listOf(
        AMOUNT, ACCOUNT, DATE, TITLE, REPEAT, HEAD, MERCHANT, FOR, TAG, EXCLUDE
    )
    private val TRANSFER_MODES = mapOf(
        AMOUNT to EntryPlacement.SHOW, ACCOUNT to EntryPlacement.SHOW,
        DATE to EntryPlacement.MORE, TITLE to EntryPlacement.MORE, REPEAT to EntryPlacement.MORE,
        HEAD to EntryPlacement.HIDE, MERCHANT to EntryPlacement.HIDE, FOR to EntryPlacement.HIDE,
        TAG to EntryPlacement.HIDE, EXCLUDE to EntryPlacement.HIDE
    )

    fun defaultFor(type: String): EntryLayout = when (type) {
        "INCOME" -> EntryLayout(INCOME_ORDER, INCOME_MODES)
        "TRANSFER" -> EntryLayout(TRANSFER_ORDER, TRANSFER_MODES)
        else -> EntryLayout()
    }

    /** One field layout: `ORDER:…;SHOW:…;MORE:…;HIDE:…` (kept readable in backups). */
    fun encode(layout: EntryLayout): String {
        val order = layout.order.filter { it in DEFAULT_ORDER }.distinct() +
            DEFAULT_ORDER.filter { it !in layout.order }
        fun group(p: EntryPlacement) = order.filter { placement(layout, it) == p }.joinToString(",")
        return listOf(
            "ORDER:${order.joinToString(",")}",
            "SHOW:${group(EntryPlacement.SHOW)}",
            "MORE:${group(EntryPlacement.MORE)}",
            "HIDE:${group(EntryPlacement.HIDE)}"
        ).joinToString(";")
    }

    /** All three views: `EXPENSE=<layout>|INCOME=<layout>|TRANSFER=<layout>`. */
    fun encodeAll(layouts: Map<String, EntryLayout>): String =
        TYPES.joinToString("|") { "$it=${encode(layouts[it] ?: defaultFor(it))}" }

    /** Old installs have one shared layout; new installs get one layout per entry view. */
    fun decodeAll(raw: String?, legacy: EntryLayout? = null): Map<String, EntryLayout> {
        val parts = raw?.split('|')?.mapNotNull { part ->
            val at = part.indexOf('=')
            if (at < 0) null else part.substring(0, at) to part.substring(at + 1)
        }?.toMap().orEmpty()
        return TYPES.associateWith { type ->
            val payload = parts[type]
            if (payload.isNullOrBlank()) legacy ?: defaultFor(type) else decode(payload)
        }
    }

    fun decode(raw: String?): EntryLayout {
        if (raw.isNullOrBlank()) return EntryLayout()
        val parts = raw.split(';').associate { part ->
            val at = part.indexOf(':')
            if (at < 0) "" to emptyList() else part.substring(0, at) to
                part.substring(at + 1).split(',').filter { it.isNotBlank() }
        }
        val storedOrder = parts["ORDER"].orEmpty().filter { it in DEFAULT_ORDER }
        val order = (storedOrder + DEFAULT_ORDER.filterNot { storedOrder.contains(it) }).distinct()
        val modes = DEFAULT_MODES.toMutableMap()
        listOf(EntryPlacement.SHOW, EntryPlacement.MORE, EntryPlacement.HIDE).forEach { p ->
            parts[p.name].orEmpty().forEach { key ->
                if (key in DEFAULT_MODES) modes[key] = p
            }
        }
        // Amount is the one field the sheet cannot work without.
        modes[AMOUNT] = EntryPlacement.SHOW
        return EntryLayout(order, modes)
    }

    fun label(key: String): String = FIELDS.firstOrNull { it.first == key }?.second ?: key

    fun placement(layout: EntryLayout, key: String): EntryPlacement =
        layout.modes[key] ?: DEFAULT_MODES[key] ?: EntryPlacement.SHOW

    /** Fields before the divider stay on the main sheet; the rest open under “More details”. */
    fun dividerIndex(layout: EntryLayout): Int {
        val first = layout.order.indexOfFirst { placement(layout, it) != EntryPlacement.SHOW }
        return if (first < 0) layout.order.size else first
    }

    /** Move the divider to `index` visible fields; hidden fields behind it stay hidden. */
    fun setDivider(layout: EntryLayout, index: Int): EntryLayout {
        val at = index.coerceIn(0, layout.order.size)
        val modes = layout.modes.toMutableMap()
        layout.order.forEachIndexed { i, key ->
            if (key == AMOUNT) modes[key] = EntryPlacement.SHOW
            else modes[key] = when {
                i < at -> EntryPlacement.SHOW
                modes[key] == EntryPlacement.HIDE -> EntryPlacement.HIDE
                else -> EntryPlacement.MORE
            }
        }
        return layout.copy(modes = modes)
    }

    /** Hide switch: restore a field to its side of the divider, or tuck it away. */
    fun toggleHide(layout: EntryLayout, key: String): EntryLayout {
        if (key == AMOUNT) return layout
        val hidden = placement(layout, key) == EntryPlacement.HIDE
        val restored = if (layout.order.indexOf(key) < dividerIndex(layout))
            EntryPlacement.SHOW else EntryPlacement.MORE
        return layout.copy(modes = layout.modes + (key to if (hidden) restored else EntryPlacement.HIDE))
    }

    fun move(layout: EntryLayout, key: String, steps: Int): EntryLayout {
        val from = layout.order.indexOf(key)
        if (from < 0 || layout.order.size < 2) return layout
        val to = (from + steps).coerceIn(0, layout.order.lastIndex)
        if (from == to) return layout
        val next = layout.order.toMutableList().also { it.add(to, it.removeAt(from)) }
        return layout.copy(order = next)
    }

    fun place(layout: EntryLayout, key: String, placement: EntryPlacement): EntryLayout =
        if (key == AMOUNT) layout else layout.copy(modes = layout.modes + (key to placement))
}
