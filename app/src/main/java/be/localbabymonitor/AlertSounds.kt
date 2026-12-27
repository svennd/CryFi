package be.localbabymonitor

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import be.localbabymonitor.service.*
import kotlinx.coroutines.*

private fun Context.openSoundSettings(event: Alert): Boolean {
    for (action in listOf(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS,Settings.ACTION_APP_NOTIFICATION_SETTINGS)) {
        val intent = Intent(action).putExtra(Settings.EXTRA_APP_PACKAGE,packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID,event.channel)
        if (runCatching { startActivity(intent) }.isSuccess) return true
    }
    return false
}

private fun Context.description(channel: NotificationChannel): String {
    val tone = when {
        channel.importance == NotificationManager.IMPORTANCE_NONE -> getString(R.string.channel_blocked)
        !channel.hasSound(this) -> getString(R.string.silent)
        else -> runCatching { RingtoneManager.getRingtone(this,channel.sound)?.getTitle(this) }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: getString(R.string.selected_tone)
    }
    return getString(R.string.status_line,tone,
        getString(if (channel.shouldVibrate()) R.string.vibrate_on else R.string.vibrate_off))
}

// Preview through the real system channel, including DND, vibration and the user's sound.
// A separate ID ensures stopping a preview never acknowledges an actual alarm.
private class PreviewPlayer(private val activity: MainActivity) {
    val manager = activity.channels()
    var playing by mutableStateOf<Alert?>(null)
    var error by mutableIntStateOf(0)

    fun stop() {
        if (playing != null) manager.cancel(PREVIEW_ID)
        playing = null
    }

    @SuppressLint("MissingPermission")
    fun toggle(event: Alert) {
        val previous = playing
        stop()
        error = 0
        if (previous == event) return
        if (Monitor.state.value.alarm) { error = R.string.preview_busy; return }
        if (!manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(event.channel).importance == NotificationManager.IMPORTANCE_NONE) {
            error = R.string.preview_blocked
            return
        }
        val text = activity.getString(R.string.preview_message,activity.getString(event.title))
        try {
            manager.notify(PREVIEW_ID,activity.alertNotice(event,text).setTimeoutAfter(11000).build())
            playing = event
        } catch (_: SecurityException) { error = R.string.preview_blocked }
    }
}

@Composable
private fun previewPlayer(activity: MainActivity): PreviewPlayer {
    val player = remember(activity) { PreviewPlayer(activity) }
    val session by Monitor.state.collectAsState()
    LaunchedEffect(player.playing,session.alarm) {
        if (player.playing != null) {
            if (!session.alarm) delay(11000)
            player.stop()
        }
    }
    DisposableEffect(player) { onDispose { player.stop() } }
    return player
}

@Composable
fun AlarmTest(activity: MainActivity, played: () -> Unit = {}) {
    val player = previewPlayer(activity)
    Secondary(if (player.playing != null) R.string.stop_preview else R.string.test_alarm) {
        player.toggle(Alert.CONNECTION)
        if (player.playing != null) played()
    }
    if (player.error != 0) Text(stringResource(player.error),color = Tone.CRITICAL.color())
}

@Composable
fun AlertSounds(activity: MainActivity, alarm: Boolean) {
    val player = previewPlayer(activity)
    val options by Monitor.settings.collectAsState()
    val set = preferenceWriter()
    var silent by remember { mutableStateOf(emptyList<Alert>()) }
    var descriptions by remember { mutableStateOf(emptyMap<Alert,String>()) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(player) {
        player.error = 0
        silent = player.manager.silentCritical(activity)
        val job = scope.launch {
            descriptions = withContext(Dispatchers.IO) {
                Alert.entries.associateWith { activity.description(player.manager.getNotificationChannel(it.channel)) }
            }
        }
        onPauseOrDispose { job.cancel() }
    }
    if (silent.isNotEmpty()) {
        val names = silent.map { stringResource(it.title) }
        Text(stringResource(R.string.critical_silent) + " · " + names.joinToString(", "),
            color = Tone.CRITICAL.color(),style = MaterialTheme.typography.titleMedium)
    }
    Note(stringResource(R.string.alert_guide))
    if (alarm) Note(stringResource(R.string.preview_busy))
    if (player.error != 0) Text(stringResource(player.error),color = Tone.CRITICAL.color())
    for (critical in listOf(true,false)) {
        Title(if (critical) R.string.critical_alerts else R.string.optional_alerts)
        if (critical) {
            Panel {
                Option(R.string.alarm_after,options.alarmMinutes,be.localbabymonitor.monitoring.ALARM_MINUTES,1..15,1,R.string.unit_min) {
                    set(options.copy(alarmMinutes = it))
                }
                Note(stringResource(R.string.alarm_after_help))
            }
            Note(stringResource(R.string.critical_help))
        }
        Panel {
            for (event in Alert.entries.filter { it.critical == critical }) {
                MenuRow(event.title,Icons.Default.Notifications,descriptions[event]) {
                    player.stop()
                    if (!activity.openSoundSettings(event)) player.error = R.string.sound_unavailable
                }
                if (!critical) {
                    if (event == Alert.RESTORED) Note(stringResource(R.string.restore_help))
                    if (event == Alert.CONNECTED) Note(stringResource(R.string.connected_alert_help))
                    Toggle(R.string.notify_event,event.enabled(options)) { set(event.setEnabled(options,it)) }
                }
                val playing = player.playing == event
                val label = if (playing) stringResource(R.string.stop_preview)
                    else stringResource(R.string.preview_access,stringResource(event.title))
                OutlinedButton(onClick = { player.toggle(event) },enabled = !alarm,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = label },
                    shape = control) {
                    Text(stringResource(if (playing) R.string.stop_preview else R.string.preview_sound))
                }
                HorizontalDivider()
            }
        }
    }
}
