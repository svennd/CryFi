package be.localbabymonitor

import be.localbabymonitor.audio.*
import be.localbabymonitor.transport.*
import be.localbabymonitor.service.LIVE_PRIME
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test

class PipelineTest {
    private val pipeline = Pipeline(System::nanoTime)
    private fun frame(i: Int) = AudioFrame(i.toLong(), i * 20_000_000L,
        ShortArray(SAMPLES) { (i * SAMPLES + it).toShort() })

    private open class Input : Source {
        var closed = false
        var position = 0
        override fun read(buffer: ShortArray, offset: Int, count: Int): Int {
            val n = minOf(count, 23)
            repeat(n) { buffer[offset + it] = (position++).toShort() }
            return n
        }
        override fun close() { closed = true }
    }

    private open class Output : Sink {
        var closed = false
        var startedAt = -1
        val samples = mutableListOf<Short>()
        var head = 0
        override fun play() { startedAt = samples.size }
        override fun playedSamples(): Int {
            head = minOf(head + SAMPLES, samples.size)
            return head
        }
        override fun write(buffer: ShortArray, offset: Int, count: Int): Int {
            val n = minOf(count, 17)
            repeat(n) { samples.add(buffer[offset + it]) }
            check(samples.size - head <= 10 * SAMPLES)
            return n
        }
        override fun close() { closed = true }
    }

    @Test fun shortReadsAndPartialWritesRoundTrip() = runBlocking {
        val input = Input()
        val output = Output()
        val frames = mutableListOf<ByteArray>()
        pipeline.capture({ input }, 6) { frames.add(AudioCodec.encode(it)) }
        assertTrue(input.closed)
        pipeline.replay({ output }, frames)
        assertEquals(4 * SAMPLES, output.startedAt)
        assertEquals(6 * SAMPLES, output.head)
        assertArrayEquals(ShortArray(output.head) { it.toShort() }, output.samples.toShortArray())
        assertTrue(output.closed)
    }

    @Test fun longPlaybackIsBounded() = runBlocking {
        val output = Output()
        pipeline.playStream({ output }, (0 until 150).asFlow().map(::frame))
        assertEquals(48000, output.head)
    }

    @Test fun livePlaybackPrimesSixFramesAndDrainsInOrder() = runBlocking {
        val output = Output()
        pipeline.playStream({ output }, (0 until 40).asFlow().map(::frame), prime = 6)
        assertEquals(6 * SAMPLES, output.startedAt)
        assertEquals(40 * SAMPLES, output.head)
        assertArrayEquals(ShortArray(output.head) { it.toShort() }, output.samples.toShortArray())
    }

    @Test fun invalidPrimeCannotOpenOutput() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { pipeline.playStream({ error("unexpected open") }, emptyFlow(), prime = 26) }
        }
    }

    @Test fun livePlaybackRidesOutAStallWithinItsBuffer() = runBlocking {
        var clock = 0L
        val output = object : Output() {
            override fun write(buffer: ShortArray, offset: Int, count: Int): Int {
                repeat(count) { samples.add(buffer[offset + it]) }
                return count
            }
        }
        Pipeline { clock }.playStream({ output }, flow {
            repeat(40) {
                if (it == 20) clock += 280_000_000L
                emit(frame(it))
            }
        }, prime = LIVE_PRIME)
        assertEquals(LIVE_PRIME * SAMPLES, output.startedAt)
        assertEquals(40 * SAMPLES, output.head)
    }

    @Test fun failedReadDoesNotInventAudio() {
        val input = object : Input() {
            override fun read(buffer: ShortArray, offset: Int, count: Int) = -2
        }
        val error = assertThrows(AudioFailure::class.java) {
            runBlocking { pipeline.capture({ input }, 1) { fail() } }
        }
        assertEquals(Fault.INPUT, error.fault)
        assertTrue(input.closed)
    }

    @Test fun cancellationReleasesSource() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val input = object : Input() {
            override fun read(buffer: ShortArray, offset: Int, count: Int): Int {
                started.complete(Unit)
                return 0
            }
        }
        val job = launch { pipeline.capture({ input }, 1) { fail() } }
        withTimeout(2000) { started.await() }
        job.cancelAndJoin()
        assertTrue(input.closed)
    }

    @Test fun slowConsumerTriggersOverrun() {
        val input = Input()
        val error = assertThrows(AudioFailure::class.java) {
            runBlocking { pipeline.capture({ input }, CAPTURE_FRAMES + 20) { awaitCancellation() } }
        }
        assertEquals(Fault.OVERRUN, error.fault)
        assertTrue(input.closed)
    }

    @Test fun discontinuityClosesPlayback() {
        val output = Output()
        val error = assertThrows(AudioFailure::class.java) {
            runBlocking { pipeline.playStream({ output }, flowOf(frame(0), frame(2))) }
        }
        assertEquals(Fault.UNDERRUN, error.fault)
        assertTrue(output.closed)
    }

    @Test fun acceptedWritesDoNotProvePlayback() {
        var clock = 0L
        val output = object : Output() {
            override fun playedSamples(): Int {
                clock += 500_000_000
                return 0
            }
        }
        val error = assertThrows(AudioFailure::class.java) {
            runBlocking { Pipeline { clock }.playStream({ output }, (0..4).asFlow().map(::frame)) }
        }
        assertEquals(Fault.STALLED, error.fault)
        assertTrue(output.closed)
    }

    @Test fun failedWriteClosesOutput() {
        val output = object : Output() {
            override fun write(buffer: ShortArray, offset: Int, count: Int) = -2
        }
        val error = assertThrows(AudioFailure::class.java) {
            runBlocking { pipeline.playStream({ output }, flowOf(frame(0))) }
        }
        assertEquals(Fault.OUTPUT, error.fault)
        assertTrue(output.closed)
    }

    @Test fun stalePlaybackStopsBeforeNextFrame() {
        var clock = 0L
        val output = Output()
        val error = assertThrows(AudioFailure::class.java) {
            runBlocking {
                Pipeline { clock }.playStream({ output }, flow {
                    emit(frame(0))
                    clock += 300_000_000L
                    emit(frame(1))
                })
            }
        }
        assertEquals(Fault.UNDERRUN, error.fault)
        assertEquals(SAMPLES, output.samples.size)
        assertTrue(output.closed)
    }

    @Test fun silenceAndFullScaleDoNotOverflow() {
        assertEquals(Levels(-96.0, -96.0), levels(ShortArray(SAMPLES)))
        assertEquals(Levels(0.0, 0.0), levels(ShortArray(SAMPLES) { Short.MIN_VALUE }))
        assertEquals(-6.0206, levels(shortArrayOf(16384, -16384)).rms, 0.0001)
    }
}
