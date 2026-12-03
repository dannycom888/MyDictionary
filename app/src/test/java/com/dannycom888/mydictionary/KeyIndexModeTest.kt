package com.dannycom888.mydictionary

import com.dannycom888.mydictionary.mdict.FileByteSource
import com.dannycom888.mydictionary.mdict.MDictReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * v1.0.8 memory fix, search-mode equivalence: MDictReader builds the
 * sorted permutation ONLY when a file's keys are not already in
 * non-decreasing uppercase order. Both modes must return identical
 * indexOf/suggestions results.
 *
 *  - Sorted mode: the real Longman sample (0 uppercase inversions,
 *    verified with the independent Python reader).
 *  - Permutation mode: the real Oxford all-in-one package — its MDX
 *    has 290 uppercase inversions and the .1.mdd audio volume is
 *    ordered by lowercase keys (42k inversions), both verified with
 *    the Python reader.
 *
 * The measurement test prints (does not assert) retained key-array
 * sizes for the report; reflection is used so production code keeps
 * its fields private.
 */
class KeyIndexModeTest {

    // ---- pure sorted-check ----

    @Test
    fun sortedCheckEmptyAndSingle() {
        assertTrue(MDictReader.isSortedNonDecreasing(emptyArray()))
        assertTrue(MDictReader.isSortedNonDecreasing(arrayOf("A")))
    }

    @Test
    fun sortedCheckAcceptsNonDecreasingWithDuplicates() {
        assertTrue(MDictReader.isSortedNonDecreasing(arrayOf("A", "A", "B", "B", "C")))
        assertTrue(MDictReader.isSortedNonDecreasing(arrayOf("APPLE", "APPLE", "APPLE")))
    }

    @Test
    fun sortedCheckRejectsInversionsAnywhere() {
        assertFalse(MDictReader.isSortedNonDecreasing(arrayOf("B", "A")))
        assertFalse(MDictReader.isSortedNonDecreasing(arrayOf("A", "C", "B", "D")))
        assertFalse(MDictReader.isSortedNonDecreasing(arrayOf("A", "B", "C", "A")))
        // The Oxford case: ordered by lowercase form, inverted once uppercased.
        assertFalse(MDictReader.isSortedNonDecreasing(arrayOf("ZEBRA", "APPLE")))
    }

    // ---- sorted mode: Longman sample ----

    private fun longmanReader(): MDictReader {
        val path = System.getProperty("mdx.sample.path") ?: ""
        val file = File(path)
        assumeTrue("sample not present, skipping", file.isFile)
        return MDictReader(FileByteSource(file))
    }

    @Test
    fun longmanUsesSortedModeNoPermutation() {
        val reader = longmanReader()
        assertFalse(
            "Longman keys are uppercase-sorted; permutation must be skipped",
            reader.usesKeyPermutation,
        )
        reader.close()
    }

    @Test
    fun longmanIndexOfMatchesBruteForce() {
        val reader = longmanReader()
        val words = reader.headwords()
        for (w in listOf("HELP", "help", "TAKE", "GOOD", "have", "actor", "(a) likely story")) {
            val expected = words.indexOfFirst { it.equals(w, ignoreCase = true) }
            assertEquals("indexOf($w)", expected, reader.indexOf(w))
        }
        assertEquals(-1, reader.indexOf("zzzznotaword"))
        reader.close()
    }

    @Test
    fun longmanSuggestionsMatchBruteForce() {
        val reader = longmanReader()
        val words = reader.headwords()
        for (p in listOf("hel", "ta", "goo", "have")) {
            val expected = words.filter { it.uppercase().startsWith(p.uppercase()) }.take(30)
            assertEquals("suggestions($p)", expected, reader.suggestions(p, 30))
        }
        reader.close()
    }

    // ---- permutation mode: Oxford all-in-one ----

    private fun oxfordDir(): File {
        val dir = File(System.getProperty("oxford.sample.dir") ?: "")
        assumeTrue(
            "oxford package not present, skipping",
            File(dir, "oxford-all-in-one.mdx").isFile &&
                File(dir, "oxford-all-in-one.1.mdd").isFile,
        )
        return dir
    }

