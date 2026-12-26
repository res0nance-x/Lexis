package r3.lexis.dictionary

import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.util.zip.Inflater

/**
 * Reader for WikiExtract's self-contained, single-file, block-compressed sorted key -> multi-record store.
 * Uses FileChannel positional reads so it can read directly from uncompressed Android APK assets
 * via AssetFileDescriptor (zero copy, zero duplicate disk usage) as well as regular files.
 */
object BlockStore {
    private const val MAGIC = 0x57424B31 // "WBK1"
    private const val VERSION = 1

    internal fun readVarInt(data: ByteArray, posRef: IntArray): Int {
        var result = 0
        var shift = 0
        var pos = posRef[0]
        while (true) {
            val b = data[pos++].toInt()
            result = result or ((b and 0x7F) shl shift)
            if (b and 0x80 == 0) {
                posRef[0] = pos
                return result
            }
            shift += 7
        }
    }

    internal fun readUtf(data: ByteArray, posRef: IntArray): String {
        val len = readVarInt(data, posRef)
        val pos = posRef[0]
        posRef[0] = pos + len
        return String(data, pos, len, StandardCharsets.UTF_8)
    }

    class Reader private constructor(
        private val stream: FileInputStream,
        private val baseOffset: Long,
        private val storeLength: Long,
        private val extraCloseable: Closeable?,
        private val sourceName: String,
        private val cacheBlocks: Int
    ) : Closeable {

        constructor(file: File, cacheBlocks: Int = 12) : this(
            stream = FileInputStream(file),
            baseOffset = 0L,
            storeLength = file.length(),
            extraCloseable = null,
            sourceName = file.path,
            cacheBlocks = cacheBlocks
        )

        constructor(
            fd: FileDescriptor,
            startOffset: Long,
            length: Long,
            closeable: Closeable,
            sourceName: String,
            cacheBlocks: Int = 12
        ) : this(
            stream = FileInputStream(fd),
            baseOffset = startOffset,
            storeLength = length,
            extraCloseable = closeable,
            sourceName = sourceName,
            cacheBlocks = cacheBlocks
        )

        private class BlockMeta(
            val firstKey: String,
            val lastKey: String,
            val offset: Long,
            val compLen: Int,
            val rawLen: Int
        )

        val recordCount: Int
        val blockCount: Int
        val flags: Int
        private val channel: FileChannel = stream.channel
        private val blocks: Array<BlockMeta>
        private val blockCache = object : LinkedHashMap<Int, ByteArray>(cacheBlocks * 2, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ByteArray>?): Boolean {
                return size > cacheBlocks
            }
        }

        init {
            val headerBytes = readFullyAt(0L, 24)
            val header = DataInputStream(ByteArrayInputStream(headerBytes))
            val magic = header.readInt()
            require(magic == MAGIC) { "Invalid block store magic in $sourceName" }
            val version = header.readUnsignedShort()
            require(version == VERSION) { "Unsupported block store version $version in $sourceName" }
            flags = header.readUnsignedShort()
            recordCount = header.readInt()
            blockCount = header.readInt()
            val indexOffset = header.readLong()

            val effectiveLen = if (storeLength >= 0L) storeLength else channel.size() - baseOffset
            val indexSize = (effectiveLen - indexOffset).toInt()
            val indexBytes = readFullyAt(indexOffset, indexSize)
            val dis = DataInputStream(ByteArrayInputStream(indexBytes))
            blocks = Array(blockCount) {
                val fkLen = dis.readUnsignedShort()
                val fk = ByteArray(fkLen)
                dis.readFully(fk)
                val lkLen = dis.readUnsignedShort()
                val lk = ByteArray(lkLen)
                dis.readFully(lk)
                BlockMeta(
                    firstKey = String(fk, StandardCharsets.UTF_8),
                    lastKey = String(lk, StandardCharsets.UTF_8),
                    offset = dis.readLong(),
                    compLen = dis.readInt(),
                    rawLen = dis.readInt()
                )
            }
        }

        @Synchronized
        fun getAll(key: String): List<ByteArray> {
            if (blockCount == 0) return emptyList()
            var blockIdx = findFirstCandidateBlock(key)
            if (blockIdx < 0) return emptyList()

            val results = ArrayList<ByteArray>(2)
            while (blockIdx < blockCount) {
                val meta = blocks[blockIdx]
                if (meta.firstKey > key) break
                if (meta.lastKey >= key) {
                    val raw = readBlock(blockIdx)
                    val posRef = IntArray(1)
                    val count = readVarInt(raw, posRef)
                    for (i in 0 until count) {
                        val k = readUtf(raw, posRef)
                        val len = readVarInt(raw, posRef)
                        val p = posRef[0]
                        posRef[0] = p + len
                        if (k == key) {
                            results.add(raw.copyOfRange(p, p + len))
                        } else if (k > key) {
                            break
                        }
                    }
                }
                if (meta.lastKey > key) break
                blockIdx++
            }
            return results
        }

        private fun findFirstCandidateBlock(key: String): Int {
            var lo = 0
            var hi = blockCount - 1
            var ans = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (blocks[mid].lastKey >= key) {
                    ans = mid
                    hi = mid - 1
                } else {
                    lo = mid + 1
                }
            }
            return ans
        }

        private fun readBlock(blockIdx: Int): ByteArray {
            blockCache[blockIdx]?.let { return it }
            val meta = blocks[blockIdx]
            val comp = readFullyAt(meta.offset, meta.compLen)
            val raw = ByteArray(meta.rawLen)
            val inflater = Inflater(false)
            try {
                inflater.setInput(comp)
                var outPos = 0
                while (outPos < raw.size && !inflater.finished()) {
                    val n = inflater.inflate(raw, outPos, raw.size - outPos)
                    if (n == 0 && inflater.needsInput()) break
                    outPos += n
                }
            } finally {
                inflater.end()
            }
            blockCache[blockIdx] = raw
            return raw
        }

        private fun readFullyAt(relativeOffset: Long, length: Int): ByteArray {
            val bytes = ByteArray(length)
            val buffer = ByteBuffer.wrap(bytes)
            var pos = baseOffset + relativeOffset
            while (buffer.hasRemaining()) {
                val read = channel.read(buffer, pos)
                if (read < 0) throw EOFException("Unexpected EOF in $sourceName at offset $pos")
                pos += read
            }
            return bytes
        }

        override fun close() {
            try {
                channel.close()
            } finally {
                try {
                    stream.close()
                } finally {
                    extraCloseable?.close()
                }
            }
        }
    }
}
