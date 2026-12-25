package be.localbabymonitor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import be.localbabymonitor.audio.Mode
import be.localbabymonitor.audio.Settings
import be.localbabymonitor.data.saveOptions
import be.localbabymonitor.monitoring.Phase
import be.localbabymonitor.service.*
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
private fun Option(label: Int, value: Int, default: Int, range: IntRange, step: Int, unit: Int, change: (Int) -> Unit) {
    var draft by remember(value) { mutableFloatStateOf(value.toFloat()) }
    val name = stringResource(label)
    val formatted = stringResource(R.string.value,name,draft.roundToInt(),stringResource(unit))
    Column {
        Text(formatted)
        Slider(draft,{ draft = it },valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first)/step - 1, onValueChangeFinished = { change(draft.roundToInt()) },
            modifier = Modifier.semantics { contentDescription = name; stateDescription = formatted })
        if (value != default) TextButton(onClick = { change(default) }) { Text(stringResource(R.string.reset_value,name)) }
    }
}

@Composable
private fun Toggle(label: Int, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(enabled,
        role = androidx.compose.ui.semantics.Role.Switch,onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(enabled, null)
    }
}

@Composable
private fun preferenceWriter(): (Settings) -> Unit {
    val context = LocalContext.current.applicationContext
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    return { next ->
        Monitor.settings.value = next
        owner.lifecycleScope.launch { context.saveOptions(next) }
    }
}

@Composable
fun ModeSummary(s: Settings,snapshot: Snapshot) {
    val set = preferenceWriter()
    val gated = s.mode != Mode.CONTINUOUS
    if (snapshot.filterError) Text(stringResource(R.string.filter_error),color = LocalSignals.current.warning)
    val mode = when (s.mode) {
        Mode.CONTINUOUS -> R.string.mode_open
        Mode.FIXED -> R.string.fixed
        Mode.ADAPTIVE -> R.string.adaptive
    }
    Surface(shape = control,color = MaterialTheme.colorScheme.surfaceVariant) {
        Text(stringResource(mode),Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            color = MaterialTheme.colorScheme.onSurface,style = MaterialTheme.typography.titleMedium)
    }
    if (gated) {
        Note(stringResource(R.string.gate_delay,s.delayMs))
        if (snapshot.phase == Phase.LIVE) Text(stringResource(if (snapshot.passing) R.string.passing else R.string.reducing))
        Action(R.string.continuous) { set(s.copy(mode = Mode.CONTINUOUS)) }
    }
}

@Composable
fun CalibrationPanel(snapshot: Snapshot,accept: (Int) -> Unit, cancel: () -> Unit, start: () -> Unit) {
    Panel {
        Title(R.string.cal_title)
        Note(stringResource(R.string.cal_help))
        when {
            snapshot.calibration > 0 -> {
                Text(stringResource(R.string.calibrating,snapshot.calibration / 10))
                LinearProgressIndicator({ snapshot.calibration / 1000f },Modifier.fillMaxWidth())
                Secondary(R.string.cancel,cancel)
            }
            snapshot.proposed != null -> {
                Text(stringResource(R.string.cal_review,snapshot.proposed))
                Button(onClick = { accept(snapshot.proposed) },shape = control,modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.accept,snapshot.proposed))
                }
                Secondary(R.string.cal_cancel,cancel)
            }
            else -> {
                if (snapshot.calibration < 0) Text(stringResource(R.string.cal_error),color = LocalSignals.current.warning)
                if (snapshot.phase == Phase.LIVE) Secondary(R.string.calibrate,start)
                else Note(stringResource(R.string.cal_need))
            }
        }
    }
}

