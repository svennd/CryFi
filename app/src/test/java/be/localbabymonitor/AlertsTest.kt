package be.localbabymonitor

import be.localbabymonitor.audio.Settings
import be.localbabymonitor.monitoring.Phase
import be.localbabymonitor.monitoring.Warning
import be.localbabymonitor.service.*
import org.junit.Assert.*
import org.junit.Test

class AlertsTest {
    @Test fun uniqueChannelsKeepOriginalIds() {
        assertEquals(Alert.entries.size,Alert.entries.map { it.channel }.distinct().size)
        assertEquals("failures",Alert.CONNECTION.channel)
        assertEquals("events",Alert.LOW.channel)
        assertEquals(Alert.CRITICAL,Warning.CRITICAL.alert())
        assertEquals(Alert.LOW,Warning.LOW.alert())
        assertEquals(Alert.DRAIN,Warning.DRAIN.alert())
        assertEquals(Alert.UNPLUG,Warning.UNPLUGGED.alert())
        assertEquals(Alert.ACTIVITY,null.alert())
    }

    @Test fun optionalSwitchesAreIndependentAndNeverChangePlayback() {
        val defaults = Settings()
        assertFalse(defaults.restored)
        assertFalse(defaults.alerts)
        assertTrue(defaults.connected)
        for (event in Alert.entries) {
            val changed = event.setEnabled(defaults,!event.enabled(defaults))
            assertEquals(defaults.playbackOnly(),changed.playbackOnly())
            if (event.critical) {
                assertTrue(event.enabled(changed))
                assertEquals(defaults,changed)
            } else assertNotEquals(event.enabled(defaults),event.enabled(changed))
            for (other in Alert.entries - event) assertEquals(other.enabled(defaults),other.enabled(changed))
        }
    }

    @Test fun faultChangesAndRecoveryAreRoutedOnce() {
        val router = AlarmRouting()
        assertNull(router.update(Phase.STARTING,false))
        assertNull(router.update(Phase.BUFFERING,false))
        assertEquals(Alert.CONNECTED,router.update(Phase.LIVE,false))
        assertNull(router.update(Phase.LIVE,false))
        assertNull(router.update(Phase.HEARTBEAT,false))
        assertNull(router.update(Phase.LIVE,false))
        for (phase in listOf(Phase.HEARTBEAT,Phase.NETWORK,Phase.AUDIO))
            assertEquals(Alert.CONNECTION,router.update(phase,true))
        assertEquals(Alert.MICROPHONE,router.update(Phase.MIC,true))
        assertEquals(Alert.MICROPHONE,router.update(Phase.BUFFERING,true))
        assertEquals(Alert.PLAYBACK,router.update(Phase.OUTPUT,true))
        assertEquals(Alert.PLAYBACK,router.update(Phase.BUFFERING,true))
        assertEquals(Alert.RESTORED,router.update(Phase.LIVE,false))
        assertNull(router.update(Phase.LIVE,false))
    }

    @Test fun firstSoundAfterAnEarlyFaultIsAConnection() {
        val router = AlarmRouting()
        assertEquals(Alert.CONNECTION,router.update(Phase.AUDIO,true))
        assertEquals(Alert.CONNECTED,router.update(Phase.LIVE,false))
        assertNull(router.update(Phase.LIVE,false))
    }
}
