package com.dannycom888.mydictionary.mdict

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.Adler32
import java.util.zip.Inflater

/**
 * MDict (.mdx / .mdd) reader — a faithful Kotlin port of the classic
 * readmdict logic, verified against the user's real Longman sample
 * (Encrypted="2": only the key-block-info block is encrypted, via
 * RIPEMD-128-derived key + fast-decrypt; record blocks are plain zlib).
 *
 * NOT supported: Encrypted bit 0x01 (record-block encryption bound to a
 * registration code) and LZO-compressed blocks (pre-2.0 files) — both throw
 * [UnsupportedOperationException] with a clear message.
 *
 * Keys are held in file order (MDict stores them sorted); exact lookup and
 * prefix suggestions use binary search over an uppercase shadow array.
 * Record blocks are decompressed lazily and cached (small LRU).
 */
class MDictReader(
    private val source: ByteSource,
    private val isMdd: Boolean = false,
) {
    val header: Map<String, String>
    val encodingName: String
    private val charset: Charset
    private val version: Double
    private val numberWidth: Int // 8 for v2+, 4 below
    private val encryptFlag: Int

    val entryCount: Int
    private val keyOffsets: LongArray
    private val keyTexts: Array<String>
    private val keyUpper: Array<String>

    /**
     * Indices into the key arrays, sorted by [keyUpper] (stable) — built
     * ONLY when the file's keys are not already in non-decreasing
     * uppercase order. A file's key blocks are NOT guaranteed sorted by
     * uppercased key — e.g. the Oxford all-in-one audio volume's keys
     * are ordered by their lowercase form, so binary-searching keyUpper
     * in file order misses existing keys (42k order inversions there).
     * For such files indexOf/suggestions search through this
     * permutation; returned indices stay file-order indices, which
     * recordBytes relies on (record i spans keyOffsets[i]..keyOffsets[i+1]).
     * Most files ARE uppercase-sorted, though, and for them the
     * permutation is pure overhead (~4 bytes/key plus the sort), so it
     * is skipped and the search runs on keyUpper directly (null here).
     */
    private val sortedIdx: IntArray?

    /** True when this file's keys needed the sorted permutation. */
    val usesKeyPermutation: Boolean get() = sortedIdx != null

    private val recordBlockOffset: Long
    private val recordCompSizes: LongArray
    private val recordDecompSizes: LongArray
    private val recordCompStart: LongArray   // absolute file offset per block
    private val recordDecompStart: LongArray // decompressed-stream offset per block
    private val recordTotalDecomp: Long

    private val blockCache = object : LinkedHashMap<Int, ByteArray>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ByteArray>) = size > 6
    }

    init {
        // ---- header ----
        val headerLen = beInt(source.readAt(0, 4), 0)
        val headerBytes = source.readAt(4, headerLen)
        // (4-byte little-endian Adler32 of the header follows; readmdict
        // asserts it — we skip the assert, parsing is the real check.)
        val keyBlockOffset = 4L + headerLen + 4L
        val headerText = String(headerBytes, 0, maxOf(0, headerBytes.size - 2), Charsets.UTF_16LE)
        header = parseHeader(headerText)

        val encRaw = header["Encoding"]?.takeIf { it.isNotBlank() }
            ?: if (isMdd) "UTF-16" else "UTF-8"
        encodingName = when {
            isMdd -> "UTF-16"
            encRaw.equals("GBK", true) || encRaw.equals("GB2312", true) -> "GB18030"
            encRaw.equals("UTF-16", true) -> "UTF-16"
            else -> encRaw
        }
        charset = try {
            Charset.forName(if (encodingName == "UTF-16") "UTF-16LE" else encodingName)
        } catch (e: Exception) {
            Charsets.UTF_8
        }

        version = header["GeneratedByEngineVersion"]?.toDoubleOrNull() ?: 2.0
        numberWidth = if (version < 2.0) 4 else 8
        encryptFlag = when (val e = header["Encrypted"]) {
            null, "", "No" -> 0
            "Yes" -> 1
            else -> e.toIntOrNull() ?: 0
        }
        if (encryptFlag and 0x01 != 0) {
            throw UnsupportedOperationException(
                "这本词典的词条内容带注册加密（Encrypted 含 0x01），v1 暂不支持"
            )
        }

        // ---- key block header numbers ----
        var pos = keyBlockOffset
        val numBytes = if (version >= 2.0) 40 else 16
        val numbers = source.readAt(pos, numBytes); pos += numBytes
        var ni = 0
        fun nextNum(): Long {
            val v = if (numberWidth == 8) beLong(numbers, ni) else beInt(numbers, ni).toLong() and 0xffffffffL
            ni += numberWidth
            return v
        }
        val numKeyBlocks = nextNum().toInt()
        entryCount = nextNum().toInt()
        if (version >= 2.0) nextNum() // key block info decompressed size
        val keyBlockInfoSize = nextNum()
        val keyBlockSize = nextNum()
        if (version >= 2.0) pos += 4 // adler of the numbers block

        // ---- key block info ----
        val keyBlockInfoCompressed = source.readAt(pos, keyBlockInfoSize.toInt()); pos += keyBlockInfoSize
        val keyBlockInfoList = decodeKeyBlockInfo(keyBlockInfoCompressed)
        require(keyBlockInfoList.size == numKeyBlocks) {
            "key block info mismatch: $numKeyBlocks vs ${keyBlockInfoList.size}"
        }

        // ---- key blocks ----
        val keyBlockCompressed = source.readAt(pos, keyBlockSize.toInt()); pos += keyBlockSize
        val keys = ArrayList<Pair<Long, String>>(entryCount)
        var off = 0
        for ((compSize, _) in keyBlockInfoList) {
            val block = decompressBlock(keyBlockCompressed, off, compSize.toInt(), "词头索引")
            splitKeyBlock(block, keys)
            off += compSize.toInt()
        }
        keyOffsets = LongArray(keys.size) { keys[it].first }
        keyTexts = Array(keys.size) { keys[it].second }
        // Uppercase shadow array for case-insensitive search. When the
        // uppercase form equals the original (all-caps or caseless keys),
        // reuse the original instance instead of retaining a second copy
        // of the same char data.
        keyUpper = Array(keys.size) { i ->
            val t = keys[i].second
            val u = t.uppercase()
            if (u == t) t else u
        }
        // Permutation only when file order is not already sorted by
        // uppercase key (see sortedIdx doc).
        sortedIdx = if (isSortedNonDecreasing(keyUpper)) {
            null
        } else {
            // Stable sort of indices by uppercase key.
            val order = Array(keys.size) { it }
            order.sortWith(compareBy { keyUpper[it] })
            IntArray(keys.size) { order[it] }
        }

        // ---- record block info ----
        recordBlockOffset = pos
        val recNums = source.readAt(pos, numberWidth * 4); pos += numberWidth * 4
        var ri = 0
        fun nextRecNum(): Long {
            val v = if (numberWidth == 8) beLong(recNums, ri) else beInt(recNums, ri).toLong() and 0xffffffffL
            ri += numberWidth
            return v
        }
        val numRecordBlocks = nextRecNum().toInt()
        nextRecNum() // entries again
        nextRecNum() // info size
        nextRecNum() // record block total size
        val infoBytes = source.readAt(pos, numRecordBlocks * numberWidth * 2)
        pos += numRecordBlocks * numberWidth * 2
        recordCompSizes = LongArray(numRecordBlocks)
        recordDecompSizes = LongArray(numRecordBlocks)
        recordCompStart = LongArray(numRecordBlocks)
        recordDecompStart = LongArray(numRecordBlocks)
        var ii = 0
        var cAcc = 0L
        var dAcc = 0L
        for (b in 0 until numRecordBlocks) {
            val cs = if (numberWidth == 8) beLong(infoBytes, ii) else beInt(infoBytes, ii).toLong() and 0xffffffffL
            ii += numberWidth
            val ds = if (numberWidth == 8) beLong(infoBytes, ii) else beInt(infoBytes, ii).toLong() and 0xffffffffL
            ii += numberWidth
            recordCompSizes[b] = cs
            recordDecompSizes[b] = ds
            recordCompStart[b] = pos + cAcc
            recordDecompStart[b] = dAcc
            cAcc += cs
            dAcc += ds
        }
        recordTotalDecomp = dAcc
    }

    // ---------- public API ----------

    fun headwords(): List<String> = keyTexts.asList()

    /** Map a position in uppercase-sorted order to a file-order index. */
    private fun fileIndex(sortedPos: Int): Int = sortedIdx?.get(sortedPos) ?: sortedPos

    /** Index of [word] (case-insensitive exact match), or -1. */
    fun indexOf(word: String): Int {
        val target = word.trim().uppercase()
        var lo = 0
        var hi = keyUpper.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = keyUpper[fileIndex(mid)].compareTo(target)
            when {
                cmp == 0 -> {
                    // walk back to the first duplicate (in sorted order)
                    var m = mid
                    while (m > 0 && keyUpper[fileIndex(m - 1)] == target) m--
                    return fileIndex(m)
                }
                cmp < 0 -> lo = mid + 1
                else -> hi = mid - 1
            }
        }
        return -1
    }

    /** Headwords starting with [prefix] (case-insensitive), up to [limit]. */
    fun suggestions(prefix: String, limit: Int = 30): List<String> {
        val p = prefix.trim().uppercase()
        if (p.isEmpty()) return emptyList()
        var lo = 0
        var hi = keyUpper.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (keyUpper[fileIndex(mid)] < p) lo = mid + 1 else hi = mid
        }
        val out = ArrayList<String>()
        var j = lo
        while (j < keyUpper.size && keyUpper[fileIndex(j)].startsWith(p) && out.size < limit) {
            out.add(keyTexts[fileIndex(j)])
            j++
        }
        return out
    }

    /** Raw record bytes for entry [index]. */
    fun recordBytes(index: Int): ByteArray {
        val start = keyOffsets[index]
        val end = if (index + 1 < keyOffsets.size) keyOffsets[index + 1] else recordTotalDecomp
        if (end <= start) return ByteArray(0)
        // Defense in depth (v1.0.3): never let a corrupt/absurd length
        // turn into a giant allocation — fail cleanly instead.
        require(start >= 0 && end <= recordTotalDecomp && end - start <= MAX_ENTRY_BYTES) {
            "词条长度异常（$start..$end），已拒绝读取"
        }
        // locate block containing start: last block with decompStart <= start
        var blockIdx = 0
        run {
            var lo = 0
            var hi = recordDecompStart.size - 1
            var ans = 0
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (recordDecompStart[mid] <= start) { ans = mid; lo = mid + 1 } else hi = mid - 1
            }
            blockIdx = ans
        }
        val out = ByteArrayOutputStream((end - start).toInt())
        var cursor = start
        var bi = blockIdx
        while (cursor < end) {
            val block = recordBlock(bi)
            val within = (cursor - recordDecompStart[bi]).toInt()
            val take = minOf(block.size - within, (end - cursor).toInt())
            if (take > 0) out.write(block, within, take)
            cursor += take
            bi++
        }
        return out.toByteArray()
    }

    /** Entry HTML/text for [index] (MDX). */
    fun entryText(index: Int): String {
        val raw = recordBytes(index)
        return String(raw, charset).trim { it == '\u0000' }
    }

    /** Raw entry text by word, exactly as stored; null when absent. */
    private fun rawLookup(word: String): String? {
        val i = indexOf(word)
        return if (i < 0) null else entryText(i)
    }

    /**
     * Exact lookup of entry text by word; null when absent.
     * "@@@LINK=" redirect stubs are followed within this dictionary
     * (see [LinkRedirect]); loops / missing targets fall back to the
     * original stub text, so a stub still counts as "found".
     */
    fun lookup(word: String): String? {
        val first = rawLookup(word) ?: return null
        return LinkRedirect.resolve(first, lookup = { rawLookup(it) })
    }

    /** Resource bytes by MDD key (e.g. "\\word.mp3" or "word.mp3"). */
    fun resource(name: String): ByteArray? {
        val candidates = resourceCandidates(name)
        for (c in candidates) {
            val i = indexOf(c)
            if (i >= 0) return recordBytes(i)
        }
        return null
    }

    fun close() = source.close()

    // ---------- internals ----------

    private fun recordBlock(blockIdx: Int): ByteArray {
        synchronized(blockCache) {
            blockCache[blockIdx]?.let { return it }
        }
        // Defense in depth (v1.0.3): sanity-bound the declared sizes
        // before allocating / reading anything.
        val compSize = recordCompSizes[blockIdx]
        val decompSize = recordDecompSizes[blockIdx]
        require(compSize >= 0 && compSize <= source.size() && decompSize in 0..MAX_BLOCK_BYTES) {
            "记录块长度异常（comp=$compSize, decomp=$decompSize），已拒绝读取"
        }
        val comp = source.readAt(recordCompStart[blockIdx], compSize.toInt())
        val block = decompressBlock(comp, 0, comp.size, "词条")
        synchronized(blockCache) { blockCache[blockIdx] = block }
        return block
    }

    private fun decodeKeyBlockInfo(compressed: ByteArray): List<Pair<Long, Long>> {
        val info: ByteArray
        if (version >= 2.0) {
            require(
                compressed.size >= 4 &&
                    compressed[0].toInt() == 2 && compressed[1].toInt() == 0 &&
                    compressed[2].toInt() == 0 && compressed[3].toInt() == 0
            ) { "key block info is not zlib type" }
            var block = compressed
            if (encryptFlag and 0x02 != 0) block = mdxDecrypt(block)
            info = inflate(block, 8, block.size - 8)
            val expected = beInt(block, 4).toLong() and 0xffffffffL
            val adler = Adler32()
            adler.update(info)
            require(adler.value == expected) { "key block info adler mismatch" }
        } else {
            info = compressed
        }
        val list = ArrayList<Pair<Long, Long>>()
        var i = 0
        val byteWidth = if (version >= 2.0) 2 else 1
        val textTerm = if (version >= 2.0) 1 else 0
        val utf16 = encodingName == "UTF-16"
        fun numAt(p: Int): Long =
            if (numberWidth == 8) beLong(info, p) else beInt(info, p).toLong() and 0xffffffffL
        fun shortAt(p: Int): Int =
            if (byteWidth == 2) ((info[p].toInt() and 0xff) shl 8) or (info[p + 1].toInt() and 0xff)
            else info[p].toInt() and 0xff
        while (i < info.size) {
            i += numberWidth // entries in this key block
            val headSize = shortAt(i); i += byteWidth
            i += if (utf16) (headSize + textTerm) * 2 else headSize + textTerm
            val tailSize = shortAt(i); i += byteWidth
            i += if (utf16) (tailSize + textTerm) * 2 else tailSize + textTerm
            val comp = numAt(i); i += numberWidth
            val decomp = numAt(i); i += numberWidth
            list.add(comp to decomp)
        }
        return list
    }

    private fun splitKeyBlock(block: ByteArray, out: MutableList<Pair<Long, String>>) {
        val utf16 = encodingName == "UTF-16"
        val width = if (utf16) 2 else 1
        var start = 0
        while (start < block.size) {
            val offset = if (numberWidth == 8) beLong(block, start) else beInt(block, start).toLong() and 0xffffffffL
            var i = start + numberWidth
            var end = -1
            while (i < block.size) {
                val isDelim = if (utf16) {
                    i + 1 < block.size && block[i].toInt() == 0 && block[i + 1].toInt() == 0
                } else {
                    block[i].toInt() == 0
                }
                if (isDelim) { end = i; break }
                i += width
            }
            if (end < 0) break
            val text = String(block, start + numberWidth, end - (start + numberWidth), charset).trim()
            out.add(offset to text)
            start = end + width
        }
    }

    companion object {
        /** Hard caps so corrupt data can never force a giant allocation. */
        const val MAX_BLOCK_BYTES: Long = 256L * 1024 * 1024
        const val MAX_ENTRY_BYTES: Long = 256L * 1024 * 1024

        /** True when [upper] is in non-decreasing order (duplicates allowed). */
        fun isSortedNonDecreasing(upper: Array<String>): Boolean {
            for (i in 1 until upper.size) {
                if (upper[i] < upper[i - 1]) return false
            }
            return true
        }

        fun beInt(b: ByteArray, off: Int): Int =
            ((b[off].toInt() and 0xff) shl 24) or ((b[off + 1].toInt() and 0xff) shl 16) or
                ((b[off + 2].toInt() and 0xff) shl 8) or (b[off + 3].toInt() and 0xff)

        fun beLong(b: ByteArray, off: Int): Long =
            (beInt(b, off).toLong() shl 32) or (beInt(b, off + 4).toLong() and 0xffffffffL)

        fun inflate(data: ByteArray, off: Int, len: Int): ByteArray {
            val inflater = Inflater(false)
            inflater.setInput(data, off, len)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_BLOCK_BYTES) {
                    inflater.end()
                    throw IllegalStateException("解压长度超过上限，已拒绝（数据可能损坏）")
                }
            }
            inflater.end()
            return out.toByteArray()
        }

        /** Decompress one MDict block: 4-byte type + 4-byte adler + payload.
         *  The type is a single significant byte (02 00 00 00 = zlib) —
         *  readmdict compares it byte-wise, NOT as a big-endian int. */
        fun decompressBlock(data: ByteArray, off: Int, len: Int, what: String): ByteArray {
            require(len >= 8 && len <= MAX_BLOCK_BYTES && off >= 0 && off + len <= data.size) {
                "$what 块长度异常（len=$len），已拒绝读取"
            }
            val type = data[off].toInt() and 0xff
            return when (type) {
                0 -> data.copyOfRange(off + 8, off + len)
                2 -> inflate(data, off + 8, len - 8)
                1 -> throw UnsupportedOperationException("$what 使用 LZO 压缩（旧版格式），v1 暂不支持")
                else -> throw IllegalStateException("unknown $what block type $type")
            }
        }

        fun fastDecrypt(data: ByteArray, key: ByteArray): ByteArray {
            val b = data.copyOf()
            var previous = 0x36
            for (i in b.indices) {
                val cur = b[i].toInt() and 0xff
                var t = ((cur shr 4) or (cur shl 4)) and 0xff
                t = t xor previous xor (i and 0xff) xor (key[i % key.size].toInt() and 0xff)
                previous = cur
                b[i] = t.toByte()
            }
            return b
        }

        fun mdxDecrypt(compBlock: ByteArray): ByteArray {
            val keyInput = ByteArray(8)
            System.arraycopy(compBlock, 4, keyInput, 0, 4)
            keyInput[4] = 0x95.toByte() // little-endian 0x3695
            keyInput[5] = 0x36.toByte()
            keyInput[6] = 0
            keyInput[7] = 0
            val key = Ripemd128.hash(keyInput)
            val decrypted = fastDecrypt(compBlock.copyOfRange(8, compBlock.size), key)
            val out = ByteArray(compBlock.size)
            System.arraycopy(compBlock, 0, out, 0, 8)
            System.arraycopy(decrypted, 0, out, 8, decrypted.size)
            return out
        }

        fun parseHeader(text: String): Map<String, String> {
            val map = LinkedHashMap<String, String>()
            val re = Regex("""(\w+)="(.*?)"""", RegexOption.DOT_MATCHES_ALL)
            for (m in re.findAll(text)) {
                map[m.groupValues[1]] = m.groupValues[2]
                    .replace("&lt;", "<").replace("&gt;", ">")
                    .replace("&quot;", "\"").replace("&amp;", "&")
            }
            return map
        }

        /** Candidate MDD keys for a resource reference from an entry. */
        fun resourceCandidates(name: String): List<String> {
            // Strip the scheme ("sound://", "entry://", …) BEFORE replacing
            // '/' with '\\' — replacing first destroys the "://" delimiter,
            // so the scheme was never stripped and every candidate missed.
            val n = name.trim().substringAfter("://").replace('/', '\\')
            val bare = n.trimStart('\\')
            val withExt = if (bare.contains('.')) bare else "$bare.mp3"
            return listOf(n, "\\$bare", bare, "\\$withExt", withExt).distinct()
        }
    }
}
