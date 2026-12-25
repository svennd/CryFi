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
        assertEquals(Tone.CAUTION,baby.copy(phase = Phase.WAITING).status().tone)
    }

    @Test fun recoveryAndFaultsHaveDistinctText() {
        val phases = listOf(Phase.LIVE,Phase.NETWORK,Phase.HEARTBEAT,Phase.MIC,Phase.AUDIO,Phase.OUTPUT,Phase.BUFFERING)
        assertEquals(phases.size,phases.map { Snapshot(phase = it).status().title }.distinct().size)
        assertEquals(R.string.alarm_active,Snapshot(phase = Phase.BUFFERING,alarm = true).status().title)
    }

    @Test fun manualAddressAllowsDiscoveryOrNumericEndpoints() {
        for (value in listOf("", "192.168.1.2|8080", "fd00::7|443")) assertTrue(validOverride(value))
        for (value in listOf("localhost|123","1.2.3|4","10.1.2.256|80","::1|0","::1|65536","|5","bad")) {
            assertFalse(validOverride(value))
        }
    }
}
