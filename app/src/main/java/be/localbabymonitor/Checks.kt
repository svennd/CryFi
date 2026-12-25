package be.localbabymonitor

import android.app.NotificationManager
import android.content.*
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import be.localbabymonitor.monitoring.Phase
import be.localbabymonitor.service.*
import kotlinx.coroutines.*
import androidx.lifecycle.lifecycleScope
import be.localbabymonitor.data.saveRoomName

@Composable
fun SettingsPage(role: Role?, theme: Appearance, go: (Page) -> Unit) {
    Panel {
        if (role != Role.BABY) {
            MenuRow(R.string.options,Icons.Default.Edit) { go(Page.LISTEN) }
            MenuRow(R.string.alert_power,Icons.Default.Notifications) { go(Page.ALERTS) }
        }
        MenuRow(R.string.device,Icons.Default.Lock,role?.let { stringResource(it.label()) }) { go(Page.DEVICE) }
        MenuRow(R.string.appearance,Icons.Default.Settings,stringResource(theme.title)) { go(Page.APPEARANCE) }
        MenuRow(R.string.advanced,Icons.Default.Info) { go(Page.ADVANCED) }
    }
}

@Composable
fun DevicePage(activity: MainActivity,role: Role,room: String,active: Boolean,go: (Page) -> Unit,change: () -> Unit) {
    var name by remember(room) { mutableStateOf(room) }
    var ask by remember { mutableStateOf(false) }
    Panel {
        Title(role.label())
        OutlinedTextField(name,{ name = it.take(32) },Modifier.fillMaxWidth(),singleLine = true,
            label = { Text(stringResource(R.string.name)) })
        if (name != room) Secondary(R.string.apply) {
            name = name.trim()
            activity.lifecycleScope.launch { activity.saveRoomName(name) }
        }
        MenuRow(R.string.pairing,Icons.Default.Lock) { go(Page.PAIR) }
        MenuRow(R.string.checks,Icons.Default.CheckCircle) { go(Page.CHECKS) }
        if (!active) MenuRow(R.string.local_test,Icons.Default.PlayArrow) { go(Page.LOCAL) }
        Secondary(R.string.change) { ask = true }
    }
    if (ask) Confirm(R.string.change,R.string.switch_help,R.string.change,{ ask = false }) {
        ask = false
        change()
    }
    Panel { Title(R.string.usb_help); Note(stringResource(R.string.usb_body)) }
}

@Composable
fun AlertControls(activity: MainActivity,s: Snapshot) {
    Panel {
        AlarmTest(activity)
        Secondary(R.string.alarm_controls) {
            activity.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE,activity.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID,ALERTS))
        }
        Note(stringResource(R.string.alarm_help))
        if (s.alarm) {
            if (s.snoozed > 0) Text(stringResource(R.string.snoozed,(s.snoozed+999)/1000))
            else Action(R.string.ack) { Monitor.acknowledge() }
        }
    }
}

@Composable
fun AccessWarning(activity: MainActivity,role: Role,go: (Page) -> Unit) {
    var check by remember(role) { mutableStateOf(activity.inspect(role)) }
    LifecycleResumeEffect(role) {
        check = activity.inspect(role)
        onPauseOrDispose { }
    }
    if (!check.permissions) Secondary(R.string.check_permissions) { go(Page.CHECKS) }
    else if (!check.notifications || role == Role.PARENT && (!check.channel || !check.dnd || !check.volume))
        Secondary(R.string.alarm_issue) { go(Page.CHECKS) }
}

@Composable
fun Choice(label: Int, checked: Boolean, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(checked,
        role = androidx.compose.ui.semantics.Role.RadioButton,onClick = click),
        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RadioButton(checked,null)
        Text(stringResource(label))
    }
}

@Composable
fun AppearancePage(theme: Appearance, change: (Appearance) -> Unit) {
    Panel(Modifier.selectableGroup()) {
        Appearance.entries.forEach { option -> Choice(option.title,theme == option) { change(option) } }
    }
}

@Composable
fun Detail(label: Int, value: String) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Note(stringResource(label))
        Text(value)
    }
}

