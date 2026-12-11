package com.farmhome.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class JpegFrameExtractorTest {
    private val first = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 1, 2, 3, 0xff.toByte(), 0xd9.toByte())
    private val second = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 9, 8, 0xff.toByte(), 0xd9.toByte())

    @Test
    fun extractsMultipleFramesFromOneChunk() {
        val extractor = JpegFrameExtractor()
        val frames = extractor.feed(first + second)
        assertEquals(2, frames.size)
        assertArrayEquals(first, frames[0])
        assertArrayEquals(second, frames[1])
    }

    @Test
    fun assemblesFrameAcrossChunks() {
        val extractor = JpegFrameExtractor()
        assertEquals(0, extractor.feed(first.copyOfRange(0, 3)).size)
        val frames = extractor.feed(first.copyOfRange(3, first.size))
        assertEquals(1, frames.size)
        assertArrayEquals(first, frames[0])
    }

    @Test
    fun ignoresNonJpegMultipartHeaders() {
        val extractor = JpegFrameExtractor()
        val chunk = "--frame\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray() + first
        val frames = extractor.feed(chunk)
        assertEquals(1, frames.size)
    }
}
