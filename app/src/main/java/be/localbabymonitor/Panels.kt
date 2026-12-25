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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.drawscope.Stroke
import be.localbabymonitor.audio.Mode
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextAlign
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

/** Green, amber from half time and red for the last minute. */
internal fun pairingTone(left: Long) = when {
    left <= 60000 -> Tone.CRITICAL
    left <= PAIRING_MS / 2 -> Tone.CAUTION
    else -> Tone.HEALTHY
}

// The border empties clockwise from the top center as the code expires.
@Composable
private fun PairingCode(text: String, left: Long) {
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, text) {
        value = withContext(Dispatchers.Default) {
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 600, 600)
            val pixels = IntArray(360000) { if (matrix[it % 600, it / 600]) -16777216 else -1 }
            android.graphics.Bitmap.createBitmap(pixels, 600, 600, android.graphics.Bitmap.Config.ARGB_8888)
                .asImageBitmap()
        }
    }
    val fraction = (left.toFloat() / PAIRING_MS).coerceIn(0f,1f)
    val color = Color(when (pairingTone(left)) {
        Tone.CRITICAL -> 0xFFD32F2F
        Tone.CAUTION -> 0xFFF2B705
        else -> 0xFF2E9E4F
    })
    val track = MaterialTheme.colorScheme.surfaceVariant
    val label = stringResource(R.string.code)
    val minutes = ((left + 59999) / 60000).toInt().coerceAtLeast(0)
    val remaining = pluralStringResource(R.plurals.pair_time,minutes,minutes)
    Box(Modifier.fillMaxWidth(),contentAlignment = Alignment.Center) {
        Box(Modifier.widthIn(max = 340.dp).fillMaxWidth().aspectRatio(1f)
            .clearAndSetSemantics { contentDescription = label; stateDescription = remaining }
            .drawBehind {
                val pen = 10.dp.toPx()
                val edge = pen / 2
                val r = 20.dp.toPx()
                val w = size.width - edge
                val h = size.height - edge
                val border = Path().apply {
                    moveTo(size.width / 2,edge)
                    lineTo(w - r,edge)
                    arcTo(Rect(w - 2*r,edge,w,edge + 2*r),-90f,90f,false)
                    lineTo(w,h - r)
                    arcTo(Rect(w - 2*r,h - 2*r,w,h),0f,90f,false)
                    lineTo(edge + r,h)
                    arcTo(Rect(edge,h - 2*r,edge + 2*r,h),90f,90f,false)
                    lineTo(edge,edge + r)
                    arcTo(Rect(edge,edge,edge + 2*r,edge + 2*r),180f,90f,false)
                    lineTo(size.width / 2,edge)
                }
                drawPath(border,track,style = Stroke(pen))
                val measure = PathMeasure().apply { setPath(border,false) }
                val rest = Path()
                measure.getSegment(measure.length * (1 - fraction),measure.length,rest,true)
                drawPath(rest,color,style = Stroke(pen))
            }.padding(10.dp).clip(RoundedCornerShape(12.dp)).background(Color.White),
            contentAlignment = Alignment.Center) {
            bitmap?.let { Image(it,null,Modifier.fillMaxSize()) }
        }
    }
}

@Composable
fun PairPanel(role: Role, activity: MainActivity, go: (Page) -> Unit) {
    val c = activity.setup
    val state by Monitor.state.collectAsState()
    var ready by remember { mutableStateOf(false) }
    var missing by remember { mutableStateOf(activity.needed(role)) }
    val active = state.role != null
    val baby = role == Role.BABY
    var refused by remember { mutableStateOf(false) }
    fun recheck() { missing = activity.needed(role); if (missing.isEmpty()) refused = false }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        recheck()
        refused = missing.isNotEmpty()
        if (baby && !refused && !c.linked) c.run(role)
    }
    LifecycleResumeEffect(role) {
        recheck()
        onPauseOrDispose { }
    }
    LaunchedEffect(role, state.role) {
        try { c.refresh(role); ready = true } catch (_: Exception) { c.message = R.string.failed }
    }
    // Finishing setup leads to a start button. Managing existing phones stays on the list.
    var setup by remember { mutableStateOf(false) }
    val complete = c.linked && missing.isEmpty()
    LaunchedEffect(ready, c.busy, complete, active) {
        if (active) setup = false else if (ready && !c.busy && !complete) setup = true
    }

    if (c.message != 0) Text(stringResource(c.message), color = MaterialTheme.colorScheme.error)
    if (c.busy) {
        c.ticket?.let {
            Text(stringResource(R.string.pair_help),style = MaterialTheme.typography.titleLarge)
            PairingCode(it.export(),c.expiry - now())
            Secondary(R.string.cancel) { c.cancel() }
        } ?: CircularProgressIndicator()
        return
    }
    if (!ready) return
    if (setup && complete && !active) {
        val local by Monitor.localPower.collectAsState()
        PairingDone(role,baby && local.source == 1) {
            runCatching { c.start(role) }.onFailure { c.message = R.string.failed }
        }
        return
    }
    if (!active && missing.isNotEmpty() && (refused || c.linked)) {
        Panel {
            Title(R.string.permission_title)
            Text(stringResource(if (baby) R.string.permission_baby else R.string.permission_parent))
            Action(R.string.permissions) { permission.launch(missing.toTypedArray()) }
            Secondary(R.string.app_settings) {
                activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${activity.packageName}".toUri()))
            }
        }
        if (c.phones.isEmpty()) return
    }
    if (!active && !c.linked) WifiWarning()
    val connected by parentAccess.connected.collectAsState()
    PairedPhones(c.phones,connected,baby,active,c.pending,c::editParent,c::forgetBaby)
    if (baby) {
        if (c.phones.isEmpty()) Text(stringResource(R.string.pair_help_baby))
        if (c.phones.size >= MAX_PARENTS) Note(stringResource(R.string.parent_limit,MAX_PARENTS))
        else if (missing.isEmpty()) Action(if (c.linked) R.string.add_parent else R.string.pair) { c.run(role) }
        else if (!c.linked) Action(R.string.pair) { permission.launch(missing.toTypedArray()) }
    } else if (!active && c.phones.isEmpty()) {
        Text(stringResource(R.string.pair_help_parent))
        ScanPairing(activity,{ recheck(); refused = true }) { c.run(Role.PARENT,it) }
    }
}

