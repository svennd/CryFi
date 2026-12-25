package be.localbabymonitor.audio

import android.os.SystemClock
import be.localbabymonitor.transport.AudioCodec
import kotlinx.coroutines.*

enum class Phase { IDLE, CAPTURE, REPLAY, DONE, DENIED, FAILED }
data class TestState(val phase: Phase = Phase.IDLE, val levels: Levels? = null,
                     val fault: Fault? = null, val dropped: Int = 0)

suspend fun localTest(audio: AndroidAudio, update: (TestState) -> Unit) {
    val pipeline = Pipeline(SystemClock::elapsedRealtimeNanos)
    val frames = ArrayList<ByteArray>(150)
    var failure = Fault.INPUT
    try {
        update(TestState(Phase.CAPTURE))
        withContext(Dispatchers.Default) {
            pipeline.capture(audio::microphone, 150) { frame ->
                frames.add(AudioCodec.encode(frame))
                if (frame.sequence % 5 == 0L) {
                    val level = levels(frame.pcm)
                    withContext(Dispatchers.Main) { update(TestState(Phase.CAPTURE, level)) }
                }
            }
        }
        if (frames.size != 150) {
            update(TestState(Phase.FAILED, fault = Fault.OVERRUN, dropped = 150 - frames.size))
            return
        }
        failure = Fault.OUTPUT
        update(TestState(Phase.REPLAY))
        withContext(Dispatchers.IO) { pipeline.replay(audio::speaker, frames) }
        update(TestState(Phase.DONE))
    } catch (e: CancellationException) {
        throw e
    } catch (_: SecurityException) {
        update(TestState(Phase.DENIED))
    } catch (e: Exception) {
        update(TestState(Phase.FAILED, fault = (e as? AudioFailure)?.fault ?: failure))
    } finally {
        frames.forEach { it.fill(0) }
        frames.clear()
    }
}
