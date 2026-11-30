package com.dannycom888.mydictionary

import com.dannycom888.mydictionary.mdict.Ripemd128
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * RIPEMD-128 vectors cross-checked against the vendored Python ripemd128
 * (verify/mdict_reader/ripemd128.py) used in the sample verification —
 * the same values the reference spec publishes.
 */
class Ripemd128Test {

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    private fun hashHex(text: String): String =
        hex(Ripemd128.hash(text.toByteArray(Charsets.UTF_8)))

    @Test
    fun emptyString() {
        assertEquals("cdf26213a150dc3ecb610f18f6b38b46", hashHex(""))
    }

    @Test
    fun singleChar() {
        assertEquals("86be7afa339d0fc7cfc785e72f578d33", hashHex("a"))
    }

    @Test
    fun abc() {
        assertEquals("c14a12199c66e4ba84636b0f69144c77", hashHex("abc"))
    }

    @Test
    fun messageDigest() {
        assertEquals("9e327b3d6e523062afc1132d7df9d1b8", hashHex("message digest"))
    }

    @Test
    fun alphabet() {
        assertEquals("fd2aa607f71dc8f510714922b371834e", hashHex("abcdefghijklmnopqrstuvwxyz"))
    }

    @Test
    fun multiBlock() {
        assertEquals("3f45ef194732c2dbb2c4a2c769795fa3", hashHex("1234567890".repeat(8)))
    }
}
