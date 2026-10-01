package dev.ilgax.venus.client.ui.widget

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SearchFilterTest {
    @Test
    fun `empty query returns all items`() {
        val items = listOf("Alice", "Bob", "Charlie")
        assertEquals(items, SearchFilter.apply(items, "", { it }))
    }

    @Test
    fun `case-insensitive substring match`() {
        val items = listOf("Alice", "Bob", "Charlie")
        assertEquals(listOf("Alice"), SearchFilter.apply(items, "ali", { it }))
        assertEquals(listOf("Bob"), SearchFilter.apply(items, "OB", { it }))
    }

    @Test
    fun `matches handles whitespace`() {
        assertTrue(SearchFilter.matches("Alice", "  ali  "))
        assertTrue(SearchFilter.matches("Alice", ""))
    }

    @Test
    fun `apply on empty list returns empty`() {
        assertEquals(emptyList<String>(), SearchFilter.apply(emptyList(), "test", { it }))
    }
}
