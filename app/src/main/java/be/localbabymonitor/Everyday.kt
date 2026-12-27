package be.localbabymonitor

import android.media.AudioDeviceInfo
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import be.localbabymonitor.audio.Settings
import be.localbabymonitor.monitoring.*
import be.localbabymonitor.service.*

@Composable
private fun PowerControl(active: Boolean, paired: Boolean, tone: Tone, click: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    // Hollow means nobody is listening. Only confirmed live sound turns the button solid green.
    val filled = active && tone != Tone.CAUTION
    val color = if (!active || tone == Tone.QUIET) colors.primary else tone.color()
    val glyph = if (filled) colors.background else color
    val label = stringResource(when {
        active -> R.string.stop_monitor
        !paired -> R.string.pairing
        else -> R.string.start_monitor
    })
    Box(Modifier.size(132.dp).background(color.copy(alpha = .09f),CircleShape).padding(10.dp)
        .clip(CircleShape).background(if (filled) color else colors.background)
        .border(4.dp,color,CircleShape)
        .semantics { contentDescription = label }.clickable(role = androidx.compose.ui.semantics.Role.Button,onClick = click),
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(50.dp)) {
            val pen = 5.dp.toPx()
            drawArc(glyph,-54f,288f,false,style = Stroke(pen,cap = StrokeCap.Round))
            drawLine(glyph,Offset(center.x,-2.dp.toPx()),center,pen,StrokeCap.Round)
        }
    }
}

@Composable
private fun ActivityLevel(db: Double?) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(R.string.activity_level)
    Canvas(Modifier.size(94.dp,32.dp).semantics {
        if (db != null) contentDescription = label
    }) {
        if (db != null) repeat(9) { i ->
            val x = center.x + (i-4)*10.dp.toPx()
            val h = (3+i*1.25f).dp.toPx()
            drawLine(if (db > -76 + i*8) colors.primary else colors.outline.copy(alpha = .28f),
                Offset(x,center.y-h),Offset(x,center.y+h),5.dp.toPx(),StrokeCap.Round)
        }
    }
}

@Composable
private fun Battery(power: Power, stale: Boolean, parent: Boolean) {
    val warning = !stale && (power.source == 1 || power.percent in 0..19)
    val color = when {
        !stale && power.percent in 0..9 -> Tone.CRITICAL
        warning -> Tone.CAUTION
        else -> Tone.QUIET
    }.color()
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Symbol(Glyph.BATTERY,color)
        Column(Modifier.weight(1f)) {
            Text(stringResource(if (parent) R.string.baby else R.string.device_title),style = MaterialTheme.typography.titleMedium)
            if (power.percent >= 0 || !stale && power.source != 0) Text(stringResource(when {
                stale -> R.string.last_known
                power.source == 1 -> if (parent) R.string.unplug else R.string.plug_in
                power.state == 1 -> R.string.charging
                power.source > 1 -> R.string.plugged
                else -> R.string.unknown
            }),color = color,style = MaterialTheme.typography.bodyMedium)
            if (!stale && power.percent in 0..19) Text(stringResource(
                if (power.percent < 10) R.string.critical_status else R.string.low_status),color = color)
        }
        Text(if (power.percent >= 0) stringResource(R.string.battery_number,power.percent) else "—",
            color = color,style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
fun Everyday(s: Snapshot, role: Role, options: Settings, clock: Long, local: Power,
             paired: Boolean, start: () -> Unit, stop: () -> Unit,
             guide: (@Composable () -> Unit)? = null, volume: @Composable () -> Unit) {
    val active = s.role != null
    val parent = role == Role.PARENT
    // A running session implies a pairing, even if the app was reopened and has not read it yet.
    val usable = paired || active
    val status = s.status(options.mode)
    val fault = active && status.tone == Tone.CRITICAL
    var confirm by remember(active) { mutableStateOf(false) }
    if (confirm) Confirm(R.string.stop_title,if (parent) R.string.stop_parent else R.string.stop_baby,
        R.string.stop_monitor,{ confirm = false }) { confirm = false; stop() }
    Column(Modifier.fillMaxWidth().padding(top = if (fault) 8.dp else 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (fault) Icon(Icons.Default.Warning,null,Modifier.size(68.dp),tint = status.tone.color())
        else PowerControl(active,paired,status.tone) { if (active) confirm = true else start() }
        Column(Modifier.semantics(mergeDescendants = true) {
            liveRegion = if (fault) LiveRegionMode.Assertive else LiveRegionMode.Polite
        },horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (!parent && s.phase == Phase.OFF) stringResource(R.string.off)
                else androidx.compose.ui.platform.LocalContext.current.statusTitle(s,status),
                style = MaterialTheme.typography.headlineLarge,color = status.tone.color(),textAlign = TextAlign.Center)
            val detail = if (!paired && s.phase == Phase.OFF) R.string.start_pair else status.detail
            Text(stringResource(detail),textAlign = TextAlign.Center,color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (fault) {
            if (s.alarm) {
                if (s.snoozed > 0) Text(stringResource(R.string.snoozed,(s.snoozed+59999)/60000))
                else Action(R.string.ack) { Monitor.acknowledge() }
            }
        } else {
            ActivityLevel(s.rms.takeIf { s.phase in listOf(Phase.LIVE,Phase.CONNECTED) &&
                s.lastAudio > 0 && clock-s.lastAudio < 2000 })
            if (guide != null) guide()
            else if (parent && usable) ModeSelector(options)
        }
        if (!parent || active) Battery(if (parent) s.power else local,
            parent && (s.phase != Phase.LIVE || fault || s.lastPower == 0L || clock-s.lastPower >= 2000),parent)
        if (parent && local.percent in 0..19) Text(stringResource(R.string.local_battery_warning,local.percent),
            color = if (local.percent < 10) Tone.CRITICAL.color() else Tone.CAUTION.color())
        if (fault) Secondary(R.string.stop_monitor) { confirm = true }
        if (parent && usable && (!fault || s.phase == Phase.OUTPUT)) {
            volume()
            if (s.route != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER && s.route != 0)
                Text(outputLabel(s.route) + " · " + stringResource(R.string.route_warn),color = Tone.CAUTION.color())
            if (s.filterError || options.calibrationInvalid || s.calibration < 0)
                Text(stringResource(when {
                    s.filterError -> R.string.filter_error
                    options.calibrationInvalid -> R.string.invalid_noise
                    else -> R.string.cal_error
                }),color = Tone.CAUTION.color())
        }
    }
}
