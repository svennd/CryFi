package be.localbabymonitor

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import be.localbabymonitor.audio.*
import be.localbabymonitor.data.saveOptions
import be.localbabymonitor.service.*
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
private fun Option(label: Int, value: Int, range: IntRange, step: Int, unit: String, change: (Int) -> Unit) {
    var draft by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Text(stringResource(R.string.value, stringResource(label), draft.roundToInt(), unit))
    Slider(draft, { draft = it }, valueRange = range.first.toFloat()..range.last.toFloat(),
        steps = (range.last - range.first)/step - 1, onValueChangeFinished = { change(draft.roundToInt()) })
}

@Composable
fun Listening(snapshot: Snapshot) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val s by Monitor.settings.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    fun set(next: Settings) {
        Monitor.settings.value = next
        scope.launch { context.saveOptions(next) }
    }
    fun cancel() = Monitor.state.update { it.copy(calibration = 0, proposed = null) }
    if (snapshot.filterError) Text(stringResource(R.string.filter_error))
    if (s.mode != Mode.CONTINUOUS) {
        Text(stringResource(R.string.mode_delay, stringResource(if (s.mode == Mode.FIXED) R.string.fixed else R.string.adaptive), s.delayMs))
        Text(stringResource(if (snapshot.passing) R.string.passing else R.string.reducing))
        Text(stringResource(R.string.value, stringResource(R.string.threshold), s.limit(), "dBFS"))
        Action(R.string.continuous) { set(s.copy(mode = Mode.CONTINUOUS)) }
    } else Text(stringResource(R.string.continuous))
    Action(R.string.options) { expanded = !expanded }
    if (!expanded) return
    Text(stringResource(R.string.gate_warning))
    if (snapshot.calibration > 0) {
        Text(stringResource(R.string.calibrating, snapshot.calibration / 10))
        Action(R.string.cancel) { cancel() }
        return
    }
    if (snapshot.calibration < 0) Text(stringResource(R.string.cal_error))
    snapshot.proposed?.let { db ->
        Button(onClick = { set(s.copy(baseline = db, mode = Mode.ADAPTIVE)); cancel() }) {
            Text(stringResource(R.string.accept, db))
        }
        Action(R.string.cancel) { cancel() }
    }
    Action(R.string.fixed) { set(s.copy(mode = Mode.FIXED)) }
    if (s.baseline != null) {
        Text(stringResource(R.string.baseline, s.baseline!!))
        Action(R.string.adaptive) { set(s.copy(mode = Mode.ADAPTIVE)) }
    }
    if (snapshot.phase == be.localbabymonitor.monitoring.Phase.LIVE) Action(R.string.calibrate) {
        set(s.copy(mode = Mode.CONTINUOUS))
        Monitor.state.update { it.copy(calibration = 1, proposed = null) }
    }
    if (s.mode == Mode.FIXED)
        Option(R.string.threshold,s.threshold,-65..-20,1,"dBFS") { set(s.copy(threshold = it)) }
    if (s.mode == Mode.ADAPTIVE)
        Option(R.string.margin,s.margin,3..15,1,"dB") { set(s.copy(margin = it)) }
    if (s.mode != Mode.CONTINUOUS) {
        Text(stringResource(R.string.delay_time))
        Switch(s.delayMs > 0, { set(s.copy(delayMs = if (it) 1000 else 0)) })
        if (s.delayMs > 0) Option(R.string.delay_time,s.delayMs,260..1000,20,"ms") {
            set(s.copy(delayMs = it, openMs = minOf(it, s.openMs)))
        }
        Option(R.string.opening,s.openMs,100..(if (s.delayMs == 0) 300 else minOf(300, s.delayMs)),20,"ms") { set(s.copy(openMs = it)) }
        Option(R.string.hold,s.holdMs,500..5000,100,"ms") { set(s.copy(holdMs = it)) }
        Option(R.string.attenuation,s.attenuation,5..40,1,"dB") { set(s.copy(attenuation = it)) }
    }
    Text(stringResource(R.string.alerts))
    Switch(s.alerts, { set(s.copy(alerts = it)) })
    if (s.alerts) {
        Option(R.string.alert_level,s.alertDb,-65..-20,1,"dBFS") { set(s.copy(alertDb = it)) }
        Option(R.string.duration,s.alertMs,100..2000,100,"ms") { set(s.copy(alertMs = it)) }
        Option(R.string.cooldown,s.cooldown,5..120,5,"s") { set(s.copy(cooldown = it)) }
    }
    Text(stringResource(R.string.unplug_alert))
    Switch(s.unplug, { set(s.copy(unplug = it)) })
    Option(R.string.minutes,s.drainMinutes,1..30,1,"min") { set(s.copy(drainMinutes = it)) }
    Action(R.string.reset) { cancel(); set(Settings()) }
}
