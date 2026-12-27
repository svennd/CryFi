package be.localbabymonitor

import android.app.KeyguardManager
import android.content.Context
import android.os.SystemClock.elapsedRealtime
import be.localbabymonitor.audio.*
import be.localbabymonitor.monitoring.*
import be.localbabymonitor.monitoring.Phase
import be.localbabymonitor.service.*
import be.localbabymonitor.transport.AudioFrame
import be.localbabymonitor.transport.SAMPLES
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

/** Uses a short alarm delay. Explicit opt-in on a spare phone. Exercise the service alarm loop with simulated progress. */
fun lockedAlarmChecks(context: Context, skipHeartbeat: Boolean): String = runBlocking {
    val manager = context.channels()
    val keyguard = context.getSystemService(KeyguardManager::class.java)
    val report = mutableListOf<String>()
    check(manager.areNotificationsEnabled())
    for (failure in listOf(Phase.HEARTBEAT,Phase.AUDIO,Phase.OUTPUT)) {
        if (skipHeartbeat && failure == Phase.HEARTBEAT) continue
        check(keyguard.isKeyguardLocked) { "Lock test device before starting" }
        val state = MutableStateFlow(Snapshot(Role.PARENT,Phase.STARTING))
        val start = elapsedRealtime()
        val h = Health(start) { 4800 }
        h.begin(1,start)
        val gate = Gate()
        val settings = Settings(mode = Mode.VOX)
        val worker = launch { context.watchdog(h,manager,state) }
        try {
            var index = 0L
            var lastBeat = -1000L
            var lastGood = start
            withTimeout(9000) {
                while (!state.value.alarm) {
                    val now = elapsedRealtime()
                    val healthy = now-start < 2000
                    if (healthy) lastGood = now
                    if (now-lastBeat >= 1000 && (healthy || failure != Phase.HEARTBEAT)) {
                        h.status(Beat(1,index,index,0,0,Power(),1,-8000,-8000),now)
                        lastBeat = now
                    }
                    if (healthy || failure != Phase.AUDIO) {
                        h.raw(index,now)
                        val frame = AudioFrame(index,now*1000000,ShortArray(SAMPLES) { 3 })
                        val level = levels(frame.pcm)
                        gate.process(frame,level.rms,settings,level.peak)?.let {
                            check(it.pcm.all { v -> v == 0.toShort() })
                            if (healthy || failure != Phase.OUTPUT) h.playback(now)
                        }
                        check(!gate.passing)
                    }
                    if (index == 80L) check(state.value.phase == Phase.LIVE)
                    index++
                    delay(20)
                }
            }
            check(state.value.phase == failure)
            val lost = if (failure == Phase.HEARTBEAT) lastBeat else lastGood
            val elapsed = elapsedRealtime()-lost
            delay(1000)
            val expected = if (failure == Phase.OUTPUT) Alert.PLAYBACK else Alert.CONNECTION
            check(manager.activeNotifications.any { it.id == 2 && it.notification.channelId == expected.channel })
            check(keyguard.isKeyguardLocked)
            report += "$failure locked, alarm after $elapsed ms"
            delay(10000)
        } finally {
            worker.cancelAndJoin()
            manager.cancel(2)
        }
        delay(2500)
    }
    report.joinToString("\n")
}

// Inspect actual Android channels and build each notification without sending it.
fun verifyChannels(context: Context) {
    val manager = context.channels()
    val originals = Alert.entries.associateWith { manager.getNotificationChannel(it.channel) }
    context.channels()
    for ((alert,original) in originals) {
        val channel = manager.getNotificationChannel(alert.channel)
        check(channel.name == context.getString(alert.title))
        check(channel.sound == original.sound && channel.shouldVibrate() == original.shouldVibrate())
        val notice = context.alertNotice(alert,"test").build()
        check(notice.channelId == alert.channel)
        check((notice.category == android.app.Notification.CATEGORY_ALARM) == alert.critical)
    }
}
