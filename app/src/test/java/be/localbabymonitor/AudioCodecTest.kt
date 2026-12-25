package be.localbabymonitor

import be.localbabymonitor.transport.*
import java.io.*
import java.net.ProtocolException
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class AudioCodecTest {
    private val samples = ShortArray(SAMPLES) { (it * 367 - 32768).toShort() }
    private val bytes = AudioCodec.encode(AudioFrame(1, 257, samples))

    @Test fun exactWireOrderAndLength() {
        assertEquals(662, bytes.size)
        assertArrayEquals(byteArrayOf(3, 0, 0, 0, 2, -112, 0, 0, 0, 0, 0, 0, 0, 1,
            0, 0, 0, 0, 0, 0, 1, 1, 0, -128, 111, -127), bytes.copyOf(26))
    }

    @Test fun fragmentedReadsPreserveFrameBoundaries() {
        val stream = object : ByteArrayInputStream(bytes + bytes) {
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(3, len))
        }
        repeat(2) {
            val result = AudioCodec.read(stream)
            assertEquals(1L, result.sequence)
            assertEquals(257L, result.captureNs)
            assertArrayEquals(samples, result.pcm)
        }
        assertEquals(-1, stream.read())
    }

    @Test fun everyTruncationIsRejected() {
        for (i in bytes.indices) assertThrows(EOFException::class.java) {
            AudioCodec.read(bytes.inputStream(0, i))
        }
    }

    @Test fun rejectsBadHeadersBeforeReadingPayload() {
        val header = bytes.copyOf(6)
        for (size in listOf(-1, 0, 655, 657, 4097, Int.MAX_VALUE)) {
            ByteBuffer.wrap(header).putInt(2, size)
            assertThrows(ProtocolException::class.java) { AudioCodec.read(header.inputStream()) }
        }
        for (offset in 0..1) {
            val invalid = bytes.copyOf(6)
            invalid[offset] = 7
            assertThrows(ProtocolException::class.java) { AudioCodec.read(invalid.inputStream()) }
        }
    }

    @Test fun refusesWrongSampleCount() {
        assertThrows(IllegalArgumentException::class.java) { AudioFrame(0, 0, ShortArray(319)) }
    }
}
