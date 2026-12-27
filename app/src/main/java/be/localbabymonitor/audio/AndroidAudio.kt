package be.localbabymonitor.audio

import android.annotation.SuppressLint
import android.media.*
import android.os.Build
import java.util.concurrent.Executor
import be.localbabymonitor.transport.*
import java.util.concurrent.atomic.AtomicBoolean

private fun checked(count: Int): Int {
    if (count == AudioRecord.ERROR_DEAD_OBJECT) throw AudioFailure(Fault.DEAD)
    return count
}

class AndroidAudio(private val manager: AudioManager) {
    // The activity requests RECORD_AUDIO immediately before the user-initiated test.
    @SuppressLint("MissingPermission")
    fun microphone(): Source {
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioRecord.getMinBufferSize(RATE, channel, encoding)
        if (minimum <= 0) throw AudioFailure(Fault.INPUT)
        val sources = buildList {
            if (manager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true")
                add(MediaRecorder.AudioSource.UNPROCESSED)
            add(MediaRecorder.AudioSource.MIC)
        }
        for (source in sources) {
            val record = try {
                AudioRecord(source, RATE, channel, encoding, maxOf(minimum, PCM_BYTES * 25))
            } catch (_: IllegalArgumentException) { continue }
            var started = false
            try {
                if (record.state != AudioRecord.STATE_INITIALIZED || record.sampleRate != RATE) continue
                record.startRecording()
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) continue
                val silenced = AtomicBoolean()
                val callback = if (Build.VERSION.SDK_INT >= 29) {
                    object : AudioManager.AudioRecordingCallback() {
                        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
                            if (configs.any { it.isClientSilenced }) silenced.set(true)
                        }
                    }.also { record.registerAudioRecordingCallback(Executor { it.run() }, it) }
                } else null
                started = true
                return object : Source {
                    override fun read(buffer: ShortArray, offset: Int, count: Int): Int {
                        if (Build.VERSION.SDK_INT >= 29 &&
                            (silenced.get() || record.activeRecordingConfiguration?.isClientSilenced == true))
                            throw AudioFailure(Fault.SILENCED)
                        return checked(record.read(buffer, offset, count, AudioRecord.READ_NON_BLOCKING))
                    }
                    override fun close() {
                        try {
                            if (Build.VERSION.SDK_INT >= 29 && callback != null)
                                record.unregisterAudioRecordingCallback(callback)
                            record.stop()
                        } finally { record.release() }
                    }
                }
            } catch (_: IllegalStateException) {
                // Some devices advertise unprocessed capture but cannot start it.
            } finally {
                if (!started) record.release()
            }
        }
        throw AudioFailure(Fault.INPUT)
    }

    fun speaker(): Sink = speaker({}, {}) {}

    fun speaker(onProgress: () -> Unit, onInterrupted: () -> Unit, prime: Int = 6, onRoute: (Int) -> Unit): Sink {
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val channel = AudioFormat.CHANNEL_OUT_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioTrack.getMinBufferSize(RATE, channel, encoding)
        if (minimum <= 0 || manager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0)
            throw AudioFailure(Fault.OUTPUT)
        val interrupted = AtomicBoolean()
        val ducked = AtomicBoolean()
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { change ->
                when {
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                        ducked.set(true)
                        onInterrupted()
                    }
                    change < 0 -> interrupted.set(true)
                    else -> ducked.set(false)
                }
            }.build()
        if (manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
            throw AudioFailure(Fault.FOCUS)
        val track = try {
            AudioTrack.Builder().setAudioAttributes(attributes)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(encoding)
                    .setChannelMask(channel).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(minimum, PCM_BYTES * prime)).build()
                .also {
                    if (it.state != AudioTrack.STATE_INITIALIZED || it.sampleRate != RATE ||
                        it.bufferSizeInFrames < SAMPLES * prime) {
                        it.release()
                        throw AudioFailure(Fault.OUTPUT)
                    }
                    // Start once primed even if the device minimum buffer is larger.
                    if (Build.VERSION.SDK_INT >= 31) it.setStartThresholdInFrames(SAMPLES * prime)
                }
        } catch (e: Exception) {
            manager.abandonAudioFocusRequest(focus)
            throw e
        }
        return object : Sink {
            private var route: Int? = null
            private var lastHead = 0
            private var volumeCheck = 0L
            private fun checkOutput(writing: Boolean = false) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now >= volumeCheck) {
                    if (manager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 ||
                        manager.isStreamMute(AudioManager.STREAM_MUSIC)) throw AudioFailure(Fault.OUTPUT)
                    volumeCheck = now + 250
                }
                if (interrupted.get()) throw AudioFailure(Fault.FOCUS)
                if (writing && track.underrunCount > 0) throw AudioFailure(Fault.UNDERRUN)
                val current = track.routedDevice?.id
                if (route != null && route != current) throw AudioFailure(Fault.ROUTE)
                if (route == null && current != null) onRoute(track.routedDevice?.type ?: 0)
                route = current
            }
            override fun play() {
                checkOutput()
                track.play()
            }
            override fun playedSamples(): Int {
                checkOutput()
                val head = track.playbackHeadPosition
                if (head != lastHead && !ducked.get()) onProgress()
                lastHead = head
                return head
            }
            override fun write(buffer: ShortArray, offset: Int, count: Int): Int {
                checkOutput(writing = true)
                return checked(track.write(buffer, offset, count, AudioTrack.WRITE_NON_BLOCKING))
            }
            override fun close() {
                try {
                    track.pause()
                    track.flush()
                } finally {
                    try { track.release() } finally { manager.abandonAudioFocusRequest(focus) }
                }
            }
        }
    }
}
