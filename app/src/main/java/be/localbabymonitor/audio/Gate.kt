package be.localbabymonitor.audio

import be.localbabymonitor.transport.*
import java.util.ArrayDeque
import kotlin.math.*

enum class Mode { CONTINUOUS, FIXED, ADAPTIVE }
data class Settings(
    val mode: Mode = Mode.CONTINUOUS, val threshold: Int = -45, val margin: Int = 8,
    val baseline: Int? = null, val holdMs: Int = 2000, val openMs: Int = 140,
    val delayMs: Int = 1000, val attenuation: Int = 20, val alerts: Boolean = false,
    val alertDb: Int = -35, val alertMs: Int = 300, val cooldown: Int = 30,
    val unplug: Boolean = true, val drainMinutes: Int = 5
) {
    fun limit() = if (mode == Mode.ADAPTIVE) (requireNotNull(baseline) + margin).coerceIn(-65,-20) else threshold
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
    fun process(raw: AudioFrame, db: Double, s: Settings): AudioFrame? {
        if (config != s) {
            pending.clear(); above = 0; hold = 0; gain = 1.0
            passing = s.mode == Mode.CONTINUOUS
            config = s
        }
        if (s.mode == Mode.CONTINUOUS) return raw
        val limit = s.limit()
        above = if (db >= limit) above + 20 else 0
        if (above >= s.openMs || passing && db >= limit - 4) {
            passing = true
            hold = s.holdMs + s.delayMs
        } else {
            hold -= 20
            if (hold <= 0) passing = false
        }
        pending.add(raw)
        if (pending.size <= s.delayMs / 20) return null
        val frame = pending.removeFirst()
        val target = if (passing) 1.0 else 10.0.pow(-s.attenuation / 20.0)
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
