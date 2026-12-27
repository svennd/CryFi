package be.localbabymonitor.service

import be.localbabymonitor.audio.*
import be.localbabymonitor.monitoring.Phase
import be.localbabymonitor.transport.AudioFrame
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Five seconds of audio per parent, so a brief Wi-Fi stall does not end its session.
const val HUB_FRAMES = 250

// One capture worker per baby service. Frames are immutable after capture.
// Socket writers drain independent bounded queues outside this lock.
class MicrophoneHub(
    private val scope: CoroutineScope,
    private val capture: suspend (suspend (AudioFrame) -> Unit) -> Unit,
    private val report: (Phase, AudioFrame?, Long) -> Unit
) {
    private val clients = mutableSetOf<Channel<AudioFrame>>()
    private val microphone = Mutex()
    private var worker: Job? = null

    @Synchronized fun subscribe(): Channel<AudioFrame> {
        val queue = Channel<AudioFrame>(HUB_FRAMES)
        clients.add(queue)
        if (worker == null) {
            report(Phase.CONNECTED,null,0)
            worker = scope.launch(start = CoroutineStart.LAZY) {
                val owner = coroutineContext.job
                var previous = -1L
                var drops = 0L
                try {
                    // A fast reconnect must wait for the last AudioRecord to be released.
                    microphone.withLock {
                        capture { frame ->
                            drops += frame.sequence - previous - 1
                            previous = frame.sequence
                            publish(owner,frame,drops)
                        }
                    }
                    error("Capture ended")
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    synchronized(this@MicrophoneHub) {
                        if (worker === owner) {
                            worker = null
                            report(Phase.MIC,null,drops)
                            clients.forEach { it.close(AudioFailure(Fault.INPUT)) }
                            clients.clear()
                        }
                    }
                }
            }
        }
        worker?.start()
        return queue
    }

    @Synchronized private fun publish(owner: Job, frame: AudioFrame, drops: Long) {
        if (worker !== owner) return
        if (frame.sequence % 5 == 0L) report(Phase.CONNECTED,frame,drops)
        val iterator = clients.iterator()
        while (iterator.hasNext()) {
            val queue = iterator.next()
            if (queue.trySend(frame).isFailure) {
                iterator.remove()
                queue.cancel()
            }
        }
        if (clients.isEmpty()) stop()
    }

    @Synchronized fun unsubscribe(queue: Channel<AudioFrame>) {
        if (clients.remove(queue) && clients.isEmpty()) stop()
        queue.cancel()
    }

    private fun stop() {
        worker?.cancel()
        worker = null
        report(Phase.WAITING,null,0)
    }
}
