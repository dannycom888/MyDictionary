package com.dannycom888.mydictionary

import com.dannycom888.mydictionary.mdict.FileByteSource
import com.dannycom888.mydictionary.mdict.MDictReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Runs against the user's REAL Longman Language Activator sample
 * (Encrypted="2") when it exists at mdx.sample.path; self-skips otherwise.
 * Expected values come from the independent Python verification
 * (~/workspace/my-dictionary/verify/REPORT.md).
 */
class MDictReaderTest {

    private lateinit var reader: MDictReader

    @Before
    fun openSample() {
        val path = System.getProperty("mdx.sample.path") ?: ""
        val file = File(path)
        assumeTrue("sample not present, skipping", file.isFile)
        reader = MDictReader(FileByteSource(file))
    }

    @Test
    fun headerParsed() {
        assertEquals("2.0", reader.header["GeneratedByEngineVersion"])
        assertEquals("UTF-8", reader.header["Encoding"])
        assertEquals("2", reader.header["Encrypted"])
        // Title is a placeholder — the app must use folder/file names instead.
        assertEquals("Title (No HTML code allowed)", reader.header["Title"])
    }

    @Test
    fun headwordCountMatchesPythonVerification() {
        assertEquals(19312, reader.entryCount)
        assertEquals(19312, reader.headwords().size)
    }

    @Test
    fun firstHeadwords() {
        assertEquals("(a) likely story", reader.headwords()[0])
        assertEquals("(it) beats me", reader.headwords()[1])
    }

    @Test
    fun lookupHelpReturnsRealEntry() {
        val html = reader.lookup("HELP")
        assertNotNull(html)
        assertTrue(html!!.length > 60_000)
        assertTrue(html.contains("to help someone"))
        assertTrue(html.contains("LLA.CSS"))
    }

    @Test
    fun lookupIsCaseInsensitive() {
        assertNotNull(reader.lookup("help"))
        assertNotNull(reader.lookup("Help"))
        assertNotNull(reader.lookup("TAKE"))
        assertNotNull(reader.lookup("GOOD"))
    }

    @Test
    fun suggestionsPrefix() {
        val s = reader.suggestions("hel", 10)
        assertTrue(s.isNotEmpty())
        assertTrue(s.all { it.uppercase().startsWith("HEL") })
    }

    @Test
    fun missingWordReturnsNull() {
        assertEquals(null, reader.lookup("zzzznotaword"))
    }
}
