package be.localbabymonitor

import be.localbabymonitor.audio.AudioFailure
import be.localbabymonitor.monitoring.*
import be.localbabymonitor.monitoring.Phase
import be.localbabymonitor.security.*
import be.localbabymonitor.service.*
import be.localbabymonitor.transport.*
import java.io.Closeable
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test

class ParentsTest {
    @Test fun startupStaysQuietUntilAuthenticatedAndReconnectDoesNotDisarm() {
        val health = Health(0) { 4800 }
        repeat(30) {
            health.disconnect(Phase.NETWORK)
            assertEquals(Phase.STARTING,health.tick(it*10000L))
            assertFalse(health.alarm)
        }
        health.begin(5,300000)
        assertEquals(Phase.BUFFERING,health.tick(300010))
        assertFalse(health.needsReset(300010,290000))
        health.status(Beat(5,0,1,0,0,Power(),1,-6000,-5000),300100)
        health.raw(1,300100)
        health.playback(300100)
        assertEquals(Phase.LIVE,health.tick(300100))
        health.disconnect(Phase.NETWORK)
        health.begin(6,304700)
        health.disconnect(Phase.NETWORK)
        health.tick(304900)
        assertTrue(health.alarm)
    }

    @Test fun legacyParentSurvivesEnrollmentRenameAndRevocation() {
        val first = randomBytes(48)
        val second = randomBytes(48)
        val old = Parents.read(digest(first))
        val id = old.authenticate(first)
        val records = old.add(digest(second)).edit(id,"Living room")
        val restored = Parents.read(records.pack())
        assertEquals(listOf(Phone(id,"Living room"),Phone(pairingId(digest(second)))),restored.phones)
        val remaining = restored.edit(id,null)
        assertThrows(NoSuchElementException::class.java) { remaining.authenticate(first) }
        assertNull(remaining.edit(remaining.authenticate(second),null).pack())
        assertThrows(IllegalArgumentException::class.java) { old.add(digest(first)) }
        assertThrows(IllegalArgumentException::class.java) { Parents.read(byteArrayOf(1,0)) }
        assertThrows(IllegalArgumentException::class.java) { Parents.read(records.pack()!! + 0.toByte()) }
    }

    @Test fun returningParentReplacesItsSessionAndFifthIsRejected() {
        val access = ParentAccess()
        var bytes: ByteArray? = null
        var closed = 0
        val credentials = List(MAX_PARENTS) { randomBytes(48) }
        val sockets = credentials.map { Closeable { closed++ } }
        for ((i,secret) in credentials.withIndex()) {
            access.add(digest(secret),{ bytes },{ bytes = it })
            access.join(secret,sockets[i]) { bytes }
        }
        assertEquals(MAX_PARENTS,access.connected.value.size)
        val returning = Closeable {}
        val id = access.join(credentials.first(),returning) { bytes }
        assertEquals(1,closed)
        // The replaced session finishing late must not mark the new one offline.
        access.leave(id,sockets.first())
        assertEquals(MAX_PARENTS,access.connected.value.size)
        assertThrows(NoSuchElementException::class.java) { access.join(randomBytes(48),Closeable {}) { bytes } }
        assertEquals(1,closed)
        assertThrows(IllegalArgumentException::class.java) { access.add(randomBytes(32),{ bytes },{ bytes = it }) }
        assertEquals(MAX_PARENTS,access.phones { bytes }.size)
    }

    @Test fun slowListenerCannotBlockOthersAndLastExitReleasesInput() = runBlocking {
        withTimeout(4000) {
            val input = Channel<AudioFrame>()
            var starts = 0
            val stopped = CompletableDeferred<Unit>()
            val hub = MicrophoneHub(this,{ send ->
                starts++
                try { for (frame in input) send(frame) }
                finally { stopped.complete(Unit) }
            }) { _,_,_ -> }
            val fast = hub.subscribe()
            val slow = hub.subscribe()
            repeat(HUB_FRAMES + 1) {
                val frame = AudioFrame(it.toLong(),0,ShortArray(SAMPLES))
                input.send(frame)
                assertSame(frame,fast.receive())
            }
            // It survived the full queue, then the next frame closed it.
            assertTrue(slow.tryReceive().isClosed)
            assertEquals(1,starts)
            assertFalse(stopped.isCompleted)
            hub.unsubscribe(fast)
            stopped.await()
        }
    }

    @Test fun captureFailureReachesEveryListener() = runBlocking {
        withTimeout(4000) {
            val hub = MicrophoneHub(this,{ error("Microphone failed") }) { _,_,_ -> }
            val clients = List(3) { hub.subscribe() }
            for (client in clients) assertTrue(client.receiveCatching().exceptionOrNull() is AudioFailure)
        }
    }
}