@Composable
fun PermissionCheckRow(label: Int, ok: Boolean, pending: Boolean = false) {
    val color = if (ok) LocalSignals.current.good else LocalSignals.current.warning
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(if (ok) Icons.Default.CheckCircle else Icons.Default.Warning,null,tint = color)
        Column {
            Text(stringResource(label))
            Text(stringResource(if (ok) R.string.checked else if (pending) R.string.unverified else R.string.attention),
                color = color,style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private data class Checks(val wifi: Boolean, val permissions: Boolean, val notifications: Boolean,
                          val channel: Boolean, val volume: Boolean, val dnd: Boolean)

@Suppress("DEPRECATION")
private fun MainActivity.inspect(role: Role): Checks {
    val cm = getSystemService(ConnectivityManager::class.java)
    val wifi = cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
    val manager = channels()
    val audio = getSystemService(AudioManager::class.java)
    val alarm = manager.getNotificationChannel(ALERTS)
    return Checks(wifi, needed(role).isEmpty(),manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(SERVICE).importance != NotificationManager.IMPORTANCE_NONE,
        alarm.importance >= NotificationManager.IMPORTANCE_DEFAULT && alarm.sound != null,
        listOf(AudioManager.STREAM_ALARM,AudioManager.STREAM_MUSIC).all {
            audio.getStreamVolume(it) > 0 && !audio.isStreamMute(it)
        },manager.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL)
}

@Composable
fun DeviceChecks(activity: MainActivity,role: Role) {
    var checks by remember(role) { mutableStateOf(activity.inspect(role)) }
    LifecycleResumeEffect(role) {
        checks = activity.inspect(role)
        onPauseOrDispose { }
    }
    fun open(intent: Intent) {
        try { activity.startActivity(intent) }
        catch (_: ActivityNotFoundException) { activity.startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }
    Panel {
        Title(R.string.device_title)
        PermissionCheckRow(R.string.wifi,checks.wifi)
        if (!checks.wifi) Secondary(R.string.system_wifi) { open(Intent(Settings.ACTION_WIFI_SETTINGS)) }
        PermissionCheckRow(R.string.access,checks.permissions)
        if (!checks.permissions) Secondary(R.string.app_settings) {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,"package:${activity.packageName}".toUri()))
        }
        PermissionCheckRow(R.string.notifications,checks.notifications)
        if (role == Role.PARENT) {
            PermissionCheckRow(R.string.sound_channel,checks.channel)
            PermissionCheckRow(R.string.audible,checks.volume)
            PermissionCheckRow(R.string.interruption,checks.dnd)
            Secondary(R.string.system_audio) { open(Intent(Settings.ACTION_SOUND_SETTINGS)) }
        }
        Secondary(R.string.test_again) { checks = activity.inspect(role) }
        Secondary(R.string.notification_settings) {
            open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,activity.packageName))
        }
    }
}

@Composable
fun Checklist(activity: MainActivity,role: Role,s: Snapshot,mask: Int,update: (Int) -> Unit) {
    Text(stringResource(R.string.check_intro))
    DeviceChecks(activity,role)
    Panel {
        PermissionCheckRow(R.string.verified_pair,(s.phase == Phase.LIVE || s.phase == Phase.CONNECTED || activity.setup.linked), true)
        Note(stringResource(R.string.instructions_wifi))
        if (role == Role.PARENT) {
            Detail(R.string.route,outputLabel(s.route))
            AlarmTest(activity)
            Note(stringResource(R.string.test_warning))
        }
    }
    Panel {
        Title(R.string.confirmations)
        Note(stringResource(R.string.confirmations_hint))
        listOf(R.string.same_wifi,R.string.route_check,R.string.speech_check,R.string.alarm_check,
            R.string.loss_check,R.string.reconnect_check,R.string.locked_check).forEachIndexed { index, label ->
            val bit = 1 shl index
            val checked = mask and bit != 0
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked,
                role = androidx.compose.ui.semantics.Role.Checkbox) { update(mask xor bit) },
                verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Checkbox(checked,null)
                Text(stringResource(label))
            }
        }
    }
    Note(stringResource(R.string.warning))
}

