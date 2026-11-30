package com.dannycom888.mydictionary.mdict

import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** Random-access byte source over a (potentially huge) dictionary file. */
interface ByteSource : Closeable {
    fun size(): Long

    /** Read exactly [len] bytes starting at [pos] (fewer only at EOF). */
    fun readAt(pos: Long, len: Int): ByteArray

    override fun close() {}
}

/**
 * Direct file on disk — the normal path when All Files Access is granted.
 *
 * v1.0.3: positional FileChannel reads instead of seek+read on a shared
 * RandomAccessFile. Positional reads never touch shared file-position
 * state, so they are thread-safe AND truly parallel (no lock): several
 * EntryActivities / WebView intercept threads can read the same shared
 * reader at once, which is exactly the second-level-lookup scenario.
 */
class FileByteSource(file: File) : ByteSource {
    private val stream = FileInputStream(file)
    private val channel: FileChannel = stream.channel

    override fun size(): Long = channel.size()

    override fun readAt(pos: Long, len: Int): ByteArray {
        val buf = ByteBuffer.allocate(len)
        var p = pos
        while (buf.hasRemaining()) {
            val n = channel.read(buf, p)
            if (n < 0) break
            p += n
        }
        buf.flip()
        val out = ByteArray(buf.remaining())
        buf.get(out)
        return out
    }

    override fun close() {
        try { channel.close() } catch (t: Throwable) { /* already closed */ }
        try { stream.close() } catch (t: Throwable) { /* already closed */ }
    }
}

/**
 * FileChannel obtained from a SAF ParcelFileDescriptor — the fallback path
 * when the user picked the folder through the system picker instead of
 * granting All Files Access. ExternalStorageProvider descriptors are
 * seekable, so positional reads work. Already thread-safe: it uses ONLY
 * positional read(ByteBuffer, position) and never mutates channel
 * position (verified in the v1.0.3 crash audit).
 */
class ChannelByteSource(private val channel: FileChannel) : ByteSource {
    override fun size(): Long = channel.size()

    override fun readAt(pos: Long, len: Int): ByteArray {
        val buf = ByteBuffer.allocate(len)
        var p = pos
        while (buf.hasRemaining()) {
            val n = channel.read(buf, p)
            if (n < 0) break
            p += n
        }
        buf.flip()
        val out = ByteArray(buf.remaining())
        buf.get(out)
        return out
    }

    override fun close() = channel.close()
}

/** In-memory source, used by unit tests. */
class BytesByteSource(private val bytes: ByteArray) : ByteSource {
    override fun size(): Long = bytes.size.toLong()
    override fun readAt(pos: Long, len: Int): ByteArray {
        val from = pos.toInt().coerceIn(0, bytes.size)
        val to = (from + len).coerceAtMost(bytes.size)
        return bytes.copyOfRange(from, to)
    }
}
