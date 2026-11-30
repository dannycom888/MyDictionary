package com.dannycom888.mydictionary

/**
 * Split mixed Chinese/English text into language runs for TTS
 * (v1.0.3 「朗读选中」): each run is spoken with its own voice —
 * CJK runs with a Chinese voice, everything else with English.
 * Pure function, unit-tested.
 *
 * Character classes:
 *  - CJK: Han ideographs, CJK symbols/punctuation (U+3000–U+303F),
 *    fullwidth forms (U+FF00–U+FF65).
 *  - OTHER: letters/digits and everything else non-CJK.
 *  - NEUTRAL: whitespace and ASCII punctuation — joins the run before
 *    it (or the first real run when leading), so boundaries fall where
 *    the language actually changes.
 */
object TtsRuns {

    data class Run(val text: String, val cjk: Boolean)

    private fun isCjk(ch: Char): Boolean {
        val c = ch.code
        return c in 0x4E00..0x9FFF || // Han
            c in 0x3400..0x4DBF ||    // Han ext A
            c in 0x3000..0x303F ||    // CJK punctuation 。、etc.
            c in 0xFF00..0xFF65       // fullwidth ，。？！etc.
    }

    private fun isNeutral(ch: Char): Boolean =
        ch.isWhitespace() || ch in ".,;:!?\"'()[]{}<>/-–—…·"

    fun split(text: String): List<Run> {
        val runs = ArrayList<Run>()
        val buf = StringBuilder()
        var bufCjk: Boolean? = null
        var pendingNeutral = StringBuilder()

        fun flush() {
            if (buf.isNotEmpty() && bufCjk != null) {
                runs.add(Run(buf.toString(), bufCjk!!))
                buf.clear()
                bufCjk = null
            }
        }

        for (ch in text) {
            when {
                isNeutral(ch) -> {
                    // attach to current run if one is open; else hold
                    if (bufCjk != null) buf.append(ch) else pendingNeutral.append(ch)
                }
                else -> {
                    val cjk = isCjk(ch)
                    if (bufCjk == null) {
                        // first real run: leading neutrals join it
                        buf.append(pendingNeutral)
                        pendingNeutral = StringBuilder()
                        bufCjk = cjk
                        buf.append(ch)
                    } else if (bufCjk == cjk) {
                        buf.append(ch)
                    } else {
                        flush()
                        bufCjk = cjk
                        buf.append(ch)
                    }
                }
            }
        }
        flush()
        // trailing held neutrals (text was all punctuation) — keep as one run
        if (runs.isEmpty() && pendingNeutral.isNotEmpty()) {
            runs.add(Run(pendingNeutral.toString(), false))
        }
        return runs.filter { it.text.isNotBlank() }
    }
}
