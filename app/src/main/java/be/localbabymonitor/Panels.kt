package be.localbabymonitor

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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import be.localbabymonitor.audio.Mode
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.*
import be.localbabymonitor.audio.Settings as Options
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import be.localbabymonitor.monitoring.*
import be.localbabymonitor.security.*
import be.localbabymonitor.service.*
import com.google.zxing.*
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.*

@Composable
fun now(): Long {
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

@Composable
fun PairPanel(role: Role, activity: MainActivity, go: (Page) -> Unit, test: () -> Unit) {
    val c = activity.setup
    val state by Monitor.state.collectAsState()
    var ready by remember { mutableStateOf(false) }
    var missing by remember { mutableStateOf(activity.needed(role)) }
    var blocked by remember { mutableStateOf(false) }
    val active = state.role != null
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
            manager.silentCritical(activity).isNotEmpty() ||
            sound.getStreamVolume(AudioManager.STREAM_ALARM) == 0 ||
            sound.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 ||
            manager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        onPauseOrDispose { }
    }
    LaunchedEffect(role, state.role) {
        try { c.refresh(role); ready = true } catch (_: Exception) { c.message = R.string.failed }
    }
    if (!active) MonitorStatusBanner(state, paired = ready && c.linked)

    if (c.message != 0) Text(stringResource(c.message), color = MaterialTheme.colorScheme.error)
    if (c.busy) {
        if (c.ticket != null) Secondary(R.string.cancel) { c.cancel() }
        c.ticket?.let {
            Text(stringResource(R.string.pair_time, ((c.expiry - now()) / 1000).coerceAtLeast(0)))
            Text(stringResource(R.string.pair_help))
            Code(it.export())
        } ?: CircularProgressIndicator()
        return
    }
    if (ready) {
        val connected by parentAccess.connected.collectAsState()
        PairedPhones(c.phones,connected,baby,active,c.pending,c::editParent,c::forgetBaby)
        if (baby && missing.isEmpty()) {
            if (c.phones.size >= MAX_PARENTS) Note(stringResource(R.string.parent_limit,MAX_PARENTS))
            else Action(if (c.linked) R.string.add_parent else R.string.pair) { c.run(role) }
        }
    }
    if (active) return
    if (missing.isNotEmpty()) {
        Title(R.string.permission_title)
        Text(stringResource(R.string.permission_help))
        Action(R.string.permissions) { permission.launch(missing.toTypedArray()) }
    }
    if (blocked && !baby) Text(stringResource(R.string.alarm_blocked), color = MaterialTheme.colorScheme.error)
    if (missing.isNotEmpty() || blocked && !baby) Secondary(R.string.app_settings) {
        activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${activity.packageName}".toUri()))
    }
    if (ready && missing.isEmpty()) {
        if (c.linked || c.pending) {
            var expanded by remember { mutableStateOf(manual.isNotBlank()) }
            var invalid by remember { mutableStateOf(false) }
            Panel {
                Title(if (c.pending) R.string.pending else R.string.paired_short)
                if (!c.pending) Text(stringResource(R.string.paired_help))
                Action(R.string.start_monitor) {
                    if (!baby && !validOverride(manual)) { invalid = true; expanded = true }
                    else {
                        if (!baby) Monitor.manual = manual.trim()
                        runCatching { c.start(role) }.onFailure { c.message = R.string.failed }
                    }
                }
                if (!baby) AlarmTest(activity)
            }
            if (!baby) {
                Panel {
                    MenuRow(R.string.manual_title,Icons.Default.Edit) { expanded = !expanded }
                    if (expanded) {
                        Note(stringResource(R.string.manual_hint))
                        OutlinedTextField(manual, { manual = it.take(64); invalid = false }, singleLine = true,
                            isError = invalid, modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.manual)) })
                        Secondary(R.string.apply) {
                            invalid = !validOverride(manual)
                            if (!invalid) { Monitor.manual = manual.trim(); expanded = false }
                        }
                        if (invalid) Text(stringResource(R.string.manual_error),color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        } else if (!baby) {
            Panel {
                Text(stringResource(R.string.pair_help_parent))
                ScanPairing(activity) { text ->
                    input = ""
                    c.run(Role.PARENT, text)
                }
                OutlinedTextField(input, { input = it.take(257) }, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.code)) })
                Secondary(R.string.import_pair) {
                    if (runCatching { be.localbabymonitor.security.Ticket.parse(input) }.isFailure)
                        c.message = R.string.input_invalid
                    else { c.run(role, input); input = "" }
                }
            }
        }
    }
    Panel {
        MenuRow(R.string.checks, Icons.Default.CheckCircle,stringResource(R.string.help_checks)) { go(Page.CHECKS) }
        MenuRow(R.string.local_test, Icons.Default.PlayArrow,stringResource(R.string.audio_test_help),test)
        MenuRow(R.string.diagnostics, Icons.Default.Info) { go(Page.DIAGNOSTICS) }
    }
    Note(stringResource(R.string.warning))
}

