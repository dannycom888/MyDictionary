package com.dannycom888.mydictionary

import com.dannycom888.mydictionary.mdict.FileByteSource
import com.dannycom888.mydictionary.mdict.MDictReader
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Timing measurements on the REAL Longman sample (printed, not asserted —
 * the numbers go into BUILD-REPORT-v1.0.3.md):
 *  - cold: reader construction (full key-index parse) + first lookup
 *  - warm: repeated lookups on an open reader
 *  - simulated multi-dictionary: 4 readers on the same sample, looked up
 *    serially (old EntryActivity behaviour) vs in parallel (v1.0.3).
 */
class PerfBenchmarkTest {

    private lateinit var file: File

    @Before
    fun openSample() {
        val path = System.getProperty("mdx.sample.path") ?: ""
        file = File(path)
        assumeTrue("sample not present, skipping", file.isFile)
    }

    private fun ms(nanos: Long): String = String.format("%.1f", nanos / 1_000_000.0)

    @Test
    fun benchmarkColdWarmSerialParallel() {
        // Cold: parse + first lookup.
        var t0 = System.nanoTime()
        val cold = MDictReader(FileByteSource(file))
        val coldParseMs = System.nanoTime() - t0
        t0 = System.nanoTime()
        assertNotNull(cold.lookup("GOOD"))
        val coldLookupMs = System.nanoTime() - t0

        // Warm: 100 lookups cycling three words.
        val words = listOf("HELP", "TAKE", "GOOD")
        repeat(10) { cold.lookup(words[it % 3]) } // JIT warm-up
        t0 = System.nanoTime()
        repeat(100) { assertNotNull(cold.lookup(words[it % 3])) }
        val warm100Ms = System.nanoTime() - t0
        cold.close()

        // Simulated 4 dictionaries (4 independent readers on the sample).
        val readers = (1..4).map { MDictReader(FileByteSource(file)) }
        t0 = System.nanoTime()
        for (r in readers) assertNotNull(r.lookup("GOOD"))
        val serialMs = System.nanoTime() - t0

        val pool = Executors.newFixedThreadPool(4)
        t0 = System.nanoTime()
        val futures = readers.map { r -> pool.submit<String?> { r.lookup("GOOD") } }
        for (f in futures) assertNotNull(f.get(120, TimeUnit.SECONDS))
        val parallelMs = System.nanoTime() - t0
        pool.shutdownNow()
        readers.forEach { it.close() }

        println("PERF coldParseMs=${ms(coldParseMs)}")
        println("PERF coldFirstLookupMs=${ms(coldLookupMs)}")
        println("PERF warm100LookupsMs=${ms(warm100Ms)} avgPerLookupMs=${ms(warm100Ms / 100)}")
        println("PERF fourDictSerialMs=${ms(serialMs)}")
        println("PERF fourDictParallelMs=${ms(parallelMs)}")
    }
}
