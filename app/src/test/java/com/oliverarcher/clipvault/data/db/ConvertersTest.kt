package com.oliverarcher.clipvault.data.db

import org.junit.Assert.assertEquals
import org.junit.Test

class ConvertersTest {

    private val converters = Converters()

    @Test
    fun tagsWithEnglishComma_arePreservedAsSingleTag() {
        val tags = listOf("a,b", "Hello, World", "中文标签")
        val encoded = converters.tagsToString(tags)
        val decoded = converters.stringToTags(encoded)
        assertEquals(tags, decoded)
    }

    @Test
    fun emptyList_roundTripsAsEmptyStringAndEmptyList() {
        val encoded = converters.tagsToString(emptyList())
        assertEquals("", encoded)
        assertEquals(emptyList<String>(), converters.stringToTags(encoded))
    }
}