@Composable
fun Diagnostics(activity: MainActivity,s: Snapshot,role: Role?) {
    val clock = now()
    val unknown = stringResource(R.string.no_data)
    if (s.role == null) MonitorStatusBanner(s)
    else Panel {
        Title(R.string.session)
        val options by Monitor.settings.collectAsState()
        val local by Monitor.localPower.collectAsState()
        PowerStatusRow(local,local = true)
        if (role == Role.PARENT) {
            PowerStatusRow(s.power,s.phase != Phase.LIVE || clock-s.lastPower >= 2000,age(s.lastPower,clock))
            if (options.mode == be.localbabymonitor.audio.Mode.VOX) Note(stringResource(R.string.gate_delay,options.delayMs))
            if (s.phase !in listOf(Phase.LIVE,Phase.BUFFERING,Phase.STARTING))
                Secondary(R.string.retry) { Monitor.retry = true }
        }
        if (s.lastAudio > 0 && clock-s.lastAudio < 2000)
            AudioLevelMeter(s.rms,if (role == Role.PARENT) options else be.localbabymonitor.audio.Settings())
        Detail(R.string.retry_count,s.reconnects.toString())
        if (s.endpoint.isNotEmpty()) Text(stringResource(R.string.endpoint,s.endpoint))
        Detail(R.string.last_audio,age(s.lastAudio,clock))
        if (role == Role.PARENT) {
            Detail(R.string.last_heartbeat,age(s.lastPower,clock))
            Detail(R.string.power_fresh,age(s.lastPower,clock))
            Detail(R.string.playback_status,stringResource(when {
                s.phase == Phase.OUTPUT -> R.string.output_title
                s.phase == Phase.LIVE && s.lastPlayback > 0 && clock-s.lastPlayback < 2000 -> R.string.playing_live
                else -> R.string.unverified
            }))
            Detail(R.string.last_play,age(s.lastPlayback,clock))
            Detail(R.string.round_trip,if (s.rtt >= 0 && s.phase == Phase.LIVE) stringResource(R.string.latency_ms,s.rtt) else unknown)
            Detail(R.string.route,outputLabel(s.route))
            Detail(R.string.buffer_status,if (s.phase == Phase.LIVE) stringResource(R.string.buffer_frames,s.queued) else unknown)
        }
        val capture = when {
            s.phase == Phase.MIC || s.captureState == 2 -> R.string.mic_title
            s.phase in listOf(Phase.LIVE,Phase.CONNECTED,Phase.OUTPUT) && s.lastAudio > 0 && clock-s.lastAudio < 2000 &&
                (role == Role.BABY || s.captureState == 1) -> R.string.capture_active
            else -> R.string.unverified
        }
        Detail(R.string.capture_status,stringResource(capture))
        Detail(R.string.dropped_total,s.drops.toString())
    }
    if (role != null) DeviceChecks(activity,role)
    else Note(stringResource(R.string.select))
    Note(stringResource(R.string.warning))
}

@Composable
fun Volume(activity: MainActivity) {
    val manager = remember { activity.getSystemService(AudioManager::class.java) }
    val stream = AudioManager.STREAM_MUSIC
    val max = manager.getStreamMaxVolume(stream).coerceAtLeast(1)
    var current by remember { mutableIntStateOf(manager.getStreamVolume(stream)) }
    var changing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(1000)
            if (!changing) current = manager.getStreamVolume(stream)
        }
    }
    VolumeSlider(current,max,{ changing = true; current = it }) {
        runCatching { manager.setStreamVolume(stream,current,0) }
        current = manager.getStreamVolume(stream)
        changing = false
    }
    if (current == 0 || manager.isStreamMute(stream))
        Text(stringResource(R.string.no_volume),color = Tone.CRITICAL.color())
}

@Composable
fun VolumeSlider(current: Int,max: Int,change: (Int) -> Unit,finish: () -> Unit) {
    val label = stringResource(R.string.volume)
    val value = stringResource(R.string.volume_level,current,max)
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Symbol(Glyph.SPEAKER)
        Slider(current.toFloat(),{ change(it.toInt()) },valueRange = 0f..max.toFloat(),
            steps = max-1, modifier = Modifier.weight(1f).semantics { contentDescription = label; stateDescription = value },
            onValueChangeFinished = finish)
    }
}
