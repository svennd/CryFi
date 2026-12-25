package be.localbabymonitor.service

import android.os.SystemClock.elapsedRealtime
import be.localbabymonitor.Role
import be.localbabymonitor.audio.*
import be.localbabymonitor.monitoring.*
import be.localbabymonitor.monitoring.Phase
import kotlinx.coroutines.flow.*

data class Snapshot(
    val role: Role? = null, val phase: Phase = Phase.OFF, val endpoint: String = "",
    val power: Power = Power(), val lastPower: Long = 0, val lastAudio: Long = 0,
    val rms: Double = -96.0, val passing: Boolean = false, val alarm: Boolean = false,
    val snoozed: Long = 0, val route: Int = 0, val rtt: Long = -1, val drops: Long = 0,
    val lastPlayback: Long = 0, val queued: Int = 0, val captureState: Int = 0,
    val parents: Int = 0, val reconnects: Int = 0, val calibration: Int = 0, val proposed: Int? = null, val filterError: Boolean = false
)
object Monitor {
    val state = MutableStateFlow(Snapshot())
    val settings = MutableStateFlow(Settings())
    val localPower = MutableStateFlow(Power())
    @Volatile var health: Health? = null
    @Volatile var retry = false
    @Volatile var manual: String = ""
    fun acknowledge() = health?.acknowledge(elapsedRealtime())
}
