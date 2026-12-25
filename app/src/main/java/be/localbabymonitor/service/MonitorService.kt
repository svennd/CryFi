package be.localbabymonitor.service

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import android.os.SystemClock.elapsedRealtime
import be.localbabymonitor.*
import be.localbabymonitor.audio.AudioFailure
import be.localbabymonitor.audio.Mode
import be.localbabymonitor.audio.Fault
import be.localbabymonitor.monitoring.*
import be.localbabymonitor.monitoring.Warning
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

fun Phase.label() = when (this) {
    Phase.OFF -> R.string.inactive
    Phase.STARTING -> R.string.starting
    Phase.WAITING -> R.string.waiting
    Phase.CONNECTED -> R.string.connected
    Phase.BUFFERING -> R.string.buffering
    Phase.LIVE -> R.string.live
    Phase.NETWORK -> R.string.network
    Phase.HEARTBEAT -> R.string.no_beat
    Phase.AUDIO -> R.string.no_audio
    Phase.MIC -> R.string.mic_error
    Phase.OUTPUT -> R.string.output_error
    Phase.ERROR -> R.string.failed
}

fun Intent.power(): Power {
    fun extra(key: String) = getIntExtra(key, -1)
    val scale = extra("scale")
    val level = extra("level")
    val source = when (extra("plugged")) {
        -1 -> 0; 0 -> 1; 1 -> 2; 2 -> 3; 4 -> 4; 8 -> 5; else -> 6
    }
    val state = when (extra("status")) {
        2 -> 1; 5 -> 2; 3 -> 3; 4 -> if (source > 1) 4 else 3; else -> 0
    }
    return Power(if (scale > 0 && level in 0..scale) level * 100 / scale else -1, source, state,
        if (!hasExtra("present")) 0 else if (getBooleanExtra("present", false)) 1 else 2,
        extra("health"), getIntExtra("temperature", Int.MIN_VALUE))
}

const val ALERTS = "failures"
const val SERVICE = "monitor"
const val EVENTS = "events"
fun Context.channels(): NotificationManager {
    val manager = getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel(SERVICE, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW))
    manager.createNotificationChannel(NotificationChannel(ALERTS, getString(R.string.alert_channel),
        NotificationManager.IMPORTANCE_HIGH).apply {
        enableVibration(true)
        setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
    })
    manager.createNotificationChannel(NotificationChannel(EVENTS, getString(R.string.events), NotificationManager.IMPORTANCE_DEFAULT))
    return manager
}

fun Context.notice(channel: String, text: String): Notification.Builder {
    val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    return Notification.Builder(this, channel).setSmallIcon(R.drawable.monitor_symbol)
        .setContentTitle(getString(R.string.app_name)).setContentText(text)
        .setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open)
        .setVisibility(Notification.VISIBILITY_PRIVATE)
}

class MonitorService : Service() {
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var manager: NotificationManager
    private val state = Monitor.state
    private var running = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Monitor.localPower.value = intent.power()
        }
    }

    override fun onBind(intent: Intent?) = null
    override fun onCreate() {
        super.onCreate()
        manager = channels()
        registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let {
            Monitor.localPower.value = it.power()
        }
    }

    private fun ongoing(text: String): Notification {
        val stop = PendingIntent.getService(this, 0, Intent(this, MonitorService::class.java)
            .setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        return notice(SERVICE,text).setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop_monitor), stop).build()).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        if (running) return START_NOT_STICKY
        val role = Role.entries.firstOrNull { it.name == intent?.action }
        if (role == null) { stopSelf(); return START_NOT_STICKY }
        try {
            val n = ongoing(getString(R.string.starting))
            if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, if (role == Role.BABY)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(1, n)
        } catch (_: RuntimeException) {
            state.value = Snapshot(phase = Phase.ERROR)
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        Monitor.retry = false
        state.value = Snapshot(role, Phase.STARTING)
        val health = Health(elapsedRealtime())
        Monitor.health = health
        worker.launch {
            combine(state, Monitor.settings) { snapshot, settings ->
                val status = snapshot.status()
                val detail = if (snapshot.phase == Phase.LIVE && !snapshot.alarm) when (settings.mode) {
                    Mode.CONTINUOUS -> R.string.live_help
                    Mode.FIXED -> R.string.fixed
                    Mode.ADAPTIVE -> R.string.adaptive
                } else status.detail
                getString(R.string.status_line,getString(status.title),getString(detail))
            }.distinctUntilChanged().collect {
                if (isActive) manager.notify(1, ongoing(it))
            }
        }
        if (role == Role.PARENT) {
            worker.launch { watchdog(health) }
            worker.launch {
                val watch = PowerWatch()
                Monitor.localPower.collect { power ->
                    if (watch.update(power, elapsedRealtime()).any { it == Warning.LOW || it == Warning.CRITICAL })
                        event(R.string.parent_battery)
                }
            }
        }
        worker.launch {
            var attempts = 0
            var stream: Stream? = null
            while (isActive) {
                val started = elapsedRealtime()
                var reason = Phase.NETWORK
                try {
                    val session = stream ?: Stream(applicationContext, ::warning).also { stream = it }
                    if (role == Role.BABY) session.serve() else session.listen(health)
                } catch (e: CancellationException) { throw e }
                catch (e: AudioFailure) { reason = if (e.fault == Fault.INPUT) Phase.MIC else Phase.OUTPUT }
                catch (e: Exception) { android.util.Log.w("LocalMonitor", "Session ended: ${e.javaClass.simpleName}") }
                ensureActive()
                if (role == Role.PARENT) {
                    health.disconnect(reason)
                    state.update { it.copy(calibration = if (it.calibration > 0) -1 else it.calibration) }
                } else state.update { it.copy(phase = Phase.NETWORK, endpoint = "") }
                if (elapsedRealtime() - started > 15000) attempts = 0
                val deadline = elapsedRealtime() + retryDelay(attempts++)
                while (!Monitor.retry && elapsedRealtime() < deadline) delay(100)
                Monitor.retry = false
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun watchdog(health: Health) {
        var next = 0L
        while (currentCoroutineContext().isActive) {
            val now = elapsedRealtime()
            val phase = health.tick(now)
            val remaining = (health.snoozeUntil - now).coerceAtLeast(0)
            state.update { it.copy(phase = phase, alarm = health.alarm, snoozed = remaining, lastPlayback = health.lastPlayback) }
            if (health.alarm && remaining == 0L) {
                if (now >= next) {
                    val message = getString(R.string.alarm_text, getString(phase.label()))
                    manager.notify(2, notice(ALERTS, message).setCategory(Notification.CATEGORY_ALARM)
                        .setOngoing(true).build())
                    next = now + 8000
                }
            } else if (next != 0L) {
                manager.cancel(2)
                next = 0
            }
            delay(100)
        }
    }

    private fun event(text: Int) {
        manager.notify(text, notice(EVENTS, getString(text)).setAutoCancel(true).build())
    }
    private fun warning(warning: Warning?) = event(when (warning) {
        Warning.LOW -> R.string.low
        Warning.CRITICAL -> R.string.critical
        Warning.UNPLUGGED -> R.string.unplugged
        Warning.DRAIN -> R.string.drain
        null -> R.string.activity
    })

    override fun onDestroy() {
        worker.cancel()
        unregisterReceiver(receiver)
        manager.cancel(2)
        Monitor.health = null
        if (running) state.value = Snapshot()
        super.onDestroy()
    }
}