    @Test
    fun oxfordAudioVolumeUsesPermutationAndFindsKeys() {
        val dir = oxfordDir()
        val reader = MDictReader(
            FileByteSource(File(dir, "oxford-all-in-one.1.mdd")), isMdd = true,
        )
        assertEquals(285518, reader.entryCount)
        assertTrue(
            "audio volume keys are lowercase-ordered; permutation is required",
            reader.usesKeyPermutation,
        )
        val key = "\\audio\\anybody__gb_1-59a0896f.ogg"
        val idx = reader.indexOf(key)
        assertTrue("indexOf must find the audio key", idx >= 0)
        assertEquals(key, reader.headwords()[idx])
        assertEquals(-1, reader.indexOf("\\audio\\zzzznotakey.ogg"))

        val sugg = reader.suggestions("\\audio\\anybody", 30)
        assertTrue(sugg.isNotEmpty())
        assertTrue(sugg.all { it.uppercase().startsWith("\\AUDIO\\ANYBODY") })
        assertTrue(sugg.contains(key))

        val bytes = reader.resource("sound://audio/anybody__gb_1-59a0896f.ogg")
        assertNotNull(bytes)
        assertEquals(2900, bytes!!.size)
        assertEquals("OggS", String(bytes.copyOfRange(0, 4), Charsets.US_ASCII))
        reader.close()
    }

    @Test
    fun oxfordMdxUsesPermutationAndMatchesBruteForce() {
        val dir = oxfordDir()
        val reader = MDictReader(FileByteSource(File(dir, "oxford-all-in-one.mdx")))
        assertEquals(598930, reader.entryCount)
        assertTrue(
            "Oxford MDX has uppercase inversions; permutation is required",
            reader.usesKeyPermutation,
        )
        val words = reader.headwords()
        for (w in listOf("anybody", "Anybody", "good", "check out", "#MeToo")) {
            val idx = reader.indexOf(w)
            assertTrue("indexOf($w) must hit", idx >= 0)
            assertTrue(words[idx].equals(w, ignoreCase = true))
        }
        assertEquals(-1, reader.indexOf("zzzznotaword"))
        // Suggestions as a SET must equal the brute-force prefix filter
        // (order differs between modes by design; membership must not).
        val p = "anybod"
        val expected = words.filter { it.uppercase().startsWith(p.uppercase()) }.toSet()
        assertEquals(expected, reader.suggestions(p, 100000).toSet())
        reader.close()
    }

    // ---- measurements for the build report (printed, not asserted) ----

    @Suppress("UNCHECKED_CAST")
    private fun <T> field(reader: MDictReader, name: String): T {
        val f = MDictReader::class.java.getDeclaredField(name)
        f.isAccessible = true
        return f.get(reader) as T
    }

    private fun printMeasurements(label: String, reader: MDictReader) {
        val texts = field<Array<String>>(reader, "keyTexts")
        val upper = field<Array<String>>(reader, "keyUpper")
        val perm = field<IntArray?>(reader, "sortedIdx")
        var shared = 0
        var upperExtraChars = 0L
        var textChars = 0L
        for (i in texts.indices) {
            textChars += texts[i].length
            if (upper[i] === texts[i]) shared++ else upperExtraChars += upper[i].length
        }
        println(
            "MEASURE $label entries=${texts.size} permutation=${perm != null} " +
                "sortedIdxBytes=${(perm?.size ?: 0) * 4} sharedInstances=$shared/${texts.size} " +
                "keyTextChars=$textChars keyUpperExtraChars=$upperExtraChars",
        )
    }

    @Test
    fun measureRetainedKeyArrays() {
        val longman = longmanReader()
        printMeasurements("LongmanMDX", longman)
        longman.close()

        val dir = oxfordDir()
        val mdx = MDictReader(FileByteSource(File(dir, "oxford-all-in-one.mdx")))
        printMeasurements("OxfordMDX", mdx)
        mdx.close()
        val mdd1 = MDictReader(
            FileByteSource(File(dir, "oxford-all-in-one.1.mdd")), isMdd = true,
        )
        printMeasurements("OxfordAudioMdd", mdd1)
        mdd1.close()
    }
}
