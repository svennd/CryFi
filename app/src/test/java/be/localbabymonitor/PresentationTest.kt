package be.localbabymonitor

import be.localbabymonitor.monitoring.Phase
import be.localbabymonitor.service.Snapshot
import org.junit.Assert.*
import org.junit.Test

class PresentationTest {
    @Test fun acknowledgementDoesNotHideFault() {
        for (phase in Phase.entries) {
            val fault = Snapshot(role = Role.PARENT,phase = phase,alarm = true)
            assertEquals(Tone.CRITICAL,fault.status().tone)
            assertEquals(fault.status(),fault.copy(snoozed = 30000).status())
        }
    }

    @Test fun waitingForFramesIsNotHealthy() {
        val baby = Snapshot(role = Role.BABY,phase = Phase.CONNECTED)
        assertEquals(Tone.QUIET,baby.status().tone)
        assertEquals(Tone.HEALTHY,baby.copy(lastAudio = 100).status().tone)
        assertEquals(Tone.QUIET,baby.copy(phase = Phase.WAITING).status().tone)
    }

    @Test fun parentIsNeverShownAsListeningBeforeLiveSound() {
        // CONNECTED belongs to the baby phone.
        for (phase in Phase.entries - Phase.LIVE - Phase.CONNECTED)
            assertNotEquals(Tone.HEALTHY,Snapshot(role = Role.PARENT,phase = phase,lastAudio = 100).status().tone)
        val waiting = Snapshot(role = Role.PARENT,phase = Phase.STARTING).status()
        assertEquals(Status(R.string.not_listening,R.string.wait_baby,Tone.CAUTION),waiting)
    }

    @Test fun alarmsLeadWithTheActionAndNameOneCause() {
        fun alarm(phase: Phase) = Snapshot(role = Role.PARENT,phase = phase,alarm = true).status()
        val lost = listOf(Phase.NETWORK,Phase.HEARTBEAT,Phase.AUDIO).map(::alarm).distinct().single()
        val faults = listOf(lost,alarm(Phase.MIC),alarm(Phase.OUTPUT))
        for (fault in faults) assertEquals(R.string.check_baby,fault.title)
        assertEquals(3,faults.map { it.detail }.distinct().size)
        assertEquals(R.string.alarm_active,alarm(Phase.BUFFERING).title)
        assertEquals(R.string.mic_help_baby,Snapshot(role = Role.BABY,phase = Phase.MIC).status().detail)
    }

    @Test fun pairingBorderChangesAtHalfTimeAndLastMinute() {
        assertEquals(Tone.HEALTHY,pairingTone(300000))
        assertEquals(Tone.HEALTHY,pairingTone(150001))
        assertEquals(Tone.CAUTION,pairingTone(150000))
        assertEquals(Tone.CAUTION,pairingTone(60001))
        assertEquals(Tone.CRITICAL,pairingTone(60000))
        assertEquals(Tone.CRITICAL,pairingTone(-1))
    }

    @Test fun volumeWarnsOnlyWhenMutedOrVeryLow() {
        assertEquals(Loudness.MUTED,loudness(0,15))
        assertEquals(Loudness.LOW,loudness(1,15))
        assertEquals(Loudness.LOW,loudness(3,15))
        assertEquals(Loudness.FINE,loudness(4,15))
        assertEquals(Loudness.FINE,loudness(25,25))
    }

    @Test fun manualAddressAllowsDiscoveryOrNumericEndpoints() {
        for (value in listOf("", "192.168.1.2|8080", "fd00::7|443")) assertTrue(validOverride(value))
        for (value in listOf("localhost|123","1.2.3|4","10.1.2.256|80","::1|0","::1|65536","|5","bad")) {
            assertFalse(validOverride(value))
        }
    }
}
