package be.localbabymonitor

import be.localbabymonitor.audio.*
import be.localbabymonitor.discovery.sameSubnet
import be.localbabymonitor.monitoring.*
import be.localbabymonitor.monitoring.Phase
import be.localbabymonitor.monitoring.Warning
import be.localbabymonitor.security.*
import be.localbabymonitor.transport.*
import java.io.*
import org.junit.Assert.*
import org.junit.Test

class MonitorTest {
    private val secret = randomBytes(48)
    private val token = randomBytes(32)
    private fun reject(block: () -> Unit) { assertThrows(IllegalArgumentException::class.java, block) }

    @Test fun tokenReplayAndExpiry() {
        val invite = Enrollment(100, token.copyOf())
        reject { invite.accept(99, randomBytes(80)) { fail() } }
        invite.accept(99, token + secret) { assertArrayEquals(digest(secret), it) }
        reject { invite.accept(99, token + secret) { fail() } }
        reject { Enrollment(100, token).accept(100, token + secret) { fail() } }
    }

    @Test fun strictTicketAndAddress() {
        val ticket = Ticket("192.168.10.1", 5001, randomBytes(32), token)
        assertEquals(ticket.export(), Ticket.parse(ticket.export()).export())
        reject { Ticket.parse(ticket.export().replace("5001", "65536")) }
        reject { Ticket.parse(ticket.export() + "!") }
        val a = byteArrayOf(10,0,1,1)
        assertTrue(sameSubnet(a, byteArrayOf(10,0,1,2), 24))
        assertFalse(sameSubnet(a, byteArrayOf(10,0,2,2), 24))
        assertFalse(sameSubnet(a, a, 0))
    }

    @Test fun wireRejectsAudioBeforeAuthentication() {
        fun wire(kind: Kind) = Wire(packet(kind, ByteArray(kind.size)).inputStream(), ByteArrayOutputStream())
        reject { wire(Kind.AUDIO).receive(Kind.AUTH) }
        reject { wire(Kind.HELLO).hello() }
        reject { packet(Kind.AUTH, token) }
    }

    private fun beat(n: Long) = Beat(42, n, n, 5, 0, Power(60,3,1), 1,-3200,-900)
    private fun Health.good(t: Long) {
        status(beat(t), t); raw(t,t); playback(t)
    }
    @Test fun heartbeatCodecAndReplay() {
        val b = beat(1)
        assertEquals(b, Beat.parse(b.bytes()))
        val h = Health(0)
        h.begin(42,0); h.status(b, 5)
        reject { h.status(b, 6) }
        reject { h.status(beat(2).copy(session = 7), 7) }
        assertEquals(5L, h.heartbeat)
    }

    @Test fun independentDeadlinesAndRecovery() {
        for (missing in listOf(Phase.AUDIO, Phase.HEARTBEAT, Phase.OUTPUT)) {
            val h = Health(0)
            h.begin(42,0); h.good(10)
            assertEquals(Phase.LIVE, h.tick(10))
            for (t in listOf(2010L, 5010L)) {
                if (missing != Phase.AUDIO) h.raw(t,t)
                if (missing != Phase.HEARTBEAT) h.status(beat(t),t)
                if (missing != Phase.OUTPUT) h.playback(t)
                assertEquals(missing, h.tick(t))
            }
            assertTrue(h.alarm)
            h.acknowledge(5100)
            assertEquals(35100, h.snoozeUntil)
            h.good(5200); assertEquals(Phase.BUFFERING,h.tick(5200))
            for (i in 6L..9L) { h.good(i*1000); h.tick(i*1000) }
            assertFalse(h.alarm)
        }
    }

    @Test fun reconnectNeverResetsDeadline() {
        val h = Health(0)
        repeat(10) { h.begin(it.toLong(),it*600L); h.disconnect(Phase.NETWORK); h.tick(it*600L) }
        assertTrue(h.alarm)
        assertEquals(listOf(0L,1000,2000,4000,8000,10000), (0..5).map { retryDelay(it,0) })
    }

