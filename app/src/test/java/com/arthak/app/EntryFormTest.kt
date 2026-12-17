package com.arthak.app

import kotlin.test.Test
import kotlin.test.assertEquals

class EntryFormTest {

    @Test
    fun eachEntryViewKeepsItsOwnLayout() {
        val income = EntryForm.defaultFor("INCOME")
        val changed = EntryForm.setDivider(income, 1)
        val all = mapOf(
            "EXPENSE" to EntryForm.defaultFor("EXPENSE"),
            "INCOME" to changed,
            "TRANSFER" to EntryForm.defaultFor("TRANSFER")
        )
        val back = EntryForm.decodeAll(EntryForm.encodeAll(all))
        assertEquals(EntryForm.dividerIndex(changed), EntryForm.dividerIndex(back.getValue("INCOME")))
        assertEquals(EntryForm.dividerIndex(EntryForm.defaultFor("EXPENSE")),
            EntryForm.dividerIndex(back.getValue("EXPENSE")))
        val fresh = EntryForm.decodeAll(null)
        assertEquals(EntryForm.dividerIndex(EntryForm.defaultFor("TRANSFER")),
            EntryForm.dividerIndex(fresh.getValue("TRANSFER")))
    }

    @Test
    fun dividerChangesWhatStaysOnTheMainSheet() {
        val moved = EntryForm.setDivider(EntryForm.defaultFor("EXPENSE"), 3)
        assertEquals(3, EntryForm.dividerIndex(moved))
        assertEquals(EntryPlacement.SHOW, EntryForm.placement(moved, EntryForm.HEAD))
        assertEquals(EntryPlacement.MORE, EntryForm.placement(moved, EntryForm.MERCHANT))
    }

    @Test
    fun hiddenFieldReturnsToItsSideOfTheDivider() {
        val before = EntryForm.defaultFor("EXPENSE")
        val hidden = EntryForm.toggleHide(before, EntryForm.TAG)
        assertEquals(EntryPlacement.HIDE, EntryForm.placement(hidden, EntryForm.TAG))
        assertEquals(EntryPlacement.MORE, EntryForm.placement(EntryForm.toggleHide(hidden, EntryForm.TAG), EntryForm.TAG))
    }
}
