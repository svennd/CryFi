package be.localbabymonitor

import android.content.*
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.*

@Suppress("DEPRECATION")
fun Context.onWifi(): Boolean {
    val cm = getSystemService(ConnectivityManager::class.java)
    return cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
}

/** Poll while visible. Changes made in quick settings do not pause the app. */
@Composable
private fun <T> watch(read: () -> T): T {
    var value by remember { mutableStateOf(read()) }
    LaunchedEffect(Unit) { while (isActive) { delay(1000); value = read() } }
    return value
}

@Composable
fun WifiWarning() {
    val context = LocalContext.current
    if (watch(context::onWifi)) return
    Panel {
        Text(stringResource(R.string.no_wifi),color = Tone.CAUTION.color())
        Secondary(R.string.system_wifi) {
            runCatching { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
        }
    }
}

enum class Loudness { MUTED, LOW, FINE }
fun loudness(level: Int, max: Int) = when {
    level <= 0 -> Loudness.MUTED
    level * 5 <= max -> Loudness.LOW
    else -> Loudness.FINE
}

@Composable
fun VolumeNote(volume: Loudness) {
    if (volume != Loudness.FINE) Text(stringResource(if (volume == Loudness.MUTED) R.string.no_volume else R.string.low_volume),
        color = (if (volume == Loudness.MUTED) Tone.CRITICAL else Tone.CAUTION).color())
}

@Composable
fun VolumeWarning() {
    val context = LocalContext.current
    val manager = remember { context.getSystemService(AudioManager::class.java) }
    val stream = AudioManager.STREAM_MUSIC
    VolumeNote(watch {
        if (manager.isStreamMute(stream)) Loudness.MUTED
        else loudness(manager.getStreamVolume(stream),manager.getStreamMaxVolume(stream))
    })
}

/** Shown during the first live session after pairing: hear the baby phone, then hear the alarm. */
@Composable
fun SoundCheck(later: () -> Unit, done: () -> Unit, alarm: @Composable (played: () -> Unit) -> Unit) {
    var heard by rememberSaveable { mutableStateOf(false) }
    var trouble by rememberSaveable(heard) { mutableStateOf(false) }
    var played by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    Panel {
        Title(if (heard) R.string.check_alarm else R.string.check_sound)
        Text(stringResource(if (heard) R.string.check_alarm_help else R.string.check_sound_help))
        if (heard) alarm { played = true }
        if (trouble) {
            Text(stringResource(if (heard) R.string.check_alarm_trouble else R.string.check_sound_trouble),
                color = Tone.CAUTION.color())
            if (heard) Secondary(R.string.system_audio) {
                runCatching { context.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS)) }
            }
        }
        // The answer only counts once the alarm has actually been played.
        val answer = !heard || played
        if (answer) Action(R.string.heard) { if (heard) done() else heard = true }
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
            if (answer) TextButton(onClick = { trouble = true }) { Text(stringResource(R.string.not_heard)) }
            TextButton(onClick = later) { Text(stringResource(R.string.later)) }
        }
    }
}
