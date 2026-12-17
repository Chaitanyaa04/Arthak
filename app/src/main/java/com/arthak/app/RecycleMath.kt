package com.arthak.app

/** Recycle-bin retention only. Normal ledger history is never auto-removed. */
object RecycleMath {
    const val KEEP_DAYS = 30
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    fun cutoff(nowMs: Long): Long = nowMs - KEEP_DAYS * DAY_MS
}
