package be.localbabymonitor.transport

import java.io.*
import java.nio.ByteBuffer

enum class Kind(val size: Int) {
    HELLO(1), PAIR(80), AUDIO(656), AUTH(48), OK(8), STATUS(62), PING(8), PONG(8), STOP(1), ERROR(1)
}

fun packet(kind: Kind, body: ByteArray): ByteArray {
    require(body.size == kind.size)
    return ByteBuffer.allocate(6 + body.size).put((kind.ordinal + 1).toByte())
        .put(0).putInt(body.size).put(body).array()
}

class Wire(input: InputStream, private val output: OutputStream) {
    private val reader = DataInputStream(input)
    fun send(kind: Kind, body: ByteArray) = write(packet(kind, body))
    @Synchronized fun write(bytes: ByteArray) {
        output.write(bytes)
        output.flush()
    }
    fun receive(vararg allowed: Kind): Pair<Kind, ByteArray> {
        val kind = Kind.entries.getOrNull(reader.readUnsignedByte() - 1)
        require(kind != null && kind in allowed && reader.readUnsignedByte() == 0 &&
            reader.readInt() == kind.size)
        return kind to ByteArray(kind.size).also(reader::readFully)
    }
    fun hello() { require(receive(Kind.HELLO).second.single() == 1.toByte()) }
    fun authenticate(credentials: ByteArray, token: ByteArray? = null): ByteArray {
        send(Kind.HELLO, byteArrayOf(1))
        if (token == null) send(Kind.AUTH, credentials) else send(Kind.PAIR, token + credentials)
        return receive(Kind.OK).second
    }
}
