package com.dannycom888.mydictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LookupTextTest {

    @Test
    fun nullInputYieldsNull() {
        assertNull(LookupText.sanitize(null))
    }

    @Test
    fun blankInputYieldsNull() {
        assertNull(LookupText.sanitize(""))
        assertNull(LookupText.sanitize("   "))
        assertNull(LookupText.sanitize(" \t\n "))
    }

    @Test
    fun plainWordPassesThrough() {
        assertEquals("hello", LookupText.sanitize("hello"))
        assertEquals("你好", LookupText.sanitize("你好"))
    }

    @Test
    fun surroundingWhitespaceIsTrimmed() {
        assertEquals("take off", LookupText.sanitize("  take off  "))
        assertEquals("word", LookupText.sanitize("\nword\t"))
    }

    @Test
    fun innerWhitespaceIsKept() {
        assertEquals("a  b", LookupText.sanitize("a  b"))
    }

    @Test
    fun acceptsCharSequence() {
        val cs: CharSequence = StringBuilder("  serendipity ")
        assertEquals("serendipity", LookupText.sanitize(cs))
    }

    @Test
    fun longTextIsCappedAtMax() {
        val long = "x".repeat(LookupText.MAX_QUERY_CHARS + 500)
        val out = LookupText.sanitize(long)
        assertEquals(LookupText.MAX_QUERY_CHARS, out!!.length)
        assertEquals(long.take(LookupText.MAX_QUERY_CHARS), out)
    }

    @Test
    fun exactlyMaxLengthIsKeptWhole() {
        val exact = "y".repeat(LookupText.MAX_QUERY_CHARS)
        assertEquals(exact, LookupText.sanitize(exact))
    }

    @Test
    fun trimHappensBeforeCap() {
        // Padding must not eat into the character budget.
        val core = "z".repeat(LookupText.MAX_QUERY_CHARS)
        assertEquals(core, LookupText.sanitize("   $core   "))
    }
}
