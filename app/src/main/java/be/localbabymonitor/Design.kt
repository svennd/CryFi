package be.localbabymonitor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import be.localbabymonitor.monitoring.Phase
import be.localbabymonitor.service.Snapshot

enum class Appearance(val title: Int) { SYSTEM(R.string.system_theme), LIGHT(R.string.light_theme), NIGHT(R.string.night_theme) }
data class Signals(val good: Color, val warning: Color, val baby: Color)
val LocalSignals = staticCompositionLocalOf { Signals(Color(0xff17643a), Color(0xff875500), Color(0xff6b4a9e)) }
val cardShape = RoundedCornerShape(16.dp)
val control = RoundedCornerShape(12.dp)
private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)
private val type = Typography(
    headlineLarge = style(28,34,FontWeight.SemiBold), headlineMedium = style(24,30,FontWeight.SemiBold),
    titleLarge = style(18,24,FontWeight.Medium), titleMedium = style(16,22,FontWeight.Medium),
    bodyLarge = style(16,23), bodyMedium = style(14,20), labelLarge = style(16,22,FontWeight.Medium)
)

@Composable
fun MonitorTheme(night: Boolean, content: @Composable () -> Unit) {
    val ink = Color(if (night) 0xfff1f4f8 else 0xff172435)
    val colors = if (night) darkColorScheme(
        background = Color(0xff101722), surface = Color(0xff182333), surfaceVariant = Color(0xff223044),
        primary = Color(0xff9bc9fa), onPrimary = Color(0xff101722), onSurfaceVariant = Color(0xffbdcbd8),
        onSurface = ink, onBackground = ink, outline = Color(0xff778aa1), error = Color(0xffff9b9d)
    ) else lightColorScheme(
        background = Color(0xfff6f8fb), surface = Color.White, surfaceVariant = Color(0xffe9eef4),
        primary = Color(0xff315d91), onPrimary = Color.White, onSurfaceVariant = Color(0xff48586a),
        onSurface = ink, onBackground = ink, outline = Color(0xff66788d), error = Color(0xffb4232d)
    )
    val tones = if (night) Signals(Color(0xff8cd8ad), Color(0xffffd18b), Color(0xffcdb5f5))
        else Signals(Color(0xff17643a), Color(0xff875500), Color(0xff6b4a9e))
    CompositionLocalProvider(LocalSignals provides tones) {
        MaterialTheme(colorScheme = colors, typography = type, shapes = Shapes(medium = control, large = cardShape)) {
            ProvideTextStyle(type.bodyLarge, content)
        }
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = cardShape) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
fun Title(label: Int) = Text(stringResource(label), Modifier.semantics { heading() }, style = type.titleLarge)

@Composable
fun Note(text: String) = Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = type.bodyMedium)

@Composable
fun Action(label: Int, click: () -> Unit) {
    Button(onClick = click, shape = control, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        if (label == R.string.start_monitor) {
            Icon(Icons.Default.PlayArrow, null)
            Spacer(Modifier.width(8.dp))
        }
        Text(stringResource(label))
    }
}

@Composable
fun Secondary(label: Int, click: () -> Unit) {
    OutlinedButton(onClick = click, shape = control, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) { Text(stringResource(label)) }
}

@Composable
fun MenuRow(label: Int, icon: ImageVector, detail: String? = null, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = androidx.compose.ui.semantics.Role.Button,
        onClick = click).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon,null,tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(stringResource(label), style = type.titleMedium)
            if (detail != null) Note(detail)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null)
    }
}

enum class Glyph { MIC, SPEAKER, BATTERY, STOP, WIFI }

@Composable
fun Symbol(glyph: Glyph, color: Color = MaterialTheme.colorScheme.primary, size: Dp = 24.dp) {
    Canvas(Modifier.size(size)) {
        val scale = this.size.width / 24f
        val pen = 1.9f * scale
        val stroke = Stroke(pen, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Int, y: Int) = Offset(x * scale, y * scale)
        fun line(x: Int,y: Int,u: Int,v: Int) = drawLine(color,p(x,y),p(u,v),pen,StrokeCap.Round)
        fun box(x: Int,y: Int,w: Int,h: Int,r: Int) =
            drawRoundRect(color,p(x,y),Size(w*scale,h*scale), CornerRadius(r*scale),style = stroke)
        when (glyph) {
            Glyph.MIC -> {
                box(9,2,6,12,3)
                drawArc(color,0f,180f,false,p(5,4),Size(14*scale,14*scale),style=stroke)
                line(12,18,12,22)
            }
            Glyph.SPEAKER -> {
                val path = Path().apply {
                    moveTo(2*scale,9*scale)
                    for ((x,y) in listOf(6 to 9,11 to 5,11 to 19,6 to 15,2 to 15)) lineTo(x*scale,y*scale)
                    close()
                }
                drawPath(path,color,style=stroke)
                for (r in listOf(5,9)) drawArc(color,-48f,96f,false,p(12-r,12-r),Size(2*r*scale,2*r*scale),style=stroke)
            }
            Glyph.BATTERY -> { box(2,6,18,12,2); line(23,10,23,14) }
            Glyph.STOP -> drawRoundRect(color,p(5,5),Size(14*scale,14*scale),CornerRadius(2*scale))
            Glyph.WIFI -> {
                for (r in listOf(5,10,15)) drawArc(color,225f,90f,false,p(12-r,20-r),Size(2*r*scale,2*r*scale),style=stroke)
                drawCircle(color,1.4f*scale,p(12,20))
            }
        }
    }
}

