package be.localbabymonitor.monitoring

import java.nio.ByteBuffer
import kotlin.random.Random

data class Power(val percent: Int = -1, val source: Int = 0, val state: Int = 0,
                 val present: Int = 0, val health: Int = -1, val temperature: Int = Int.MIN_VALUE)

data class Beat(val session: Long, val number: Long, val sequence: Long, val age: Long,
                val drops: Long, val power: Power, val capture: Int, val rms: Int, val peak: Int) {
    fun bytes() = ByteBuffer.allocate(62).apply {
        putLong(session); putLong(number); putLong(sequence); putLong(age); putLong(drops)
        put(power.percent.toByte()); put(power.source.toByte()); put(power.state.toByte())
        put(capture.toByte()); putInt(rms); putInt(peak); put(power.present.toByte())
        putInt(power.health); putInt(power.temperature); put(0)
    }.array()

    companion object {
        fun parse(bytes: ByteArray) = with(ByteBuffer.wrap(bytes)) {
            val session = long; val number = long; val seq = long; val age = long; val drops = long
            val pct = get().toInt(); val src = get().toInt(); val state = get().toInt()
            val cap = get().toInt(); val rms = int; val peak = int
            val power = Power(pct, src, state, get().toInt(), int, int)
            require(number >= 0 && seq >= -1 && age >= 0 && drops >= 0 && pct in -1..100 &&
                src in 0..6 && state in 0..4 && cap in 0..2 && power.present in 0..2 &&
                rms in -9600..0 && peak in rms..0 && get().toInt() == 0 && !hasRemaining())
            Beat(session, number, seq, age, drops, power, cap, rms, peak)
        }
    }
}

enum class Phase { OFF, STARTING, WAITING, CONNECTED, BUFFERING, LIVE, NETWORK, HEARTBEAT, AUDIO, MIC, OUTPUT, ERROR }

const val ALARM_MINUTES = 3
const val SNOOZE_MS = 600_000L

// Reports trouble at once on screen, but alarms only after a sustained loss of sound.
// Until then the app quietly keeps trying to get the sound back.
class Health(start: Long, private val alarmAfter: () -> Long = { ALARM_MINUTES * 60000L }) {
    private var armed = false
    private var since = start
    private var healthySince: Long? = null
    private var session: Long? = null
    private var beat = -1L
    private var sequence = -1L
    private var capture = -1L
    private var captureTime = start
    private var received = false
    private var played = false
    @Volatile var lastPlayback = 0L; private set
    private var mic = 0
    var heartbeat = start; private set
    var audio = start; private set
    var output = start; private set
    private var fault = Phase.NETWORK
    @Volatile var alarm = false; private set
    @Volatile var snoozeUntil = 0L; private set

    // Only the first authenticated OK starts the deadlines. Reconnects cannot
    // disarm the watchdog or postpone an existing loss alarm.
    @Synchronized fun begin(id: Long, now: Long) {
        if (!armed) {
            armed = true
            since = now
            heartbeat = now
            audio = now
            output = now
            captureTime = now
        }
        session = id
        beat = -1; sequence = -1; capture = -1; mic = 0
        received = false; played = false; healthySince = null
        fault = Phase.BUFFERING
    }
    @Synchronized fun disconnect(reason: Phase) {
        session = null
        healthySince = null
        fault = reason
    }
    @Synchronized fun status(b: Beat, now: Long) {
        require(b.session == session && b.number > beat && b.sequence >= capture)
        beat = b.number
        heartbeat = now
        mic = b.capture
        if (b.sequence > capture) {
            capture = b.sequence
            captureTime = now - b.age.coerceAtMost(60000)
        }
    }
    @Synchronized fun raw(seq: Long, now: Long) {
        require(seq > sequence)
        received = true; sequence = seq; audio = now
    }
    @Synchronized fun buffering() { played = false }
    @Synchronized fun playback(now: Long) { played = true; output = now; lastPlayback = now }
    @Synchronized fun acknowledge(now: Long) {
        if (alarm && now >= snoozeUntil) snoozeUntil = now + SNOOZE_MS
    }
    @Synchronized fun needsReset(now: Long, started: Long): Boolean =
        // Playback retries on its own. Only a silent connection is worth replacing.
        now - started >= 5000 && (session == null || mic == 2 ||
            now - minOf(heartbeat, audio, captureTime) >= 5000)

    @Synchronized fun tick(now: Long): Phase {
        if (!armed) return Phase.STARTING
        val state = when {
            session == null -> fault
            mic == 2 -> Phase.MIC
            now - heartbeat >= 2000 -> Phase.HEARTBEAT
            now - audio >= 2000 || now - captureTime >= 2000 -> Phase.AUDIO
            now - output >= 2000 -> Phase.OUTPUT
            !received || !played || mic != 1 || capture < 0 -> Phase.BUFFERING
            else -> Phase.LIVE
        }
        if (state == Phase.LIVE) {
            if (healthySince == null) healthySince = now
            if (now - healthySince!! >= 3000) {
                alarm = false; snoozeUntil = 0
            }
            if (!alarm) since = now
            return if (alarm) Phase.BUFFERING else state
        }
        healthySince = null
        val last = minOf(since, heartbeat, audio, output, captureTime)
        if (now - last >= alarmAfter()) alarm = true
        return state
    }
}

// How far audio has fallen behind the fastest delivery seen. The two phones' clocks
// drift, so the reference may rise by 200 ppm. Otherwise drift alone looks like delay
// after a few hours.
class Lateness {
    private var best = 0L
    private var at = -1L
    fun update(offset: Long, now: Long): Long {
        if (at < 0) { best = offset; at = now }
        val rise = (now - at) / 5000
        best = minOf(best + rise, offset)
        at += rise * 5000
        return offset - best
    }
}

fun retryDelay(attempt: Int, jitter: Int = Random.nextInt(0, 250)): Long =
    if (attempt <= 0) 0 else minOf(5000L, (1000L shl (attempt - 1).coerceAtMost(4)) + jitter)

enum class Warning { LOW, CRITICAL, UNPLUGGED, DRAIN }
class PowerWatch {
    private var previous = Power()
    private var low = false
    private var critical = false
    private var idleSince: Long? = null
    private var initial = -1
    private var drained = false
    private var lastUnplug = -10000L
    fun update(p: Power, now: Long, idleMs: Long = 300000): Set<Warning> = buildSet {
        if (p.percent >= 0) {
            if (p.percent < 10 && !critical) add(Warning.CRITICAL)
            else if (p.percent < 20 && !low) add(Warning.LOW)
            low = p.percent < 20 || low && p.percent < 23
            critical = p.percent < 10 || critical && p.percent < 13
        }
        if (previous.source > 1 && p.source == 1 && now - lastUnplug >= 5000) {
            add(Warning.UNPLUGGED)
            lastUnplug = now
        }
        if (p.source > 1 && p.state in 3..4 && p.percent >= 0) {
            if (idleSince == null) { idleSince = now; initial = p.percent }
            if (!drained && now - idleSince!! >= idleMs && p.percent < initial) {
                add(Warning.DRAIN); drained = true
            }
        } else { idleSince = null; drained = false }
        previous = p
    }
}