@Composable
fun Listening(snapshot: Snapshot, power: Boolean) {
    val s by Monitor.settings.collectAsState()
    val set = preferenceWriter()
    val d = Settings()
    if (power) {
        Panel {
            Toggle(R.string.alerts,s.alerts) { set(s.copy(alerts = it)) }
            Note(stringResource(R.string.activity_help))
            if (s.alerts) {
                Option(R.string.alert_level,s.alertDb,d.alertDb,-65..-20,1,R.string.unit_dbfs) { set(s.copy(alertDb = it)) }
                Option(R.string.duration,s.alertMs,d.alertMs,100..2000,100,R.string.unit_ms) { set(s.copy(alertMs = it)) }
                Option(R.string.cooldown,s.cooldown,d.cooldown,5..120,5,R.string.unit_sec) { set(s.copy(cooldown = it)) }
            }
        }
        Panel {
            Title(R.string.power_section)
            Toggle(R.string.unplug_alert,s.unplug) { set(s.copy(unplug = it)) }
            Option(R.string.minutes,s.drainMinutes,d.drainMinutes,1..30,1,R.string.unit_min) { set(s.copy(drainMinutes = it)) }
        }
        Note(stringResource(R.string.warning))
        return
    }
    var requested by remember { mutableStateOf<Settings?>(null) }
    fun cancel() = Monitor.state.update { it.copy(calibration = 0, proposed = null) }
    requested?.let { next ->
        Confirm(R.string.gate_confirm,R.string.gate_warning,R.string.gate_confirm,{ requested = null }) {
            cancel(); set(next); requested = null
        }
    }
    Panel {
        ModeSummary(s,snapshot)
        if (snapshot.phase == Phase.LIVE) AudioLevelMeter(snapshot.rms,s)
        if (s.mode == Mode.CONTINUOUS) Note(stringResource(R.string.mode_note))
        else Note(stringResource(R.string.gate_warning))
    }
    if (snapshot.calibration <= 0 && snapshot.proposed == null) {
        Panel {
            Title(R.string.mode_choose)
            Choice(R.string.mode_open,s.mode == Mode.CONTINUOUS) { set(s.copy(mode = Mode.CONTINUOUS)) }
            Choice(R.string.fixed,s.mode == Mode.FIXED) { requested = s.copy(mode = Mode.FIXED) }
            Note(stringResource(R.string.mode_fixed))
            if (s.baseline != null) {
                Choice(R.string.adaptive,s.mode == Mode.ADAPTIVE) { requested = s.copy(mode = Mode.ADAPTIVE) }
                Text(stringResource(R.string.baseline,s.baseline!!))
            }
            Note(stringResource(R.string.mode_adaptive))
        }
    }
    CalibrationPanel(snapshot, { db -> requested = s.copy(mode = Mode.ADAPTIVE,baseline = db) }, ::cancel) {
        set(s.copy(mode = Mode.CONTINUOUS))
        Monitor.state.update { it.copy(calibration = 1, proposed = null) }
    }
    if (s.mode != Mode.CONTINUOUS) Panel {
        Title(R.string.adjust)
        if (s.mode == Mode.FIXED)
            Option(R.string.threshold,s.threshold,d.threshold,-65..-20,1,R.string.unit_dbfs) { set(s.copy(threshold = it)) }
        else Option(R.string.margin,s.margin,d.margin,3..15,1,R.string.unit_db) { set(s.copy(margin = it)) }
        Toggle(R.string.delay_time,s.delayMs > 0) { set(s.copy(delayMs = if (it) 1000 else 0)) }
        if (s.delayMs > 0) Option(R.string.delay_time,s.delayMs,d.delayMs,260..1000,20,R.string.unit_ms) {
            set(s.copy(delayMs = it, openMs = minOf(it,s.openMs)))
        }
        Option(R.string.opening,s.openMs,d.openMs,100..(if (s.delayMs == 0) 300 else minOf(300,s.delayMs)),20,R.string.unit_ms) { set(s.copy(openMs = it)) }
        Option(R.string.hold,s.holdMs,d.holdMs,500..5000,100,R.string.unit_ms) { set(s.copy(holdMs = it)) }
        Option(R.string.attenuation,s.attenuation,d.attenuation,5..40,1,R.string.unit_db) { set(s.copy(attenuation = it)) }
    }
    Secondary(R.string.reset) {
        cancel()
        set(d.copy(alerts = s.alerts,alertDb = s.alertDb,alertMs = s.alertMs,cooldown = s.cooldown,
            unplug = s.unplug,drainMinutes = s.drainMinutes))
    }
}
