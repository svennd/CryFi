package be.localbabymonitor.audio

import be.localbabymonitor.transport.*
import java.util.ArrayDeque
import kotlin.math.*

enum class Mode { CONTINUOUS, VOX }
data class Settings(
    val mode: Mode = Mode.CONTINUOUS, val threshold: Int = -45, val margin: Int = 8,
    val baseline: Int? = null, val holdMs: Int = 2000, val openMs: Int = 140,
    val delayMs: Int = 1000, val attenuation: Int = 20, val alerts: Boolean = false,
    val alertDb: Int = -35, val alertMs: Int = 300, val cooldown: Int = 30,
    val unplug: Boolean = true, val drainMinutes: Int = 5,
    val automatic: Boolean = false, val mute: Boolean = true, val hysteresis: Int = 4,
    val explained: Boolean = false, val calibrationInvalid: Boolean = false,
    val lowBattery: Boolean = true, val drainAlert: Boolean = true, val restored: Boolean = false,
    val connected: Boolean = true, val alarmMinutes: Int = be.localbabymonitor.monitoring.ALARM_MINUTES
) {
    fun limit() = if (automatic) (requireNotNull(baseline) + margin).coerceIn(-65,-20) else threshold
    val sensitivity get() = if (automatic) (15-margin)/12f else (-20-threshold)/45f
    fun withSensitivity(fraction: Float): Settings {
        val f = fraction.coerceIn(0f,1f)
        return copy(threshold = -20 - (45*f).roundToInt(), margin = 15 - (12*f).roundToInt())
    }
    fun migrate(stored: String): Settings {
        val auto = stored == "ADAPTIVE" || (stored != "FIXED" && automatic)
        val valid = baseline in -95..-30
        val invalid = auto && !valid || stored !in setOf("CONTINUOUS","FIXED","ADAPTIVE","VOX")
        return copy(
            mode = if (invalid || stored == "CONTINUOUS") Mode.CONTINUOUS else Mode.VOX,
            automatic = auto && valid, baseline = baseline.takeIf { valid },
            calibrationInvalid = invalid || calibrationInvalid,
            threshold = threshold.coerceIn(-65,-20), margin = margin.coerceIn(3,15),
            hysteresis = hysteresis.coerceIn(1,10), holdMs = holdMs.coerceIn(500,5000),
            openMs = openMs.coerceIn(100,300), attenuation = attenuation.coerceIn(5,40),
            delayMs = if (delayMs == 0) 0 else (delayMs/20).coerceIn(13,50)*20
        )
    }

    // Only settings affecting the actual output may restart the playback worker.
    fun playbackOnly() = if (mode == Mode.CONTINUOUS) Settings() else Settings(
        mode = mode, threshold = threshold, automatic = automatic, baseline = baseline, margin = margin,
        holdMs = holdMs, openMs = openMs, delayMs = delayMs, attenuation = attenuation,
        hysteresis = hysteresis, mute = mute
    )
}

fun baseline(samples: List<Double>): Int? {
    if (samples.size < 750) return null
    val sorted = samples.sorted()
    val low = sorted[sorted.size / 5]
    if (low <= -95 || low > -30 || sorted[sorted.size * 3 / 4] - low > 8) return null
    return low.roundToInt()
}

class Gate {
    private val pending = ArrayDeque<AudioFrame>()
    private var config: Settings? = null
    private var above = 0
    private var hold = 0
    private var gain = 1.0
    var passing = true; private set
    fun process(raw: AudioFrame, db: Double, s: Settings, peak: Double = db): AudioFrame? {
        if (config != s) {
            pending.clear(); above = 0; hold = 0; gain = if (s.mute) 0.0 else 10.0.pow(-s.attenuation/20.0)
            passing = s.mode == Mode.CONTINUOUS
            config = s
        }
        if (s.mode == Mode.CONTINUOUS) return raw
        val limit = s.limit()
        above = if (db >= limit) above + 20 else 0
        // A strong short peak can qualify before the RMS attack completes.
        val transient = peak >= limit + 12 && peak - db >= 6 && db >= limit - 6
        if (above >= s.openMs || transient || passing && db >= limit - s.hysteresis) {
            passing = true
            hold = s.holdMs + s.delayMs
        } else {
            hold -= 20
            if (hold <= 0) passing = false
        }
        pending.add(raw)
        if (pending.size <= s.delayMs / 20) return null
        val frame = pending.removeFirst()
        val target = if (passing) 1.0 else if (s.mute) 0.0 else 10.0.pow(-s.attenuation / 20.0)
        val pcm = ShortArray(SAMPLES) { i ->
            val g = gain + (target - gain) * ((i + 1) / 160.0).coerceAtMost(1.0)
            (frame.pcm[i] * g).roundToInt().coerceIn(-32768,32767).toShort()
        }
        gain = target
        return frame.copy(pcm = pcm)
    }
}

class ActivityDetector {
    private var duration = 0
    private var next = 0L
    fun detect(db: Double, now: Long, s: Settings): Boolean {
        duration = if (s.alerts && db >= s.alertDb) duration + 20 else 0
        if (duration < s.alertMs || now < next) return false
        next = now + s.cooldown * 1000L
        duration = 0
        return true
    }
}
