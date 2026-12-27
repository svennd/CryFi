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

// 300 ms rides out ordinary Wi-Fi power saving. Up to 500 ms more can queue after a stall.
const val LIVE_PRIME = 15
const val LIVE_QUEUE = 25
const val MAX_LATE_MS = 5000L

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
        lan.listen(STREAM_PORT).use { listener ->
            val display = "${lan.local.hostAddress}|${listener.localPort}"
            state.update { it.copy(phase = Phase.WAITING, endpoint = display) }
            lan.advertise(id, listener.localPort).use {
                val slots = Semaphore(MAX_PARENTS + 3)
                val away = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
                fun host(socket: Socket, dialed: String? = null) {
                    if (!slots.tryAcquire()) { socket.close(); return }
                    launch(Dispatchers.IO) {
                        var parent: String? = null
                        try {
                            guarded(socket, lan) { extend ->
                                lan.address(socket.inetAddress.hostAddress!!)
                                val wire = secure(socket, tls, false)
                                wire.hello()
                                val credentials = wire.receive(Kind.AUTH).second
                                parent = parentAccess.join(credentials,socket) { vault.read(BABY) }
                                if (dialed != null) {
                                    if (away.size >= MAX_PARENTS) away.clear()
                                    away.add(dialed)
                                }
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
                val seeker = launch(Dispatchers.IO) { seek(lan,away,::host) }
                try {
                    while (isActive && lan.current()) {
                        val socket = try { listener.accept() } catch (_: SocketTimeoutException) { continue }
                        host(socket)
                    }
                } finally { seeker.cancel() }
            }
        }
    }

    // A second router blocks parents outside it from reaching this phone, but not the
    // reverse. While a paired parent is missing, look for it on the outer network.
    private suspend fun seek(lan: Lan, away: Set<String>, host: (Socket, String) -> Unit) {
        var complete = elapsedRealtime()
        var swept: Long? = null
        while (true) {
            delay(3000)
            try {
                val now = elapsedRealtime()
                if (vault.phones().size <= parentAccess.connected.value.size) { complete = now; continue }
                for (address in away.toList()) {
                    val socket = Socket()
                    if (runCatching { lan.connect(socket, Endpoint(address,PARENT_PORT), 600) }.isSuccess) host(socket,address)
                    else socket.close()
                }
                // Search eagerly after a loss, then slow down for a parent that is simply not in use.
                val pause = if (now - complete < 600000) 15000 else 60000
                if (swept == null || now - swept >= pause) {
                    lan.sweep(PARENT_PORT) { socket, endpoint -> host(socket,endpoint.host) }
                    swept = elapsedRealtime()
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { android.util.Log.w("LocalMonitor", "Search failed: ${e.javaClass.simpleName}") }
        }
    }

    // Dial the baby and wait for its call at the same time. The first connection wins.
    // The endpoint is null when the baby called, because that address cannot be dialed.
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun meet(lan: Lan, peer: Peer): Pair<Socket, Endpoint?> = coroutineScope {
        val result = CompletableDeferred<Pair<Socket, Endpoint?>>()
        val dialing = java.util.concurrent.atomic.AtomicReference<Socket>()
        fun offer(socket: Socket, endpoint: Endpoint?) {
            if (!result.complete(socket to endpoint)) socket.close()
        }
        val answer = launch(Dispatchers.IO) {
            lan.listen(PARENT_PORT).use { listener ->
                while (isActive && lan.current()) {
                    val socket = try { listener.accept() } catch (_: SocketTimeoutException) { continue }
                    offer(socket,null)
                    return@launch
                }
            }
            result.completeExceptionally(java.io.IOException("Wi-Fi changed"))
        }
        val dial = launch(Dispatchers.IO) {
            var attempt = 0
            var swept: Long? = null
            while (isActive) {
                val manual = Monitor.manual.trim()
                val socket = Socket()
                try {
                    val endpoint = if (manual.isNotEmpty()) {
                        require('|' in manual)
                        Endpoint(manual.substringBeforeLast('|'), manual.substringAfterLast('|').toInt())
                    } else {
                        // Return straight to an address that just worked. If that fails, the next
                        // attempt discovers again, then falls back to the saved address.
                        val direct = lastEndpoint.also { lastEndpoint = null }
                        direct ?: lan.find(peer.id) ?: peer.address
                    }
                    dialing.set(socket)
                    lan.connect(socket, endpoint)
                    offer(socket, endpoint)
                    return@launch
                } catch (e: CancellationException) { socket.close(); throw e }
                catch (_: Exception) { socket.close() }
                // The baby may have a new address on the outer network.
                if (manual.isEmpty() && attempt > 0 && swept.let { it == null || elapsedRealtime() - it > 30000 }) {
                    lan.sweep(STREAM_PORT, ::offer)
                    swept = elapsedRealtime()
                }
                val deadline = elapsedRealtime() + retryDelay(attempt++)
                while (!Monitor.retry && elapsedRealtime() < deadline) delay(100)
                Monitor.retry = false
            }
        }
        try { result.await() }
        catch (e: CancellationException) {
            // Do not leak a connection that arrived just as monitoring stopped.
            if (!result.completeExceptionally(e)) runCatching { result.getCompleted().first.close() }
            throw e
        } finally {
            answer.cancel()
            dial.cancel()
            // Unblock a dial in progress, unless it is the connection that won.
            val won = runCatching { result.getCompleted().first }.getOrNull()
            dialing.get()?.takeIf { it !== won }?.close()
        }
    }

    suspend fun listen(health: Health) {
        val saved = vault.read(PARENT)
        val peer = Peer.unpack(saved ?: requireNotNull(vault.read("pending")))
        val lan = Lan(context)
        val (socket, address) = meet(lan,peer)
        guarded(socket, lan) { extend ->
            lan.address(socket.inetAddress.hostAddress!!)
            val wire = secure(socket, tls(pin = peer.pin), true)
            val session = wire.authenticate(peer.credentials).number()
            val endpoint = address ?: peer.address
            if (saved == null || endpoint != peer.address) vault.save(PARENT, peer.at(endpoint).pack())
            if (saved == null) vault.save("pending", null)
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
        val queued = java.util.concurrent.atomic.AtomicInteger()
        // A burst beyond the limit skips forward. The gap restarts playout, not the session.
        val frames = Channel<AudioFrame>(LIVE_QUEUE, BufferOverflow.DROP_OLDEST) { queued.decrementAndGet() }
        val samples = mutableListOf<Double>()
        val lateness = Lateness()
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
                            pipeline.playStream({ audio.speaker({ health.playback(elapsedRealtime()) }, health::buffering, LIVE_PRIME) { route ->
                                state.update { it.copy(route = route) }
                            } }, filtered, prime = LIVE_PRIME)
                            break
                        } catch (e: AudioFailure) {
                            android.util.Log.w("LocalMonitor", "Playback fault: ${e.fault}")
                            // Jitter or a new speaker needs fresh playout at once. For a call, muted volume
                            // or a device error keep trying. The connection itself is fine, and the
                            // watchdog still alarms if sound does not return.
                            if (e.fault != Fault.UNDERRUN && e.fault != Fault.ROUTE) {
                                health.buffering()
                                delay(1000)
                            }
                            while (queued.get() > LIVE_PRIME && frames.tryReceive().isSuccess) queued.decrementAndGet()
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
                    require(rtt in 0..5000)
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
                    check(lateness.update(offset, now) < MAX_LATE_MS) { "Audio too late" }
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
