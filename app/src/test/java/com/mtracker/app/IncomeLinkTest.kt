package com.mtracker.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IncomeLinkTest {
    @Test
    fun incomeLinksRoundTripWithoutBecomingASplit() {
        val json = attachIncomePeople("", listOf(4L, 7L, 4L))
        assertEquals(listOf(4L, 7L), incomePeople(json))
        // A split needs a group id; income links must never look like one.
        assertNull(parseSplit(json))
        assertEquals(0L, splitGroupId(json))
    }

    @Test
    fun incomeLinksSurviveAlongsideSplitOrBillMetadata() {
        val withSplit = attachSplit("", SplitInfo(21, mapOf(4L to 25.0), oneRow = true))
        val both = attachIncomePeople(withSplit, listOf(4L, 7L))
        assertEquals(21L, parseSplit(both)?.groupId)
        assertEquals(listOf(4L, 7L), incomePeople(both))
    }

    @Test
    fun detachingAPersonRemovesOnlyThatLink() {
        val both = attachIncomePeople("", listOf(4L, 7L))
        assertEquals(listOf(7L), incomePeople(detachIncomePerson(both, 4L)))
        assertTrue(detachIncomePerson(attachIncomePeople("", listOf(4L)), 4L).isEmpty())
    }

    @Test
    fun damagedJsonNeverCrashesAndClearsCleanly() {
        assertTrue(incomePeople("not json").isEmpty())
        assertEquals("", attachIncomePeople("", emptyList()))
    }
}
