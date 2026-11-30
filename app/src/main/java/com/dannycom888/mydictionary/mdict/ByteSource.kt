package com.dannycom888.mydictionary.mdict

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** Random-access byte source over a (potentially huge) dictionary file. */
interface ByteSource : Closeable {
    fun size(): Long

    /** Read exactly [len] bytes starting at [pos] (fewer only at EOF). */
    fun readAt(pos: Long, len: Int): ByteArray

    override fun close() {}
}

/** Direct file on disk — the normal path when All Files Access is granted. */
class FileByteSource(private val file: File) : ByteSource {
    private val raf = RandomAccessFile(file, "r")

    override fun size(): Long = raf.length()

    @Synchronized
    override fun readAt(pos: Long, len: Int): ByteArray {
        val out = ByteArray(len)
        raf.seek(pos)
        var read = 0
        while (read < len) {
            val n = raf.read(out, read, len - read)
            if (n < 0) return out.copyOf(read)
            read += n
        }
        return out
    }

    override fun close() = raf.close()
}

/**
 * FileChannel obtained from a SAF ParcelFileDescriptor — the fallback path
 * when the user picked the folder through the system picker instead of
 * granting All Files Access. ExternalStorageProvider descriptors are
 * seekable, so positional reads work.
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
