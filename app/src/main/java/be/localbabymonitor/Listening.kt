package be.localbabymonitor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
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
internal fun Option(label: Int, value: Int, default: Int, range: IntRange, step: Int, unit: Int, change: (Int) -> Unit) {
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
fun Toggle(label: Int, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(enabled,
        role = androidx.compose.ui.semantics.Role.Switch,onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(enabled, null)
    }
}

@Composable
fun preferenceWriter(): (Settings) -> Unit {
    val context = LocalContext.current.applicationContext
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    return { next ->
        Monitor.settings.value = next
        owner.lifecycleScope.launch { context.saveOptions(next) }
    }
}

@Composable
fun ModeSelector(s: Settings) {
    val set = preferenceWriter()
    var ask by remember { mutableStateOf(false) }
    fun select(mode: Mode) {
        Monitor.state.update { it.copy(calibration = 0, proposed = null, filterError = false) }
        set(s.copy(mode = mode, explained = s.explained || mode == Mode.VOX, calibrationInvalid = false))
    }
    if (ask) Confirm(R.string.vox,R.string.vox_intro,R.string.use_vox,{ ask = false }) {
        ask = false
        select(Mode.VOX)
    }
    val colors = MaterialTheme.colorScheme
    val group = Modifier.fillMaxWidth().background(colors.surfaceVariant,cardShape).padding(4.dp).selectableGroup()
    @Composable fun segment(mode: Mode,modifier: Modifier) {
        val active = mode == s.mode
        Box(modifier.heightIn(min = 48.dp).clip(control)
            .background(if (active) colors.primary else colors.surfaceVariant)
            .selectable(active,role = androidx.compose.ui.semantics.Role.RadioButton) {
                if (mode == Mode.VOX && !s.explained) ask = true else select(mode)
            }.padding(4.dp),contentAlignment = Alignment.Center) {
            Text(stringResource(if (mode == Mode.VOX) R.string.vox else R.string.mode_open),
                style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                color = if (active) colors.onPrimary else colors.onSurfaceVariant)
        }
    }
    if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f) {
        Column(group) { Mode.entries.forEach { segment(it,Modifier.fillMaxWidth()) } }
    } else Row(group.height(IntrinsicSize.Min)) {
        Mode.entries.forEach { segment(it,Modifier.weight(1f).fillMaxHeight()) }
    }
}

@Composable
fun CalibrationPanel(snapshot: Snapshot,accept: (Int) -> Unit, cancel: () -> Unit, start: () -> Unit) {
    Panel {
        Title(R.string.cal_title)
        Note(stringResource(R.string.quiet_room))
        when {
            snapshot.calibration > 0 -> {
                Text(stringResource(R.string.calibrating,snapshot.calibration / 10))
                LinearProgressIndicator({ snapshot.calibration / 1000f },Modifier.fillMaxWidth())
                Secondary(R.string.cancel,cancel)
            }
            snapshot.proposed != null -> {
                Text(stringResource(R.string.cal_done))
                Button(onClick = { accept(snapshot.proposed) },shape = control,modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.cal_use))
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
fun Listening(snapshot: Snapshot, page: Page) {
    val s by Monitor.settings.collectAsState()
    val set = preferenceWriter()
    val d = Settings()
    if (page == Page.ALERTS) {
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
    fun cancel() = Monitor.state.update { it.copy(calibration = 0, proposed = null) }
    if (page == Page.LISTEN) {
        ModeSelector(s)
        if (s.calibrationInvalid) Text(stringResource(R.string.invalid_noise),color = LocalSignals.current.warning)
        if (s.mode == Mode.CONTINUOUS) Note(stringResource(R.string.mode_note))
        else if (snapshot.phase == Phase.LIVE) Title(snapshot.status(s.mode).detail)
        Note(if (s.delayMs > 0) stringResource(R.string.delay_help,s.delayMs) else stringResource(R.string.no_delay))
        Panel {
            val name = stringResource(R.string.sensitivity)
            Title(R.string.sensitivity)
            var draft by remember(s.sensitivity) { mutableFloatStateOf(s.sensitivity) }
            Slider(draft,{ draft = it },Modifier.semantics { contentDescription = name },
                onValueChangeFinished = { set(s.withSensitivity(draft)) })
            Row(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.loud), Modifier.weight(1f))
                Text(stringResource(R.string.quiet), Modifier.weight(1f),textAlign = TextAlign.End)
            }
            Note(stringResource(R.string.test_vox))
            if (s.baseline == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.auto_noise),Modifier.weight(1f))
                    Switch(false,null,enabled = false)
                }
                Note(stringResource(R.string.auto_help))
            } else {
                Toggle(R.string.auto_noise,s.automatic) { set(s.copy(automatic = it)) }
                Secondary(R.string.forget_noise) {
                    cancel()
                    set(s.copy(mode = Mode.CONTINUOUS,baseline = null,automatic = false))
                }
            }
        }
        Note(stringResource(R.string.vox_notice))
        CalibrationPanel(snapshot, { db ->
            cancel()
            set(s.copy(mode = Mode.VOX,baseline = db,automatic = true,explained = true,calibrationInvalid = false))
        }, ::cancel) {
            set(s.copy(mode = Mode.CONTINUOUS))
            Monitor.state.update { it.copy(calibration = 1, proposed = null) }
        }
        return
    }
    Panel {
        if (snapshot.phase == Phase.LIVE) AudioLevelMeter(snapshot.rms,s)
        if (s.mode == Mode.CONTINUOUS || !s.automatic) s.baseline?.let { Note(stringResource(R.string.baseline,it)) }
        Option(R.string.threshold,s.threshold,d.threshold,-65..-20,1,R.string.unit_dbfs) { set(s.copy(threshold = it)) }
        Option(R.string.margin,s.margin,d.margin,3..15,1,R.string.unit_db) { set(s.copy(margin = it)) }
        Option(R.string.hysteresis,s.hysteresis,d.hysteresis,1..10,1,R.string.unit_db) { set(s.copy(hysteresis = it)) }
        Toggle(R.string.delay_time,s.delayMs > 0) { set(s.copy(delayMs = if (it) 1000 else 0)) }
        if (s.delayMs > 0) Option(R.string.delay_time,s.delayMs,d.delayMs,260..1000,20,R.string.unit_ms) {
            set(s.copy(delayMs = it, openMs = minOf(it,s.openMs)))
        }
        Option(R.string.opening,s.openMs,d.openMs,100..(if (s.delayMs == 0) 300 else minOf(300,s.delayMs)),20,R.string.unit_ms) { set(s.copy(openMs = it)) }
        Option(R.string.hold,s.holdMs,d.holdMs,500..5000,100,R.string.unit_ms) { set(s.copy(holdMs = it)) }
        Toggle(R.string.mute_quiet,s.mute) { set(s.copy(mute = it)) }
        if (!s.mute) Option(R.string.attenuation,s.attenuation,d.attenuation,5..40,1,R.string.unit_db) { set(s.copy(attenuation = it)) }
    }
    Secondary(R.string.reset) {
        cancel()
        set(d.copy(alerts = s.alerts,alertDb = s.alertDb,alertMs = s.alertMs,cooldown = s.cooldown,
            unplug = s.unplug,drainMinutes = s.drainMinutes,lowBattery = s.lowBattery,
            drainAlert = s.drainAlert,restored = s.restored,connected = s.connected,alarmMinutes = s.alarmMinutes))
    }
}
