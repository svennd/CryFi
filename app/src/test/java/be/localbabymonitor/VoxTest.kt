package be.localbabymonitor

import be.localbabymonitor.audio.*
import be.localbabymonitor.data.resolveRole
import be.localbabymonitor.monitoring.*
import be.localbabymonitor.monitoring.Phase
import be.localbabymonitor.service.Snapshot
import be.localbabymonitor.transport.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class VoxTest {
    private val vox = Settings(mode = Mode.VOX)
    private fun tone(i: Int, amplitude: Int) = AudioFrame(i.toLong(),i*20000000L,
        ShortArray(SAMPLES) { (amplitude*sin(2*PI*200*it/RATE)).roundToInt().toShort() })
    private fun Gate.feed(frame: AudioFrame, settings: Settings = vox): AudioFrame? {
        val level = levels(frame.pcm)
        return process(frame,level.rms,settings,level.peak)
    }

    @Test fun rememberedRoleWinsAndSingleLegacyPairIsInferred() {
        assertNull(resolveRole(null,emptySet()))
        assertNull(resolveRole(null,Role.entries.toSet()))
        for (role in Role.entries) {
            assertEquals(role,resolveRole(null,setOf(role)))
            assertEquals(role,resolveRole(role.name,Role.entries.toSet()))
            assertEquals(role,resolveRole(role.name,emptySet()))
        }
    }

    @Test fun migrateLegacyChoices() {
        val s = Settings(threshold = -39, baseline = -55)
        assertEquals(Mode.CONTINUOUS,s.migrate("CONTINUOUS").mode)
        assertEquals(s.copy(mode = Mode.VOX),s.migrate("FIXED"))
        val adaptive = s.migrate("ADAPTIVE")
        assertTrue(adaptive.automatic)
        assertEquals(-47,adaptive.limit())
        assertEquals(adaptive,adaptive.migrate("VOX"))
        for (baseline in listOf(null,-96,-10)) {
            val invalid = s.copy(baseline = baseline).migrate("ADAPTIVE")
            assertEquals(Mode.CONTINUOUS,invalid.mode)
            assertFalse(invalid.automatic)
            assertTrue(invalid.calibrationInvalid)
        }
    }

    @Test fun sensitivityLowersBothThresholdsMonotonically() {
        for (s in listOf(vox,vox.copy(automatic = true,baseline = -57))) {
            val limits = (0..100).map { s.withSensitivity(it/100f).limit() }
            assertTrue(limits.first() > limits.last())
            assertTrue(limits.zipWithNext().all { (a,b) -> a >= b })
            assertEquals(s.limit(),s.withSensitivity(s.sensitivity).limit())
        }
    }

    @Test fun quietIsMutedThenSoftOnsetSurvivesDelayAndHolds() {
        val gate = Gate()
        val sensitive = vox.withSensitivity(.8f)
        repeat(75) {
            val result = gate.feed(tone(it,10),sensitive)
            if (it < 50) assertNull(result) else assertTrue(result!!.pcm.all { sample -> sample == 0.toShort() })
        }
        val first = tone(75,120)
        repeat(7) { gate.feed(tone(75+it,120),sensitive) }
        assertTrue(gate.passing)
        for (i in 82..231) {
            val result = gate.feed(tone(i,10),sensitive)!!
            if (i == 125) assertArrayEquals(first.pcm,result.pcm)
            if (i < 231) assertTrue(gate.passing)
        }
        assertFalse(gate.passing)
        val current = tone(232,25)
        assertSame(current,gate.feed(current,Settings()))
        assertNull(gate.feed(tone(233,10),sensitive))
    }

    @Test fun briefPeakAndHysteresis() {
        val gate = Gate()
        val impulse = tone(0,0).also { it.pcm[100] = 3000 }
        gate.feed(impulse)
        assertTrue(gate.passing)
        repeat(180) { gate.feed(tone(it+1,200)) }
        assertTrue(gate.passing)
        assertEquals(vox.playbackOnly(),vox.copy(alerts = true,unplug = false).playbackOnly())
    }

    @Test fun watchdogsRemainIndependentWithSilentOutput() {
        for (failure in listOf(Phase.AUDIO,Phase.OUTPUT,Phase.HEARTBEAT)) {
            val h = Health(0) { 4800 }
            h.begin(1,0)
            val gate = Gate()
            for (i in 0..400) {
                val now = i*20L
                val good = i <= 100
                if (i%50 == 0 && (good || failure != Phase.HEARTBEAT))
                    h.status(Beat(1,i.toLong(),i.toLong(),0,0,Power(),1,-7300,-7000),now)
                if (good || failure != Phase.AUDIO) {
                    h.raw(i.toLong(),now)
                    gate.feed(tone(i,10))?.let {
                        assertTrue(it.pcm.all { sample -> sample == 0.toShort() })
                        if (good || failure != Phase.OUTPUT) h.playback(now)
                    }
                }
                val phase = h.tick(now)
                assertFalse(gate.passing)
                if (i == 100) assertEquals(Phase.LIVE,phase)
                if (i >= 200) assertEquals(failure,phase)
                if (i >= 340) {
                    assertTrue(h.alarm)
                    val status = Snapshot(Role.PARENT,phase,alarm = h.alarm).status(Mode.VOX)
                    assertEquals(Tone.CRITICAL,status.tone)
                    assertNotEquals(R.string.wait_sound,status.detail)
                }
            }
        }
    }
}
