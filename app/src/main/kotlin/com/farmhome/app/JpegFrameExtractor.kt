package com.farmhome.app

import java.io.ByteArrayOutputStream

class JpegFrameExtractor(private val maxBufferedBytes: Int = 8 * 1024 * 1024) {
    private val pending = ByteArrayOutputStream(128 * 1024)

    @Synchronized
    fun feed(chunk: ByteArray, offset: Int = 0, length: Int = chunk.size): List<ByteArray> {
        if (length <= 0) return emptyList()
        pending.write(chunk, offset, length)
        var bytes = pending.toByteArray()
        val frames = mutableListOf<ByteArray>()
        var searchFrom = 0
        var consumed = 0

        while (searchFrom + 1 < bytes.size) {
            val start = indexOf(bytes, byteArrayOf(0xff.toByte(), 0xd8.toByte()), searchFrom)
                .takeIf { it >= 0 } ?: break
            val end = indexOf(bytes, byteArrayOf(0xff.toByte(), 0xd9.toByte()), start + 2)
                .takeIf { it >= 0 } ?: break
            frames += bytes.copyOfRange(start, end + 2)
            consumed = end + 2
            searchFrom = consumed
        }

        if (consumed > 0) {
            pending.reset()
            pending.write(bytes, consumed, bytes.size - consumed)
            bytes = pending.toByteArray()
        }
        if (bytes.size > maxBufferedBytes) {
            val lastStart = indexOf(
                bytes,
                byteArrayOf(0xff.toByte(), 0xd8.toByte()),
                (bytes.size - maxBufferedBytes / 2).coerceAtLeast(0),
            )
            pending.reset()
            if (lastStart >= 0) pending.write(bytes, lastStart, bytes.size - lastStart)
        }
        return frames
    }

    @Synchronized
    fun reset() {
        pending.reset()
    }

    private fun indexOf(source: ByteArray, target: ByteArray, from: Int): Int {
        if (target.isEmpty() || source.size < target.size) return -1
        var index = from.coerceAtLeast(0)
        val last = source.size - target.size
        while (index <= last) {
            var match = true
            for (offset in target.indices) {
                if (source[index + offset] != target[offset]) {
                    match = false
                    break
                }
            }
            if (match) return index
            index++
        }
        return -1
    }
}