@Composable
internal fun PairingDone(role: Role, battery: Boolean, start: () -> Unit) {
    val baby = role == Role.BABY
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp),horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(Icons.Default.CheckCircle,null,Modifier.size(72.dp),tint = Tone.HEALTHY.color())
        Text(stringResource(R.string.paired_done),style = MaterialTheme.typography.headlineLarge)
        Text(stringResource(if (baby) R.string.paired_baby else R.string.paired_parent),textAlign = TextAlign.Center)
        if (battery) Text(stringResource(R.string.plug_in),color = Tone.CAUTION.color())
        Action(R.string.start_monitor,start)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PairedPhones(phones: List<Phone>,connected: Set<String>,baby: Boolean,active: Boolean,
                          pending: Boolean,editParent: (String,String?) -> Unit,forgetBaby: () -> Unit) {
    // An ID is only useful to tell several unnamed parents apart.
    val ambiguous = baby && phones.size > 1 && phones.any { it.name.isBlank() }
    if (ambiguous) Note(stringResource(R.string.match_parent))
    for (phone in phones) key(phone.id) {
        val label = phone.name.ifBlank { stringResource(if (baby) R.string.parent else R.string.baby) }
        val showId = ambiguous && phone.name.isBlank()
        var confirm by remember { mutableStateOf(false) }
        var rename by remember { mutableStateOf(false) }
        var name by remember(phone.name) { mutableStateOf(phone.name) }
        Panel {
            Text(label,style = MaterialTheme.typography.titleLarge)
            if (showId) Note(stringResource(R.string.pair_id,phone.id))
            if (baby) {
                val online = phone.id in connected
                Text(stringResource(if (online) R.string.listening_now else R.string.disconnected),
                    color = if (online) Tone.HEALTHY.color() else Tone.QUIET.color())
            } else if (pending) Text(stringResource(R.string.pending),color = Tone.CAUTION.color())
            else Note(stringResource(R.string.match_baby,phone.id))
            if (rename) {
                OutlinedTextField(name,{ name = it.take(32) },singleLine = true,
                    modifier = Modifier.fillMaxWidth(),label = { Text(stringResource(R.string.phone_name)) })
                Secondary(R.string.apply) { editParent(phone.id,name); rename = false }
                TextButton(onClick = { rename = false; name = phone.name }) { Text(stringResource(R.string.cancel)) }
            } else if (!baby && active) Note(stringResource(R.string.remove_locked))
            else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (baby) TextButton(onClick = { rename = true }) { Text(stringResource(R.string.rename_phone)) }
                TextButton(onClick = { confirm = true }) {
                    Text(stringResource(R.string.forget),color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (confirm) AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.remove_phone,if (showId) "$label (${phone.id})" else label)) },
            text = { Text(if (baby) stringResource(R.string.revoke_help,label) else stringResource(R.string.remove_help)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    if (baby) editParent(phone.id,null) else forgetBaby()
                }) { Text(stringResource(R.string.forget),color = Tone.CRITICAL.color()) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
fun ManualConnection() {
    var manual by remember { mutableStateOf(Monitor.manual) }
    var invalid by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    Panel {
        Text(stringResource(R.string.manual_hint))
        OutlinedTextField(manual, { manual = it.take(64); invalid = false; saved = false }, singleLine = true,
            isError = invalid, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.manual)) })
        Action(R.string.apply) {
            invalid = !validOverride(manual)
            saved = !invalid
            if (!invalid) Monitor.manual = manual.trim()
        }
        if (invalid) Text(stringResource(R.string.manual_error),color = MaterialTheme.colorScheme.error)
        if (saved) Note(stringResource(R.string.manual_saved))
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
