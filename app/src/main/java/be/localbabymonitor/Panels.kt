package be.localbabymonitor

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.*
import android.media.*
import androidx.core.net.toUri
import android.os.SystemClock.elapsedRealtime
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import be.localbabymonitor.audio.Mode
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import be.localbabymonitor.monitoring.*
import be.localbabymonitor.service.*
import com.google.zxing.*
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.*

@Composable
fun Action(label: Int, click: () -> Unit) {
    Button(onClick = click, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(stringResource(label))
    }
}

@Composable
private fun now(): Long {
    var clock by remember { mutableLongStateOf(elapsedRealtime()) }
    LaunchedEffect(Unit) { while (isActive) { delay(500); clock = elapsedRealtime() } }
    return clock
}

@Composable
private fun Code(text: String) {
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, text) {
        value = withContext(Dispatchers.Default) {
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 600, 600)
            val pixels = IntArray(360000) { if (matrix[it % 600, it / 600]) -16777216 else -1 }
            android.graphics.Bitmap.createBitmap(pixels, 600, 600, android.graphics.Bitmap.Config.ARGB_8888)
                .asImageBitmap()
        }
    }
    bitmap?.let { Image(it, stringResource(R.string.code), Modifier.fillMaxWidth().heightIn(max = 300.dp)) }
    SelectionContainer { Text(text) }
}

@SuppressLint("MissingPermission")
@Composable
private fun AlarmTest(activity: MainActivity) {
    Action(R.string.test_alarm) {
        activity.channels().notify(3, activity.notice(ALERTS, activity.getString(R.string.alarm_test))
            .setTimeoutAfter(6000).build())
    }
}

@Composable
fun PairPanel(role: Role, activity: MainActivity, reset: () -> Unit, test: () -> Unit) {
    val c = activity.setup
    val state by Monitor.state.collectAsState()
    var ready by remember { mutableStateOf(false) }
    var missing by remember { mutableStateOf(activity.needed(role)) }
    var blocked by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var manual by remember { mutableStateOf(Monitor.manual) }
    val baby = role == Role.BABY
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        missing = activity.needed(role)
    }
    LifecycleResumeEffect(role) {
        missing = activity.needed(role)
        val manager = activity.channels()
        val sound = activity.getSystemService(AudioManager::class.java)
        blocked = !manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(ALERTS).importance < NotificationManager.IMPORTANCE_DEFAULT ||
            manager.getNotificationChannel(ALERTS).sound == null ||
            sound.getStreamVolume(AudioManager.STREAM_ALARM) == 0 ||
            sound.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 ||
            manager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        onPauseOrDispose { }
    }
    LaunchedEffect(role, state.role) {
        try { c.refresh(role); ready = true } catch (_: Exception) { c.message = R.string.failed }
    }
    Text(stringResource(if (baby) R.string.baby else R.string.parent), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(state.phase.label()))
    if (c.message != 0) Text(stringResource(c.message), color = MaterialTheme.colorScheme.error)
    if (c.busy) {
        Action(R.string.cancel) { c.cancel(); reset() }
        c.ticket?.let {
            Text(stringResource(R.string.pair_time, ((c.expiry - now()) / 1000).coerceAtLeast(0)))
            Text(stringResource(R.string.pair_help))
            Code(it.export())
        } ?: CircularProgressIndicator()
        return
    }
    if (missing.isNotEmpty()) {
        Text(stringResource(R.string.permission_help))
        Action(R.string.permissions) { permission.launch(missing.toTypedArray()) }
    }
    if (blocked && !baby) Text(stringResource(R.string.alarm_blocked), color = MaterialTheme.colorScheme.error)
    if (missing.isNotEmpty() || blocked) Action(R.string.settings) {
        activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${activity.packageName}".toUri()))
    }
    if (ready && missing.isEmpty()) {
        if (c.linked || c.pending) {
            Text(stringResource(if (c.pending) R.string.pending else R.string.pair_done))
            if (!baby) {
                AlarmTest(activity)
                OutlinedTextField(manual, { manual = it.take(64) }, singleLine = true,
                    label = { Text(stringResource(R.string.manual)) })
            }
            Action(R.string.start_monitor) {
                Monitor.manual = manual
                runCatching { c.start(role) }.onFailure { c.message = R.string.failed }
            }
            if (confirm) {
                Action(R.string.confirm) { c.run(role, remove = true); confirm = false }
                Action(R.string.cancel) { confirm = false }
            } else OutlinedButton(onClick = { confirm = true }) { Text(stringResource(R.string.forget)) }
        } else if (baby) Action(R.string.pair) { c.run(role) }
        else {
            ScanPairing(activity) { text ->
                input = ""
                c.run(Role.PARENT, text)
            }
            OutlinedTextField(input, { input = it.take(256) }, label = { Text(stringResource(R.string.code)) })
            Action(R.string.import_pair) { c.run(role, input); input = "" }
        }
    }
    Text(stringResource(R.string.warning))
    Action(R.string.local_test, test)
    Action(R.string.change, reset)
}

