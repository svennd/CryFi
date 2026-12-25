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
import java.util.concurrent.Semaphore

internal fun longBytes(t: Long) = ByteBuffer.allocate(8).putLong(t).array()
internal fun ByteArray.number() = ByteBuffer.wrap(this).long

class Stream(private val context: Context, private val notify: (Warning?) -> Unit) {
    private val vault = Vault(context)
    private val audio = AndroidAudio(context.getSystemService(AudioManager::class.java))
    private val pipeline = Pipeline(::elapsedRealtimeNanos)
    private val state = Monitor.state
    private val powerWatch = PowerWatch()
    private val detector = ActivityDetector()
    private var lastEndpoint: Endpoint? = null

    suspend fun serve() = coroutineScope {
        val hub = MicrophoneHub(this, { consume -> pipeline.capture(audio::microphone,consume = consume) }) { phase, frame, drops ->
            if (isActive) state.update {
                it.copy(phase = phase, lastAudio = frame?.captureNs?.div(1000000) ?: 0L,
                    rms = frame?.let { sample -> levels(sample.pcm).rms } ?: -96.0, drops = drops)
            }
        }
        val id = encode(vault.publicId())
        val tls = vault.server()
        val lan = Lan(context)
        lan.listen().use { listener ->
            val display = "${lan.local.hostAddress}|${listener.localPort}"
            state.update { it.copy(phase = Phase.WAITING, endpoint = display) }
            lan.advertise(id, listener.localPort).use {
                val slots = Semaphore(MAX_PARENTS + 3)
                while (isActive && lan.current()) {
                    val socket = try { listener.accept() } catch (_: SocketTimeoutException) { continue }
                    if (!slots.tryAcquire()) { socket.close(); continue }
                    launch(Dispatchers.IO) {
                        var parent: String? = null
                        try {
                            guarded(socket, lan) { extend ->
                                lan.address(socket.inetAddress.hostAddress!!)
                                val wire = secure(socket, tls, false)
                                wire.hello()
                                val credentials = wire.receive(Kind.AUTH).second
                                parent = parentAccess.join(credentials,socket) { vault.read(BABY) }
                                val session = randomBytes(8)
                                wire.send(Kind.OK, session)
                                val frames = hub.subscribe()
                                try { transmit(wire,session.number(),extend,frames,socket) }
                                finally { hub.unsubscribe(frames) }
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { if (parent == null) delay(500) }
                        finally { parent?.let { parentAccess.leave(it,socket) } }
                    }.invokeOnCompletion { socket.close(); slots.release() }
                }
            }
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
            health.begin(session,elapsedRealtime())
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
                    for (warning in powerWatch.update(b.power, now, s.drainMinutes * 60000L)) notify(warning)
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
