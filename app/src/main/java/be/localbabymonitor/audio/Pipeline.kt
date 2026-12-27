package be.localbabymonitor.audio

import be.localbabymonitor.transport.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import java.io.Closeable
import kotlinx.coroutines.flow.*
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.*

enum class Fault { INPUT, SILENCED, OUTPUT, FOCUS, ROUTE, OVERRUN, UNDERRUN, STALLED, DEAD }
class AudioFailure(val fault: Fault) : Exception(fault.name)

interface Source : Closeable {
    fun read(buffer: ShortArray, offset: Int, count: Int): Int
}

interface Sink : Closeable {
    fun write(buffer: ShortArray, offset: Int, count: Int): Int
    fun play()
    fun playedSamples(): Int
}

data class Levels(val rms: Double, val peak: Double)

fun levels(pcm: ShortArray): Levels {
    require(pcm.isNotEmpty())
    var energy = 0.0
    var peak = 0
    for (sample in pcm) {
        val magnitude = abs(sample.toInt())
        peak = max(peak, magnitude)
        energy += magnitude.toDouble() * magnitude
    }
    fun db(value: Double) = max(-96.0, 20 * log10(value / 32768))
    return Levels(db(sqrt(energy / pcm.size)), db(peak.toDouble()))
}

// One second, enough for a slow phone that briefly stops scheduling the app.
const val CAPTURE_FRAMES = 50

class Pipeline(private val nowNs: () -> Long) {
    private suspend fun transfer(buffer: ShortArray, failure: Fault,
                                 io: (ShortArray, Int, Int) -> Int) {
        var offset = 0
        val start = nowNs()
        while (offset < buffer.size) {
            currentCoroutineContext().ensureActive()
            if (nowNs() - start >= 1_000_000_000L) throw AudioFailure(Fault.STALLED)
            val count = io(buffer, offset, buffer.size - offset)
            if (count !in 0..buffer.size - offset) throw AudioFailure(failure)
            if (count == 0) delay(3)
            offset += count
        }
    }

    // Only the capture worker touches the source. A slow consumer cannot block it.
    suspend fun capture(open: () -> Source, frames: Int = Int.MAX_VALUE, consume: suspend (AudioFrame) -> Unit) =
        coroutineScope {
            val dropped = AtomicInteger()
            val queue = Channel<AudioFrame>(CAPTURE_FRAMES, BufferOverflow.DROP_OLDEST) { dropped.incrementAndGet() }
            val producer = launch(Dispatchers.IO) {
                try {
                    open().use { source ->
                        repeat(frames) { index ->
                            val pcm = ShortArray(SAMPLES)
                            transfer(pcm, Fault.INPUT, source::read)
                            queue.send(AudioFrame(index.toLong(), nowNs(), pcm))
                            if (dropped.get() >= 3) throw AudioFailure(Fault.OVERRUN)
                        }
                    }
                } finally {
                    queue.close()
                }
            }
            try {
                for (frame in queue) {
                    consume(frame)
                    // Only a consumer that stays stuck is a fault, not rare drops over a whole night.
                    dropped.set(0)
                }
                producer.join()
            } finally {
                producer.cancel()
                queue.cancel()
            }
        }

    // Local replay primes 80 ms and live audio 300 ms. Outstanding audio, including
    // AudioTrack, stays within 200 ms or 60 ms above the primed amount.
    suspend fun replay(open: () -> Sink, frames: List<ByteArray>) {
        require(frames.size >= 4)
        playStream(open, frames.asFlow().map { AudioCodec.read(it.inputStream()) })
    }

    suspend fun playStream(open: () -> Sink, incoming: Flow<AudioFrame>, prime: Int = 4) {
        require(prime in 4..25)
        val outstanding = maxOf(10, prime + 3)
        val patience = maxOf(250, prime * 30) * 1_000_000L
        open().use { sink ->
            var lastHead = 0L
            var previous = 0
            var movedAt = nowNs()
            suspend fun awaitHead(target: Long) {
                while (lastHead < target) {
                    currentCoroutineContext().ensureActive()
                    val head = sink.playedSamples()
                    // Android exposes an unsigned 32-bit sample counter as Int.
                    val advanced = (head - previous).toUInt().toLong()
                    if (advanced > RATE * 2) throw AudioFailure(Fault.OUTPUT)
                    if (advanced > 0) movedAt = nowNs()
                    lastHead += advanced
                    previous = head
                    if (nowNs() - movedAt >= 1_000_000_000L) throw AudioFailure(Fault.STALLED)
                    if (lastHead < target) delay(3)
                }
            }
            var index = 0L
            var lastSequence: Long? = null
            var lastArrival = nowNs()
            incoming.collect { frame ->
                val arrival = nowNs()
                lastSequence?.let {
                    if (frame.sequence != it + 1 || arrival - lastArrival > patience)
                        throw AudioFailure(Fault.UNDERRUN)
                }
                lastSequence = frame.sequence
                lastArrival = arrival
                awaitHead((index + 1 - outstanding) * SAMPLES)
                transfer(frame.pcm, Fault.OUTPUT, sink::write)
                if (++index == prime.toLong()) {
                    sink.play()
                    movedAt = nowNs()
                }
            }
            if (index < prime) throw AudioFailure(Fault.UNDERRUN)
            awaitHead(index * SAMPLES)
        }
    }
}