@Composable
internal fun PairedPhones(phones: List<Phone>,connected: Set<String>,baby: Boolean,active: Boolean,
                          pending: Boolean,editParent: (String,String?) -> Unit,forgetBaby: () -> Unit) {
    if (phones.isEmpty()) {
        Note(stringResource(R.string.none_paired))
        return
    }
    Note(stringResource(if (baby) R.string.match_parent else R.string.match_baby))
    for (phone in phones) key(phone.id) {
        val label = phone.name.ifBlank { stringResource(if (baby) R.string.parent else R.string.baby) }
        var confirm by remember { mutableStateOf(false) }
        var rename by remember { mutableStateOf(false) }
        var name by remember(phone.name) { mutableStateOf(phone.name) }
        Panel {
            Text(label,style = MaterialTheme.typography.titleLarge)
            Note(stringResource(R.string.pair_id,phone.id))
            if (baby) {
                val online = phone.id in connected
                Text(stringResource(if (online) R.string.listening_now else R.string.disconnected),
                    color = if (online) Tone.HEALTHY.color() else Tone.QUIET.color())
                if (rename) {
                    OutlinedTextField(name,{ name = it.take(32) },singleLine = true,
                        modifier = Modifier.fillMaxWidth(),label = { Text(stringResource(R.string.phone_name)) })
                    Secondary(R.string.apply) { editParent(phone.id,name); rename = false }
                    TextButton(onClick = { rename = false; name = phone.name }) { Text(stringResource(R.string.cancel)) }
                } else Secondary(R.string.rename_phone) { rename = true }
            } else if (pending) Note(stringResource(R.string.pending))
            if (!baby && active) Note(stringResource(R.string.remove_locked))
            else if (!rename) TextButton(onClick = { confirm = true }) {
                Text(stringResource(R.string.forget),color = MaterialTheme.colorScheme.error)
            }
        }
        if (confirm) AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.remove_phone,label,phone.id)) },
            text = { Text(stringResource(if (baby) R.string.revoke_help else R.string.remove_help)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    if (baby) editParent(phone.id,null) else forgetBaby()
                }) { Text(stringResource(R.string.confirm),color = Tone.CRITICAL.color()) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

fun validOverride(value: String): Boolean {
    if (value.isBlank()) return true
    val parts = value.trim().split('|')
    if (parts.size != 2 || parts[1].toIntOrNull() !in 1..65535) return false
    val host = parts[0]
    return if (':' in host) host.matches(Regex("[a-fA-F0-9:]{2,45}")) &&
        runCatching { java.net.InetAddress.getByName(host) is java.net.Inet6Address }.getOrDefault(false)
    else host.split('.').let { it.size == 4 && it.all { part -> part.matches(Regex("[0-9]{1,3}")) && part.toInt() <= 255 } }
}

@Composable
fun Confirm(title: Int, message: Int, action: Int, cancel: () -> Unit, accept: () -> Unit) {
    AlertDialog(onDismissRequest = cancel, title = { Text(stringResource(title)) },
        text = { Text(stringResource(message)) }, confirmButton = {
            TextButton(onClick = accept) { Text(stringResource(action),color = MaterialTheme.colorScheme.error) }
        }, dismissButton = { TextButton(onClick = cancel) { Text(stringResource(R.string.cancel)) } })
}

@Composable
fun age(last: Long, clock: Long): String = when {
    last <= 0 -> stringResource(R.string.no_data)
    clock - last < 1000 -> stringResource(R.string.fresh_now)
    else -> stringResource(R.string.age, (clock-last)/1000)
}

@Composable
fun PowerStatusRow(power: Power, stale: Boolean = false, last: String = "", local: Boolean = false) {
    val color = when {
        stale || power.percent < 0 -> Tone.QUIET
        power.percent < 10 -> Tone.CRITICAL
        power.percent < 20 -> Tone.CAUTION
        else -> Tone.QUIET
    }.color()
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Symbol(Glyph.BATTERY,color)
        val percent = if (power.percent < 0) stringResource(R.string.unknown) else stringResource(R.string.battery_number,power.percent)
        val stack = LocalDensity.current.fontScale > 1.3f || power.percent < 0
        Column(Modifier.weight(1f)) {
            Title(if (local) R.string.battery_local else R.string.battery_label)
            if (stack) Text(percent,color = color,style = MaterialTheme.typography.titleLarge)
            if (!stale && power.percent in 0..19) Text(stringResource(
                if (power.percent < 10) R.string.critical_status else R.string.low_status),color = color)
            if (stale) Text(stringResource(R.string.last_power,last),color = LocalSignals.current.warning)
            Text(stringResource(R.string.power_detail,
                stringArrayResource(R.array.sources)[power.source],stringArrayResource(R.array.states)[power.state]),
                color = color,style = MaterialTheme.typography.bodyMedium)
        }
        if (!stack) Text(percent,color = color,style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
fun AudioLevelMeter(db: Double, options: Options) {
    val colors = MaterialTheme.colorScheme
    val gated = options.mode != Mode.CONTINUOUS
    Text(stringResource(R.string.raw,db), style = MaterialTheme.typography.titleMedium)
    Canvas(Modifier.fillMaxWidth().height(20.dp)) {
        fun x(value: Double) = size.width * ((value+96)/96).toFloat().coerceIn(0f,1f)
        val top = 4.dp.toPx()
        val h = size.height - top*2
        drawRoundRect(colors.surfaceVariant, Offset(0f,top), Size(size.width,h), CornerRadius(h/2))
        drawRoundRect(colors.primary, Offset(0f,top), Size(x(db),h), CornerRadius(h/2))
        fun marker(value: Int, baseline: Boolean) {
            val pos = x(value.toDouble())
            val start = Offset(pos,if (baseline) size.height/2 else 0f)
            drawLine(colors.surface,start,Offset(pos,size.height),6.dp.toPx())
            drawLine(if (baseline) colors.onSurface else colors.error,start,Offset(pos,size.height),3.dp.toPx())
        }
        if (gated) marker(options.limit(),false)
        if (gated && options.automatic) options.baseline?.let { marker(it,true) }
    }
    if (gated) Note(stringResource(R.string.value,stringResource(R.string.threshold),options.limit(),stringResource(R.string.unit_dbfs)))
    if (gated && options.automatic) options.baseline?.let { Note(stringResource(R.string.baseline,it)) }
}

@Composable
fun outputLabel(route: Int) = stringResource(when (route) {
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> R.string.speaker
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> R.string.route_earpiece
    AudioDeviceInfo.TYPE_WIRED_HEADSET,AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> R.string.route_headset
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_BLE_HEADSET,AudioDeviceInfo.TYPE_BLE_SPEAKER -> R.string.route_bt
    AudioDeviceInfo.TYPE_USB_HEADSET,AudioDeviceInfo.TYPE_USB_DEVICE -> R.string.route_usb
    0 -> R.string.unknown
    else -> R.string.route_external
})