/** Identifies the phone. Green, amber and red are reserved for its status. */
@Composable
fun Role.color() = if (this == Role.BABY) LocalSignals.current.baby else MaterialTheme.colorScheme.primary

enum class Tone { QUIET, HEALTHY, CAUTION, CRITICAL }
data class Status(val title: Int, val detail: Int, val tone: Tone)
fun android.content.Context.statusTitle(s: Snapshot,status: Status): String =
    if (status.title == R.string.connected_title && s.parents > 1) getString(R.string.parents_connected,s.parents)
    else getString(status.title)

fun Snapshot.status(mode: be.localbabymonitor.audio.Mode = be.localbabymonitor.audio.Mode.CONTINUOUS): Status {
    val base = when (phase) {
        Phase.OFF -> Status(R.string.inactive,R.string.off_help,Tone.QUIET)
        Phase.STARTING -> if (role == Role.PARENT) Status(R.string.not_listening,R.string.wait_baby,Tone.CAUTION)
            else Status(R.string.starting,R.string.starting_help,Tone.QUIET)
        Phase.WAITING -> Status(R.string.waiting,R.string.waiting_help,Tone.QUIET)
        Phase.CONNECTED -> if (lastAudio == 0L) Status(R.string.connected_title,R.string.starting_help,Tone.QUIET)
            else Status(R.string.connected_title,R.string.connected_help,Tone.HEALTHY)
        Phase.LIVE -> Status(R.string.live, when {
            mode == be.localbabymonitor.audio.Mode.CONTINUOUS -> R.string.listening_live
            passing -> R.string.detected
            else -> R.string.wait_sound
        },Tone.HEALTHY)
        Phase.BUFFERING -> Status(R.string.starting,R.string.starting_help,Tone.CAUTION)
        // These have one meaning and one remedy for a parent. Diagnostics shows the technical cause.
        Phase.NETWORK, Phase.HEARTBEAT, Phase.AUDIO ->
            Status(R.string.lost_title,if (role == Role.BABY) R.string.wifi_help else R.string.lost_help,Tone.CAUTION)
        Phase.MIC -> Status(R.string.mic_title,
            if (role == Role.BABY) R.string.mic_help_baby else R.string.mic_help,Tone.CRITICAL)
        Phase.OUTPUT -> Status(R.string.output_title,R.string.output_help,Tone.CRITICAL)
        Phase.ERROR -> Status(R.string.inactive,R.string.failed,Tone.CRITICAL)
    }
    return when {
        !alarm && role == Role.PARENT && phase in listOf(Phase.NETWORK,Phase.HEARTBEAT,Phase.AUDIO) ->
            Status(R.string.unstable,R.string.recover,Tone.CAUTION)
        !alarm -> base
        phase == Phase.BUFFERING || phase == Phase.LIVE -> Status(R.string.alarm_active,R.string.fault_recovery,Tone.CRITICAL)
        // Lead with the action. The detail names a single cause.
        else -> Status(R.string.check_baby,base.detail,Tone.CRITICAL)
    }
}

@Composable
fun Tone.color() = when (this) {
    Tone.QUIET -> MaterialTheme.colorScheme.onSurfaceVariant
    Tone.HEALTHY -> LocalSignals.current.good
    Tone.CAUTION -> LocalSignals.current.warning
    Tone.CRITICAL -> MaterialTheme.colorScheme.error
}

@Composable
fun MonitorStatusBanner(s: Snapshot, paired: Boolean = true) {
    val options by be.localbabymonitor.service.Monitor.settings.collectAsState()
    val status = s.status(options.mode)
    val color = status.tone.color()
    Panel(Modifier.semantics(mergeDescendants = true) {
        liveRegion = if (status.tone == Tone.CRITICAL) LiveRegionMode.Assertive else LiveRegionMode.Polite
    }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val icon = when (status.tone) {
                Tone.HEALTHY -> Icons.Default.CheckCircle
                Tone.QUIET -> Icons.Default.Info
                else -> Icons.Default.Warning
            }
            Icon(icon,null,Modifier.size(32.dp),tint = color)
            Text(LocalContext.current.statusTitle(s,status),style = type.headlineLarge,color = color)
        }
        Text(stringResource(if (s.phase == Phase.OFF && !paired) R.string.unpaired_help else status.detail))
    }
}
