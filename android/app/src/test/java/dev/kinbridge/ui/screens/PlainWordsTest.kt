package dev.kinbridge.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlainWordsTest {
    @Test fun whatMachinesWriteForEachOtherIsNotShown() {
        for (text in listOf("""{"a":1}""", "[1, 2]", "2026-12-30T04:12:00Z", "due_unconfirmed", "/Users/kin/notes/a.md", " ")) {
            assertFalse(text, text.isForPeople())
        }
    }

    @Test fun whatPeopleWriteIs() {
        for (text in listOf("因为你昨晚睡得晚", "Codex 等你点头", "12月28日", "和/或")) assertTrue(text, text.isForPeople())
    }
}
