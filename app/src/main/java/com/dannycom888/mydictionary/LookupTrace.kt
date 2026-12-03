package com.dannycom888.mydictionary

import java.io.File
import java.io.FileOutputStream

/**
 * Lookup breadcrumb trace (v1.0.7, diagnostic only).
 *
 * Every lookup rewrites `lookup-trace.txt` in the public app folder
 * (/MyDictionary — user-reachable, unlike Android/data) and appends one
 * short line per stage, each flushed synchronously. If the process dies
 * mid-lookup, the last line in the file names the stage and dictionary
 * that were in flight.
 *
 * Line formats:
 *   LOOKUP <word> dicts=<n> freeMemKB=<kb> maxMemKB=<kb>   (lookup start)
 *   BEGIN <dictDisplayName>                                (per dictionary)
 *   DONE <dictDisplayName> chars=<entry length, -1 = miss/error>
 *   RENDER chars=<page chars>                              (skeleton load)
 *   RENDER <dictDisplayName> chars=<section chars>         (per injection)
 *   COMPLETE                                               (all dicts done)
 *
 * Tracing is strictly best-effort: every failure is swallowed and can
 * never affect the lookup itself.
 */
object LookupTrace {

    const val FILE_NAME = "lookup-trace.txt"

    private val lock = Any()

    private fun traceFile(): File = File(Storage.rootDir(), FILE_NAME)

    /** Start a fresh trace for a new lookup (overwrites the old file). */
    fun begin(word: String, dictCount: Int) {
        try {
            val rt = Runtime.getRuntime()
            val line = "LOOKUP $word dicts=$dictCount" +
                " freeMemKB=${rt.freeMemory() / 1024}" +
                " maxMemKB=${rt.maxMemory() / 1024}\n"
            synchronized(lock) {
                FileOutputStream(traceFile(), false).use { out ->
                    out.write(line.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }
        } catch (t: Throwable) {
            // tracing must never affect the lookup
        }
    }

    /** Append one line, flushed synchronously before returning. */
    fun append(line: String) {
        try {
            synchronized(lock) {
                FileOutputStream(traceFile(), true).use { out ->
                    out.write((line + "\n").toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }
        } catch (t: Throwable) {
            // tracing must never affect the lookup
        }
    }
}
