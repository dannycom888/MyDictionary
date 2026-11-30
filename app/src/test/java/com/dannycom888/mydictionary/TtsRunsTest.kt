package com.dannycom888.mydictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Language-run splitting for 「朗读选中」 TTS. */
class TtsRunsTest {

    @Test
    fun mixedEnglishThenChinese() {
        val runs = TtsRuns.split("Did you have a good weekend? 你周末过得好吗？")
        assertEquals(2, runs.size)
        assertFalse(runs[0].cjk)
        assertEquals("Did you have a good weekend?", runs[0].text.trim())
        assertTrue(runs[1].cjk)
        assertEquals("你周末过得好吗？", runs[1].text.trim())
    }

    @Test
    fun chineseThenEnglish() {
        val runs = TtsRuns.split("这本书是 the best book。这是好书。")
        assertEquals(3, runs.size)
        assertTrue(runs[0].cjk)
        assertEquals("这本书是", runs[0].text.trim())
        assertFalse(runs[1].cjk)
        assertEquals("the best book", runs[1].text.trim())
        assertTrue(runs[2].cjk)
    }

    @Test
    fun pureEnglishSingleRun() {
        val runs = TtsRuns.split("That smells good. What are you cooking?")
        assertEquals(1, runs.size)
        assertFalse(runs[0].cjk)
    }

    @Test
    fun pureChineseSingleRun() {
        val runs = TtsRuns.split("你周末过得好吗？这是我看过的最好的书之一。")
        assertEquals(1, runs.size)
        assertTrue(runs[0].cjk)
    }

    @Test
    fun blankProducesNoRuns() {
        assertTrue(TtsRuns.split("").isEmpty())
        assertTrue(TtsRuns.split("   ").isEmpty())
    }
}
