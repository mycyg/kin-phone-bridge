package dev.kinbridge.ui

import org.junit.Assert.*
import org.junit.Test

class MemoryPagesTest {
    @Test fun sleepAppendsByOffsetAndSuppressesDuplicates() {
        fun KinUiState.page(n: Int) = withSection("memory/sleep/preview", payload(
            """{"examined":9,"archive_total":2,"offset":$n,"has_more":${n == 0},"archive_proposed":[{"original_id":"m$n","content":"rain$n"}]}"""
        ), 0, mapOf("offset" to n.toString()))
        val first = KinUiState().page(0)
        assertTrue(first.memory.tidyUp!!.hasMore)
        assertEquals(2, first.memory.tidyUp!!.archiveTotal)
        val last = first.page(1).page(1).memory.tidyUp!!
        assertEquals(listOf("rain0", "rain1"), last.letGo.map { it.text })
        assertFalse(last.hasMore)
    }

    @Test fun filtersPlaceholderAndFetchedContent() {
        val topics = KinUiState().withSection("memories/topics", payload(
            """{"topics":[{"title":" Topic "},{"title":"BASH"},{"title":"Rain"}]}"""
        ), 0)
        assertEquals(listOf("Rain"), topics.memory.topics.map { it.title })
        val state = topics.withSection("recall", payload(
            """{"memories":[{"text":"Fetched https://example.invalid/"},{"text":"rain"}]}"""
        ), 0, mapOf("query" to ""))
        assertEquals(listOf("rain"), state.memory.found.map { it.text })
    }
}
