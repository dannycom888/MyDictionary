package com.dannycom888.mydictionary

import com.dannycom888.mydictionary.mdict.FileByteSource
import com.dannycom888.mydictionary.mdict.MDictReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Regression test for the v1.0.2 second-level-lookup crash: ONE shared
 * reader (as cached globally by Library) hammered by many threads at
 * once — the exact situation when EntryActivity #1's WebView intercept
 * thread and EntryActivity #2's lookup thread read the same dictionary
 * concurrently. Every concurrent result must equal the single-threaded
 * baseline. Runs against the REAL Longman sample; self-skips without it.
 */
class ConcurrencyStressTest {

    private lateinit var file: File

    @Before
    fun openSample() {
        val path = System.getProperty("mdx.sample.path") ?: ""
        file = File(path)
        assumeTrue("sample not present, skipping", file.isFile)
    }

    @Test
    fun concurrentLookupsMatchSingleThreaded() {
        val reader = MDictReader(FileByteSource(file))

        // Single-threaded baselines.
        val words = listOf("HELP", "TAKE", "GOOD")
        val baselineLookup = words.associateWith { reader.lookup(it) }
        for ((w, html) in baselineLookup) {
            assertTrue("baseline lookup $w must exist", html != null)
        }
        val idxHelp = reader.indexOf("HELP")
        val idxTake = reader.indexOf("TAKE")
        val baselineRecordHelp = reader.recordBytes(idxHelp)
        val baselineRecordTake = reader.recordBytes(idxTake)
        val baselineSuggestions = reader.suggestions("hel", 10)
        val baselineResource = reader.resource("help")

        val threads = 8
        val iterations = 60 // 8 × 60 × ~5 ops ≈ 2,400 shared-reader ops
        val errors = ConcurrentLinkedQueue<String>()
        val pool = Executors.newFixedThreadPool(threads)
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(threads)
        repeat(threads) { t ->
            pool.execute {
                try {
                    startGate.await()
                    repeat(iterations) { i ->
                        val w = words[(t + i) % words.size]
                        val html = reader.lookup(w)
                        if (html != baselineLookup[w]) {
                            errors.add("lookup($w) mismatch t=$t i=$i")
                        }
                        val rec = reader.recordBytes(if (i % 2 == 0) idxHelp else idxTake)
                        val expected = if (i % 2 == 0) baselineRecordHelp else baselineRecordTake
                        if (!rec.contentEquals(expected)) {
                            errors.add("recordBytes mismatch t=$t i=$i")
                        }
                        if (reader.suggestions("hel", 10) != baselineSuggestions) {
                            errors.add("suggestions mismatch t=$t i=$i")
                        }
                        val res = reader.resource("help")
                        if (res?.size != baselineResource?.size ||
                            (res != null && baselineResource != null && !res.contentEquals(baselineResource))
                        ) {
                            errors.add("resource mismatch t=$t i=$i")
                        }
                    }
                } catch (th: Throwable) {
                    errors.add("thread $t threw: $th")
                } finally {
                    doneGate.countDown()
                }
            }
        }
        startGate.countDown()
        assertTrue("threads finished in time", doneGate.await(300, TimeUnit.SECONDS))
        pool.shutdownNow()
        if (errors.isNotEmpty()) {
            fail("concurrent reads diverged (${errors.size} errors), first: ${errors.peek()}")
        }
        assertEquals(19312, reader.entryCount)
        reader.close()
    }
}