@Composable
fun ActivePanel(s: Snapshot, activity: MainActivity) {
    val clock = now()
    Text(stringResource(s.phase.label()), style = MaterialTheme.typography.headlineMedium,
        color = if (s.alarm) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    if (s.alarm) {
        if (s.snoozed > 0) Text(stringResource(R.string.snoozed, (s.snoozed + 999)/1000))
        else Action(R.string.ack) { Monitor.acknowledge() }
    }
    Action(R.string.stop_monitor) { activity.stopService(Intent(activity, MonitorService::class.java)) }
    if (s.role == Role.BABY) Text(stringResource(R.string.endpoint, s.endpoint))
    if (s.lastAudio > 0) {
        Text(stringResource(R.string.progress, (clock - s.lastAudio).coerceAtLeast(0)/1000, s.rtt, s.drops))
        if (clock - s.lastAudio < 2000) {
            Text(stringResource(R.string.raw, s.rms))
            val options by Monitor.settings.collectAsState()
            val colors = MaterialTheme.colorScheme
            Canvas(Modifier.fillMaxWidth().height(20.dp)) {
                fun x(db: Double) = size.width * ((db + 96) / 96).toFloat().coerceIn(0f,1f)
                drawRect(colors.surfaceVariant)
                drawRect(colors.primary, size = Size(x(s.rms),size.height))
                if (s.role == Role.PARENT && options.mode != Mode.CONTINUOUS) {
                    val threshold = x(options.limit().toDouble())
                    drawLine(colors.error, Offset(threshold,0f), Offset(threshold,size.height), 3.dp.toPx())
                    if (options.mode == Mode.ADAPTIVE) options.baseline?.let {
                        val base = x(it.toDouble())
                        drawLine(colors.onSurface, Offset(base,size.height/2), Offset(base,size.height), 3.dp.toPx())
                    }
                }
            }
        }
    }
    if (s.role == Role.PARENT) {
        if (s.phase != Phase.LIVE) Action(R.string.retry) { Monitor.retry = true }
        if (s.lastPower > 0) {
            val resources = activity.resources
            val p = s.power
            if (clock - s.lastPower >= 2000 || s.phase != Phase.LIVE) Text(stringResource(R.string.stale))
            Text(stringResource(R.string.battery, if (p.percent < 0) stringResource(R.string.unknown) else "${p.percent}%",
                resources.getStringArray(R.array.sources)[p.source], resources.getStringArray(R.array.states)[p.state],
                (clock - s.lastPower).coerceAtLeast(0)/1000))
        }
        Text(stringResource(when (s.route) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> R.string.speaker
            0 -> R.string.unknown
            else -> R.string.route_warn
        }))
        AlarmTest(activity)
        Listening(s)
    }
}
