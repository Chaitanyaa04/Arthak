package com.arthak.app

import kotlin.test.Test
import kotlin.test.assertEquals

class RecycleMathTest {
    @Test
    fun retentionWindowIsThirtyDays() {
        val now = 1_800_000_000_000L
        assertEquals(now - 30L * 24L * 60L * 60L * 1000L, RecycleMath.cutoff(now))
    }
}
