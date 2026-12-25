package be.localbabymonitor.service

import be.localbabymonitor.audio.*
import be.localbabymonitor.monitoring.Beat
import be.localbabymonitor.transport.*
import java.net.Socket
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

private data class Capture(val seq: Long = -1, val time: Long = 0, val level: Levels = Levels(-96.0,-96.0),
                           val drops: Long = 0, val health: Int = 0)

internal suspend fun transmit(wire: Wire, id: Long, extend: () -> Unit,
                             frames: Channel<AudioFrame>, socket: Socket,
                             clock: () -> Long = android.os.SystemClock::elapsedRealtime) = coroutineScope {
    val progress = AtomicReference(Capture())
    val changes = Channel<Unit>(Channel.CONFLATED)
    launch { Monitor.localPower.collect { changes.trySend(Unit) } }
    launch {
        var n = 0L
        while (isActive) {
            val c = progress.get()
            val now = clock()
            val beat = Beat(id, n++, c.seq, if (c.seq < 0) 0 else now - c.time, c.drops,
                Monitor.localPower.value, c.health, (c.level.rms * 100).toInt(), (c.level.peak * 100).toInt())
            wire.send(Kind.STATUS, beat.bytes())
            wire.send(Kind.PING, longBytes(now))
            withTimeoutOrNull(1000) { changes.receive() }
        }
    }
    launch {
        while (isActive) {
            val (kind, body) = wire.receive(Kind.PING, Kind.PONG, Kind.STOP, Kind.ERROR)
            when (kind) {
                Kind.PING -> wire.send(Kind.PONG, body)
                Kind.PONG -> { require(clock() - body.number() in 0..2500); extend() }
                else -> error("Stopped")
            }
        }
    }
    try {
        var first: Long? = null
        for (raw in frames) {
            // Preserve the v1 sequence starting at zero even for late joiners.
            val base = first ?: raw.sequence.also { first = it }
            val frame = raw.copy(sequence = raw.sequence - base)
            val old = progress.get()
            val c = Capture(frame.sequence, frame.captureNs / 1000000, levels(frame.pcm),
                old.drops + frame.sequence - old.seq - 1, 1)
            progress.set(c)
            if (old.seq < 0) changes.trySend(Unit)
            wire.write(AudioCodec.encode(frame))
        }
    } catch (e: AudioFailure) {
        runCatching { wire.send(Kind.ERROR, byteArrayOf(1)) }
        throw e
    } finally {
        // Unblock the sibling reader even if only this writer fell behind.
        socket.close()
    }
}
