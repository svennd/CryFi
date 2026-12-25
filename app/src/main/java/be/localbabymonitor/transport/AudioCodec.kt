package be.localbabymonitor.transport

import java.io.DataInputStream
import java.io.InputStream
import java.net.ProtocolException
import java.nio.ByteBuffer
import java.nio.ByteOrder

const val RATE = 16_000
const val SAMPLES = RATE / 50
const val PCM_BYTES = SAMPLES * 2

data class AudioFrame(val sequence: Long, val captureNs: Long, val pcm: ShortArray) {
    init { require(pcm.size == SAMPLES) }
}

object AudioCodec {
    private const val TYPE = 3
    private const val LENGTH = 16 + PCM_BYTES

    fun encode(frame: AudioFrame): ByteArray = ByteBuffer.allocate(6 + LENGTH).apply {
        put(TYPE.toByte())
        put(0)
        putInt(LENGTH)
        putLong(frame.sequence)
        putLong(frame.captureNs)
        order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(frame.pcm)
    }.array()

    fun read(stream: InputStream): AudioFrame {
        val input = DataInputStream(stream)
        if (input.readUnsignedByte() != TYPE || input.readUnsignedByte() != 0 ||
            input.readInt() != LENGTH) throw ProtocolException("Invalid AUDIO header")
        val sequence = input.readLong()
        val timestamp = input.readLong()
        val bytes = ByteArray(PCM_BYTES)
        input.readFully(bytes)
        val pcm = ShortArray(SAMPLES)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm)
        return AudioFrame(sequence, timestamp, pcm)
    }
}
