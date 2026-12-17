package com.arthak.app

/**
 * Local, additive encoding for payment-app -> account links.
 * One app can pay from several accounts (for example a credit card, a bank account
 * and a UPI wallet inside the same app), so the value is a set of account ids.
 * Old single-account data still migrates in AppPrefs.
 */
object AppLinks {
    fun encode(links: Map<String, Set<Long>>): String =
        links.entries
            .sortedBy { it.key }
            .mapNotNull { entry ->
                val ids = entry.value.filter { it > 0L }.distinct().sorted().joinToString(",")
                if (ids.isEmpty()) null else "${entry.key}=$ids"
            }
            .joinToString(";")

    fun decode(raw: String?): Map<String, Set<Long>> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split(";").mapNotNull { part ->
            val at = part.indexOf('=')
            if (at <= 0 || at == part.lastIndex) return@mapNotNull null
            val pkg = part.substring(0, at).trim()
            val ids = part.substring(at + 1).split(',')
                .mapNotNull { it.trim().toLongOrNull()?.takeIf { id -> id > 0L } }
                .toSet()
            if (pkg.isEmpty() || ids.isEmpty()) null else pkg to ids
        }.toMap()
    }
}