    @Test fun powerTransitions() {
        val w = PowerWatch()
        w.update(Power(21,3,1),0)
        assertEquals(setOf(Warning.LOW,Warning.UNPLUGGED), w.update(Power(19,1,3),1))
        assertTrue(w.update(Power(18,1,3),2).isEmpty())
        assertEquals(setOf(Warning.CRITICAL),w.update(Power(9,1,3),3))
        w.update(Power(30,3,4),4)
        assertEquals(setOf(Warning.DRAIN), w.update(Power(29,3,4),300004))
    }

    private fun frame(i: Int) = AudioFrame(i.toLong(), i*20000000L, ShortArray(320) { 10000 })
    @Test fun gateDelayBypassAndHold() {
        val gate = Gate()
        val s = Settings(mode = Mode.VOX, mute = false, delayMs = 500)
        repeat(25) { assertNull(gate.process(frame(it),-60.0,s)) }
        assertEquals(1000, gate.process(frame(25),-60.0,s)!!.pcm.last().toInt())
        repeat(8) { gate.process(frame(26+it),-30.0,s) }
        assertTrue(gate.passing)
        for (i in 34..51) {
            val result = gate.process(frame(i),-60.0,s)!!
            assertEquals(i-25L, result.sequence)
            assertEquals(10000, result.pcm.first().toInt())
        }
        assertEquals(52L, gate.process(frame(52),-80.0, Settings())!!.sequence)
    }

    @Test fun calibrationAndNoDrift() {
        assertNull(baseline(emptyList()))
        assertNull(baseline(List(1000) { if (it < 500) -60.0 else -35.0 }))
        val base = baseline(List(1000) { if (it < 900) -55.0 else -10.0 })
        assertEquals(-55, base)
        val s = Settings(Mode.VOX,automatic=true,baseline=base)
        val gate = Gate()
        repeat(1000) { gate.process(frame(it),-20.0,s) }
        assertEquals(-47,s.limit())
        assertTrue(gate.passing)
    }

    @Test fun activityCooldown() {
        val d = ActivityDetector()
        val s = Settings(alerts = true,alertMs = 100)
        assertEquals(1, (0..100).count { d.detect(-25.0,it*20L,s) })
        assertFalse(d.detect(-80.0,50000,s))
    }

    @Test fun stalledCaptureCannotHideBehindNewStatusMessages() {
        val h = Health(0)
        h.begin(42,0)
        h.good(10)
        h.tick(10)
        for (now in listOf(2020L, 3100L, 5010L)) {
            h.raw(now, now)
            h.playback(now)
            h.status(beat(now).copy(sequence = 10), now)
            assertEquals(Phase.AUDIO, h.tick(now))
        }
        assertTrue(h.alarm)
        assertTrue(h.needsReset(5010,0))
    }

    @Test fun micFailureAlarmsImmediatelyAndSnoozeExpires() {
        val h = Health(0)
        h.begin(42,0)
        h.status(beat(1).copy(capture = 2), 1)
        assertEquals(Phase.MIC,h.tick(1))
        assertTrue(h.alarm)
        h.acknowledge(100)
        h.acknowledge(200)
        assertEquals(30100L,h.snoozeUntil)
        assertEquals(Phase.MIC,h.tick(30101))
        assertTrue(h.alarm)
    }

    @Test fun droppedShortNoiseDoesNotOpenGate() {
        val gate = Gate()
        val s = Settings(mode = Mode.VOX, delayMs = 0)
        repeat(5) { gate.process(frame(it),-10.0,s) }
        assertFalse(gate.passing)
        repeat(10) { gate.process(frame(5+it),-40.0,s) }
        assertTrue(gate.passing)
        repeat(200) { gate.process(frame(15+it),-70.0,s) }
        assertFalse(gate.passing)
    }

    @Test fun peerRecordContainsNoEnrollmentToken() {
        val ticket = Ticket("fd00::1",5001,randomBytes(32),token)
        val saved = Peer(ticket.pin, secret, be.localbabymonitor.discovery.Endpoint(ticket.host,ticket.port), ticket.identifier)
        val peer = Peer.unpack(saved.pack())
        assertArrayEquals(ticket.pin, peer.pin)
        assertArrayEquals(secret, peer.credentials)
        assertEquals(ticket.id, peer.id)
        assertEquals(ticket.host, peer.address.host)
        assertEquals(92 + "fd00::1|5001".length, saved.pack().size)
    }
}
