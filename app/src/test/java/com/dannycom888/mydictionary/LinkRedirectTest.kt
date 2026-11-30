package com.dannycom888.mydictionary

import com.dannycom888.mydictionary.mdict.LinkRedirect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * "@@@LINK=" redirect resolution as a pure function over a fake
 * in-memory dictionary (word -> entry text).
 */
class LinkRedirectTest {

    private fun resolver(map: Map<String, String>): (String) -> String? =
        { w -> map.entries.firstOrNull { it.key.equals(w, ignoreCase = true) }?.value }

    @Test
    fun targetOfParsesStub() {
        assertEquals("have/not have", LinkRedirect.targetOf("@@@LINK=have/not have"))
        // real Longman stubs carry trailing CRLF
        assertEquals("have/not have", LinkRedirect.targetOf("@@@LINK=have/not have\r\n"))
        assertEquals("B", LinkRedirect.targetOf("  @@@LINK=B  "))
    }

    @Test
    fun targetOfRejectsNonStubs() {
        assertNull(LinkRedirect.targetOf("<html>real entry</html>"))
        assertNull(LinkRedirect.targetOf("@@@LINK="))
        assertNull(LinkRedirect.targetOf("@@@LINK=   "))
        assertNull(LinkRedirect.targetOf("see @@@LINK=B inside text"))
        assertNull(LinkRedirect.targetOf(""))
    }

    @Test
    fun nonStubPassesThrough() {
        val html = "<span>real content</span>"
        assertEquals(html, LinkRedirect.resolve(html, lookup = { null }))
    }

    @Test
    fun directStubResolvesToTargetContent() {
        val dict = mapOf(
            "A" to "@@@LINK=B",
            "B" to "<b>bee</b>",
        )
        assertEquals("<b>bee</b>", LinkRedirect.resolve(dict["A"]!!, resolver(dict)))
    }

    @Test
    fun twoHopChainResolves() {
        val dict = mapOf(
            "A" to "@@@LINK=B",
            "B" to "@@@LINK=C",
            "C" to "final content",
        )
        assertEquals("final content", LinkRedirect.resolve(dict["A"]!!, resolver(dict)))
    }

    @Test
    fun caseInsensitiveTarget() {
        val dict = mapOf(
            "have" to "@@@LINK=have/not have",
            "HAVE/NOT HAVE" to "the real have entry",
        )
        assertEquals("the real have entry", LinkRedirect.resolve(dict["have"]!!, resolver(dict)))
    }

    @Test
    fun selfLoopFallsBackToStub() {
        val dict = mapOf("A" to "@@@LINK=A")
        assertEquals("@@@LINK=A", LinkRedirect.resolve(dict["A"]!!, resolver(dict)))
    }

    @Test
    fun twoWordLoopFallsBackToOriginalStub() {
        val dict = mapOf(
            "A" to "@@@LINK=B",
            "B" to "@@@LINK=A",
        )
        // fallback is each word's OWN original stub text
        assertEquals("@@@LINK=A", LinkRedirect.resolve(dict["B"]!!, resolver(dict)))
        assertEquals("@@@LINK=B", LinkRedirect.resolve(dict["A"]!!, resolver(dict)))
    }

    @Test
    fun missingTargetFallsBackToStub() {
        val dict = mapOf("A" to "@@@LINK=ghost")
        assertEquals("@@@LINK=ghost", LinkRedirect.resolve(dict["A"]!!, resolver(dict)))
    }

    @Test
    fun chainAtHopLimitResolves() {
        // S5 -> S4 -> S3 -> S2 -> S1 -> TARGET(real): exactly MAX_HOPS hops.
        val chain = HashMap<String, String>()
        chain["TARGET"] = "real"
        var cur = "TARGET"
        for (i in 1..LinkRedirect.MAX_HOPS) {
            chain["S$i"] = "@@@LINK=$cur"
            cur = "S$i"
        }
        assertEquals("real", LinkRedirect.resolve(chain["S5"]!!, resolver(chain)))
    }

    @Test
    fun chainBeyondHopLimitFallsBackToOriginalStub() {
        val chain = HashMap<String, String>()
        chain["TARGET"] = "real"
        var cur = "TARGET"
        for (i in 1..(LinkRedirect.MAX_HOPS + 1)) {
            chain["S$i"] = "@@@LINK=$cur"
            cur = "S$i"
        }
        val start = chain["S${LinkRedirect.MAX_HOPS + 1}"]!!
        assertEquals(start, LinkRedirect.resolve(start, resolver(chain)))
    }
}
