package be.localbabymonitor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import be.localbabymonitor.audio.*
import kotlinx.coroutines.*

@Composable
fun LocalAudioPanel(role: Role, reset: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var state by remember { mutableStateOf(TestState()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        state = TestState(if (it) Phase.IDLE else Phase.DENIED)
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) job?.cancel()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            job?.cancel()
        }
    }
    Text(stringResource(if (role == Role.BABY) R.string.baby else R.string.parent),
        style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.instructions))
    val message = when (state.phase) {
        Phase.IDLE -> R.string.ready
        Phase.DENIED -> R.string.denied
        Phase.CAPTURE -> R.string.capturing
        Phase.REPLAY -> R.string.playing
        Phase.DONE -> R.string.finished
        Phase.FAILED -> when (state.fault) {
            Fault.INPUT, Fault.SILENCED -> R.string.mic_error
            Fault.FOCUS -> R.string.focus_error
            Fault.ROUTE -> R.string.route_error
            Fault.OVERRUN, Fault.UNDERRUN, Fault.STALLED -> R.string.stall_error
            Fault.DEAD -> R.string.device_error
            else -> R.string.output_error
        }
    }
    Text(stringResource(message), style = MaterialTheme.typography.titleMedium)
    state.levels?.let { Text(stringResource(R.string.levels, it.rms, it.peak)) }
    if (state.dropped > 0) Text(stringResource(R.string.dropped, state.dropped))
    if (job != null) {
        Button(onClick = { job?.cancel() }) { Text(stringResource(R.string.stop_test)) }
    } else {
        Button(onClick = {
            val mic = Manifest.permission.RECORD_AUDIO
            if (context.checkSelfPermission(mic) != PackageManager.PERMISSION_GRANTED) {
                permission.launch(mic)
            } else if (job == null && lifecycle.currentState == Lifecycle.State.RESUMED) {
                val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                job = scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        localTest(AndroidAudio(manager)) { state = it }
                    } finally {
                        if (!isActive) state = TestState()
                        job = null
                    }
                }
                job?.start()
            }
        }) { Text(stringResource(R.string.start_test)) }
        OutlinedButton(onClick = reset) { Text(stringResource(R.string.change)) }
    }
}
