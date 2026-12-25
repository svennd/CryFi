package be.localbabymonitor.service

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock.*
import be.localbabymonitor.audio.*
import be.localbabymonitor.discovery.*
import be.localbabymonitor.monitoring.*
import be.localbabymonitor.monitoring.Phase
import be.localbabymonitor.security.*
import be.localbabymonitor.transport.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.*
import kotlinx.coroutines.flow.*
import java.net.*
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.Semaphore

private fun longBytes(t: Long) = ByteBuffer.allocate(8).putLong(t).array()
private fun ByteArray.number() = ByteBuffer.wrap(this).long

class Stream(private val context: Context, private val notify: (Warning?) -> Unit) {
    private val vault = Vault(context)
    private val audio = AndroidAudio(context.getSystemService(AudioManager::class.java))
    private val pipeline = Pipeline(::elapsedRealtimeNanos)
    private val state = Monitor.state
    private val powerWatch = PowerWatch()
    private val detector = ActivityDetector()
    private var lastEndpoint: Endpoint? = null

    suspend fun serve() = coroutineScope {
        val auth = requireNotNull(vault.read(BABY))
        val id = encode(vault.publicId())
        val tls = vault.server()
        val lan = Lan(context)
        lan.listen().use { listener ->
            val display = "${lan.local.hostAddress}|${listener.localPort}"
            state.update { it.copy(phase = Phase.WAITING, endpoint = display) }
            lan.advertise(id, listener.localPort).use {
                val slots = Semaphore(3)
                val streaming = AtomicBoolean()
                while (isActive && lan.current()) {
                    val socket = try { listener.accept() } catch (_: SocketTimeoutException) { continue }
                    if (streaming.get() || !slots.tryAcquire()) { socket.close(); continue }
                    launch(Dispatchers.IO) {
                        var owner = false
                        try {
                            guarded(socket, lan) { extend ->
                                lan.address(socket.inetAddress.hostAddress!!)
                                val wire = secure(socket, tls, false)
                                wire.hello()
                                val credentials = wire.receive(Kind.AUTH).second
                                require(MessageDigest.isEqual(auth, digest(credentials)))
                                check(streaming.compareAndSet(false, true))
                                owner = true
                                val session = randomBytes(8)
                                wire.send(Kind.OK, session)
                                state.update { it.copy(phase = Phase.CONNECTED, lastAudio = 0) }
                                transmit(wire, session.number(), extend)
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { if (!owner) delay(500) }
                        finally {
                            if (owner) {
                                if (isActive) state.update {
                                    it.copy(phase = if (it.phase == Phase.MIC) Phase.MIC else Phase.WAITING)
                                }
                                streaming.set(false)
                            }
                        }
                    }.invokeOnCompletion { socket.close(); slots.release() }
                }
            }
        }
    }

    private data class Capture(val seq: Long = -1, val time: Long = 0, val level: Levels = Levels(-96.0,-96.0),
                               val drops: Long = 0, val health: Int = 0)

    private suspend fun transmit(wire: Wire, id: Long, extend: () -> Unit) = coroutineScope {
        val progress = AtomicReference(Capture())
        val changes = Channel<Unit>(Channel.CONFLATED)
        launch { Monitor.localPower.collect { changes.trySend(Unit) } }
        launch {
            var n = 0L
            while (isActive) {
                val c = progress.get()
                val now = elapsedRealtime()
                val beat = Beat(id, n++, c.seq, if (c.seq < 0) 0 else now - c.time, c.drops,
                    Monitor.localPower.value, c.health, (c.level.rms * 100).toInt(), (c.level.peak * 100).toInt())
                wire.send(Kind.STATUS, beat.bytes())
                wire.send(Kind.PING, longBytes(now))
                withTimeoutOrNull(1000) { changes.receive() }
            }
        }
        launch {
            while (isActive) {
                val (kind, body) = wire.receive(Kind.PING, Kind.PONG, Kind.STOP, Kind.ERROR)
                when (kind) {
                    Kind.PING -> wire.send(Kind.PONG, body)
                    Kind.PONG -> { require(elapsedRealtime() - body.number() in 0..2500); extend() }
                    else -> error("Stopped")
                }
            }
        }
        try {
            pipeline.capture(audio::microphone) { frame ->
                val old = progress.get()
                val c = Capture(frame.sequence, frame.captureNs / 1000000, levels(frame.pcm),
                    old.drops + frame.sequence - old.seq - 1, 1)
                progress.set(c)
                if (old.seq < 0) changes.trySend(Unit)
                if (frame.sequence % 5 == 0L)
                    state.update { it.copy(rms = c.level.rms, drops = c.drops, lastAudio = c.time) }
                wire.write(AudioCodec.encode(frame))
            }
        } catch (e: Exception) {
            if (e is AudioFailure || e is SecurityException || e.cause is AudioFailure) {
                state.update { it.copy(phase = Phase.MIC) }
                runCatching { wire.send(Kind.ERROR, byteArrayOf(1)) }
            }
            throw e
        }
    }

    suspend fun listen(health: Health) {
        val saved = vault.read(PARENT)
        val peer = Peer.unpack(saved ?: requireNotNull(vault.read("pending")))
        val lan = Lan(context)
        val manual = Monitor.manual.trim()
        val address = if (manual.isNotEmpty()) {
            require('|' in manual)
            Endpoint(manual.substringBeforeLast('|'), manual.substringAfterLast('|').toInt())
        } else lan.find(peer.id) ?: lastEndpoint ?: peer.address
        val socket = Socket()
        guarded(socket, lan) { extend ->
            lan.connect(socket, address)
            val wire = secure(socket, tls(pin = peer.pin), true)
            val session = wire.authenticate(peer.credentials).number()
            if (saved == null) {
                vault.save(PARENT, peer.pack())
                vault.save("pending", null)
            }
            lastEndpoint = address
            health.begin(session)
            coroutineScope {
                val started = elapsedRealtime()
                launch {
                    while (isActive) {
                        delay(100)
                        val now = elapsedRealtime()
                        if (Monitor.retry || health.needsReset(now, started)) {
                            socket.close()
                            break
                        }
                    }
                }
                receive(wire, health, extend)
            }
        }
    }

    private suspend fun receive(wire: Wire, health: Health, extend: () -> Unit) = coroutineScope {
        val frames = Channel<AudioFrame>(6)
        val queued = java.util.concurrent.atomic.AtomicInteger()
        val samples = mutableListOf<Double>()
        var firstTime = -1L
        launch {
            while (isActive) {
                wire.send(Kind.PING, longBytes(elapsedRealtime()))
                delay(1000)
            }
        }
        launch {
            try {
                combine(Monitor.settings, state.map { it.calibration > 0 }.distinctUntilChanged()) { options, calibrating ->
                    if (calibrating) options.copy(mode = Mode.CONTINUOUS) else options
                }.map { it.playbackOnly() }.distinctUntilChanged().collectLatest { options ->
                    // On mode changes discard queued samples from the previous output path.
                    while (frames.tryReceive().isSuccess) { queued.decrementAndGet() }
                    state.update { it.copy(passing = options.mode == Mode.CONTINUOUS) }
                    var lastRefill: Long? = null
                    while (isActive) {
                        health.buffering()
                        val gate = Gate()
                        val filtered = frames.receiveAsFlow().mapNotNull { frame ->
                            queued.decrementAndGet()
                            try {
                                val level = levels(frame.pcm)
                                gate.process(frame, level.rms, options, level.peak).also {
                                    if (state.value.passing != gate.passing) state.update { it.copy(passing = gate.passing) }
                                }
                            } catch (_: Exception) {
                                Monitor.settings.update { it.copy(mode = Mode.CONTINUOUS,automatic = false) }
                                state.update { it.copy(filterError = true) }
                                null
                            }
                        }
                        try {
                            pipeline.playStream({ audio.speaker({ health.playback(elapsedRealtime()) }, health::buffering) { route ->
                                state.update { it.copy(route = route) }
                            } }, filtered, prime = 6)
                            break
                        } catch (e: AudioFailure) {
                            val now = elapsedRealtime()
                            android.util.Log.w("LocalMonitor", "Playback fault: ${e.fault}")
                            if (e.fault != Fault.UNDERRUN || now - (lastRefill ?: -5000L) < 2000) throw e
                            // A single jitter burst requires fresh playout, not a new TLS handshake.
                            lastRefill = now
                            while (frames.tryReceive().isSuccess) { queued.decrementAndGet() }
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { health.disconnect(Phase.OUTPUT); throw AudioFailure(Fault.OUTPUT) }
        }
        while (isActive) {
            val (kind, body) = wire.receive(Kind.STATUS, Kind.AUDIO, Kind.PING, Kind.PONG, Kind.ERROR, Kind.STOP)
            val now = elapsedRealtime()
            ensureActive()
            when (kind) {
                Kind.PING -> wire.send(Kind.PONG, body)
                Kind.PONG -> {
                    val rtt = now - body.number()
                    require(rtt in 0..2000)
                    state.update { it.copy(rtt = rtt) }
                    extend()
                }
                Kind.STATUS -> {
                    val b = Beat.parse(body)
                    health.status(b, now)
                    val s = Monitor.settings.value
                    if (b.power.source > 1) context.getSystemService(android.app.NotificationManager::class.java)
                        .cancel(be.localbabymonitor.R.string.unplugged)
                    for (warning in powerWatch.update(b.power, now, s.drainMinutes * 60000L))
                        if (s.unplug || warning != Warning.UNPLUGGED) notify(warning)
                    state.update { it.copy(power = b.power, lastPower = now, drops = b.drops, captureState = b.capture) }
                }
                Kind.AUDIO -> {
                    val frame = AudioCodec.read(packet(kind, body).inputStream())
                    val offset = now - frame.captureNs / 1000000
                    if (firstTime == -1L) firstTime = offset
                    require(offset - firstTime < 250)
                    firstTime = minOf(firstTime, offset)
                    health.raw(frame.sequence, now)
                    val db = levels(frame.pcm).rms
                    if (detector.detect(db, now, Monitor.settings.value)) notify(null)
                    if (state.value.calibration > 0) {
                        samples.add(db)
                        if (samples.size >= 1000) {
                            val value = baseline(samples)
                            state.update { it.copy(calibration = if (value == null) -1 else 0, proposed = value) }
                            samples.clear()
                        } else if (samples.size % 10 == 0) state.update { it.copy(calibration = samples.size) }
                    } else samples.clear()
                    if (frame.sequence % 5 == 0L) state.update { it.copy(rms = db, lastAudio = now, queued = queued.get()) }
                    queued.incrementAndGet()
                    check(frames.trySend(frame).isSuccess)
                }
                Kind.ERROR -> throw AudioFailure(Fault.INPUT)
                else -> error("Stopped")
            }
        }
    }
}
