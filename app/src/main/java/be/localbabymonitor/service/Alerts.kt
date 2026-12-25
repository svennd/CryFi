package be.localbabymonitor.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import be.localbabymonitor.R
import be.localbabymonitor.audio.Settings
import be.localbabymonitor.monitoring.Phase
import be.localbabymonitor.monitoring.Warning

// Channel IDs persist across upgrades. Retain the two original IDs for their primary uses.
enum class Alert(val channel: String, val title: Int, val critical: Boolean = false) {
    CONNECTION("failures", R.string.lost_title, true),
    MICROPHONE("microphone", R.string.mic_title, true),
    PLAYBACK("playback", R.string.playback_failure, true),
    CRITICAL("battery_critical", R.string.battery_critical, true),
    LOW("events", R.string.battery_low),
    UNPLUG("unplug", R.string.unplugged),
    DRAIN("drain", R.string.drain),
    ACTIVITY("activity", R.string.activity),
    RESTORED("restored", R.string.restored),
    CONNECTED("connected", R.string.connected_alert);

    fun enabled(s: Settings) = when (this) {
        LOW -> s.lowBattery
        UNPLUG -> s.unplug
        DRAIN -> s.drainAlert
        ACTIVITY -> s.alerts
        RESTORED -> s.restored
        CONNECTED -> s.connected
        else -> true
    }

    fun setEnabled(s: Settings, value: Boolean) = when (this) {
        LOW -> s.copy(lowBattery = value)
        UNPLUG -> s.copy(unplug = value)
        DRAIN -> s.copy(drainAlert = value)
        ACTIVITY -> s.copy(alerts = value)
        RESTORED -> s.copy(restored = value)
        CONNECTED -> s.copy(connected = value)
        else -> s
    }
}

fun Warning?.alert() = when (this) {
    Warning.LOW -> Alert.LOW
    Warning.CRITICAL -> Alert.CRITICAL
    Warning.UNPLUGGED -> Alert.UNPLUG
    Warning.DRAIN -> Alert.DRAIN
    null -> Alert.ACTIVITY
}

// Keep the original failure sound while verifying recovery. The first live sound of a session
// is announced as a connection, never as a recovery.
class AlarmRouting {
    private var cause: Alert? = null
    private var connected = false
    fun update(phase: Phase, alarm: Boolean): Alert? {
        if (!alarm) {
            val recovered = cause != null && phase == Phase.LIVE
            cause = null
            if (phase == Phase.LIVE && !connected) {
                connected = true
                return Alert.CONNECTED
            }
            return if (recovered) Alert.RESTORED else null
        }
        cause = when (phase) {
            Phase.MIC -> Alert.MICROPHONE
            Phase.OUTPUT -> Alert.PLAYBACK
            Phase.BUFFERING, Phase.STARTING, Phase.LIVE -> cause ?: Alert.CONNECTION
            else -> Alert.CONNECTION
        }
        return cause
    }
}

const val SERVICE = "monitor"
const val PREVIEW_ID = 3

fun Context.channels(): NotificationManager {
    val manager = getSystemService(NotificationManager::class.java)
    val existing = manager.notificationChannels.associateBy { it.id }
    val updates = mutableListOf<NotificationChannel>()
    if (SERVICE !in existing)
        updates += NotificationChannel(SERVICE,getString(R.string.channel),NotificationManager.IMPORTANCE_LOW)
    for (event in Alert.entries) {
        val name = getString(event.title)
        val current = existing[event.channel]
        if (current != null) {
            if (current.name != name) updates += current.apply { this.name = name }
            continue
        }
        val parent = existing[if (event.critical) Alert.CONNECTION.channel else Alert.LOW.channel]
        val importance = parent?.importance ?: if (event.critical) NotificationManager.IMPORTANCE_HIGH
            else NotificationManager.IMPORTANCE_DEFAULT
        updates += NotificationChannel(event.channel,name,importance).apply {
            if (parent != null) {
                // Inherit even an explicit silent choice. Android owns the new channel after creation.
                setSound(parent.sound,parent.audioAttributes)
                vibrationPattern = parent.vibrationPattern
                enableVibration(parent.shouldVibrate())
            } else if (event.critical) {
                enableVibration(true)
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            } else {
                enableVibration(false)
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
            }
        }
    }
    if (updates.isNotEmpty()) manager.createNotificationChannels(updates)
    return manager
}

fun NotificationChannel?.hasSound(context: Context): Boolean {
    if (this == null || importance < NotificationManager.IMPORTANCE_DEFAULT) return false
    val uri = sound ?: return false
    if (uri == android.net.Uri.EMPTY) return false
    if (!RingtoneManager.isDefault(uri)) return true
    return runCatching {
        RingtoneManager.getActualDefaultRingtoneUri(context,RingtoneManager.getDefaultType(uri)) != null
    }.getOrDefault(false)
}

fun NotificationManager.silentCritical(context: Context): List<Alert> {
    val allowed = areNotificationsEnabled()
    return Alert.entries.filter { it.critical && (!allowed || !getNotificationChannel(it.channel).hasSound(context)) }
}

fun Context.alertNotice(event: Alert, text: String): Notification.Builder =
    notice(event.channel,text).setCategory(if (event.critical) Notification.CATEGORY_ALARM else Notification.CATEGORY_EVENT)

@SuppressLint("MissingPermission")
fun Context.postEvent(manager: NotificationManager, event: Alert, text: Int = event.title) {
    if (event.enabled(Monitor.settings.value))
        manager.notify(text,alertNotice(event,getString(text)).setAutoCancel(true).build())
}
