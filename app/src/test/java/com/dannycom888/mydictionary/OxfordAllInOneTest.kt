package com.dannycom888.mydictionary

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * v1.0.6 acceptance gate: the REAL Oxford all-in-one package has TWO
 * .mdd data volumes — the base .mdd holds 4,480 image keys and ZERO
 * audio, while oxford-all-in-one.1.mdd holds all 285,518 audio keys.
 * Before the multi-volume fix the app opened only the base volume, so
 * every in-entry sound:// lookup missed.
 *
 * Expected values were verified independently with the Python
 * readmdict reader against the same files:
 *  - key "\audio\anybody__gb_1-59a0896f.ogg" exists ONLY in the .1
 *    volume: 2,900 bytes starting with "OggS".
 *  - key "\hkoup-assets\002c…\hkoup-sc-cars_photos_comp.jpg" in the
 *    base volume: 152,570 bytes, JPEG magic FF D8.
 *
 * Self-skips when the package (system property oxford.sample.dir) is
 * absent.
 */
class OxfordAllInOneTest {

    private lateinit var tempRoot: File
    private lateinit var handle: DictHandle

    @Before
    fun setUp() {
        val srcDir = File(System.getProperty("oxford.sample.dir") ?: "")
        assumeTrue(
            "oxford package not present, skipping",
            File(srcDir, "oxford-all-in-one.mdx").isFile &&
                File(srcDir, "oxford-all-in-one.mdd").isFile &&
                File(srcDir, "oxford-all-in-one.1.mdd").isFile,
        )
        tempRoot = Files.createTempDirectory("oxford-aio-test").toFile()
        val dictDir = File(tempRoot, "oxford-all-in-one").apply { mkdirs() }
        for (name in listOf(
            "oxford-all-in-one.mdx",
            "oxford-all-in-one.mdd",
            "oxford-all-in-one.1.mdd",
            "oxford-all-in-one.css",
        )) {
            Files.createSymbolicLink(
                File(dictDir, name).toPath(),
                File(srcDir, name).toPath(),
            )
        }
        val sets = FileDictFileSet.scan(tempRoot)
        assertEquals(1, sets.size)
        handle = DictHandle(sets[0])
    }

    @After
    fun tearDown() {
        if (::tempRoot.isInitialized) tempRoot.deleteRecursively()
    }

    @Test
    fun bothMddVolumesAreOpened() {
        assertEquals(2, handle.mddReaders.size)
    }

    @Test
    fun audioResolvesFromSecondVolume() {
        val bytes = handle.resource("sound://audio/anybody__gb_1-59a0896f.ogg")
        assertNotNull("audio key lives only in the .1 volume and must resolve", bytes)
        assertEquals(2900, bytes!!.size)
        assertEquals("OggS", String(bytes.copyOfRange(0, 4), Charsets.US_ASCII))
    }

    @Test
    fun imageStillResolvesFromBaseVolume() {
        val key = "\\hkoup-assets\\002c099780b8aa4c46a6da9778c03df784a7be18ed865ef88c718183e2661075" +
            "\\hkoup-sc-cars_photos_comp.jpg"
        val bytes = handle.resource(key)
        assertNotNull("base-volume image must not be shadowed by the .1 volume", bytes)
        assertEquals(152570, bytes!!.size)
        assertTrue(bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte())
    }
}
