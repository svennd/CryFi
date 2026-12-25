package be.localbabymonitor

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import be.localbabymonitor.audio.Mode
import be.localbabymonitor.audio.Settings
import be.localbabymonitor.monitoring.*
import be.localbabymonitor.service.Snapshot
import be.localbabymonitor.security.Phone

enum class Sample { LIVE, OFF, CONNECTING, CLOSED, OPEN, LOST, MIC, OUTPUT, LOW, WAITING, CONNECTED, BABY_OFF, DEGRADED, SETTINGS, HOME, PAIRED, MULTIPLE, SEARCHING, SOUND_CHECK, PAIRING_DONE }

@Composable
fun SampleScreen(sample: Sample, night: Boolean) {
    val phase = when (sample) {
        Sample.OFF, Sample.BABY_OFF -> Phase.OFF
        Sample.WAITING -> Phase.WAITING
        Sample.CONNECTED, Sample.MULTIPLE -> Phase.CONNECTED
        Sample.SEARCHING -> Phase.STARTING
        Sample.CONNECTING -> Phase.BUFFERING
        Sample.DEGRADED -> Phase.HEARTBEAT
        Sample.LOST -> Phase.NETWORK
        Sample.MIC -> Phase.MIC
        Sample.OUTPUT -> Phase.OUTPUT
        else -> Phase.LIVE
    }
    val role = if (sample in listOf(Sample.WAITING,Sample.CONNECTED,Sample.MULTIPLE,Sample.BABY_OFF)) Role.BABY else Role.PARENT
    val snap = Snapshot(role = role.takeUnless { phase == Phase.OFF },phase = phase,
        parents = if (sample == Sample.MULTIPLE) 2 else 0,
        alarm = sample in listOf(Sample.LOST,Sample.MIC,Sample.OUTPUT),
        lastAudio = if (phase in listOf(Phase.LIVE,Phase.CONNECTED)) 9900 else 3000,
        rms = if (sample == Sample.CLOSED) -67.0 else -35.3,
        power = when (sample) {
            Sample.LOW -> Power(9,1,3)
            Sample.CONNECTING, Sample.SEARCHING -> Power()
            else -> Power(82,3,1)
        },
        lastPower = if (phase == Phase.LIVE) 9900 else 3000,
        route = android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,passing = sample == Sample.OPEN)
    val options = if (sample in listOf(Sample.OPEN,Sample.CLOSED)) Settings(mode = Mode.VOX) else Settings()
    MonitorTheme(night) {
        val palette = MaterialTheme.colorScheme
        val tones = LocalSignals.current
        for (text in listOf(palette.onSurface,palette.onSurfaceVariant,palette.primary,tones.good,tones.warning,palette.error)) {
            val a = text.luminance() + .05f
            val b = palette.surface.luminance() + .05f
            check(maxOf(a,b)/minOf(a,b) >= 4.5f)
        }
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val child = sample == Sample.SETTINGS || sample == Sample.PAIRED
                AppHeader(when (sample) {
                    Sample.SETTINGS -> R.string.prefs
                    Sample.PAIRED -> R.string.pairing
                    else -> R.string.monitor_title
                },
                    if (child) ({}) else null, if (child || sample == Sample.HOME) null else ({}))
                when (sample) {
                    Sample.PAIRED -> {
                        PairedPhones(listOf(Phone("Y7jz4nHu","Kitchen"),Phone("yU84q21b","Alex")),
                            setOf("Y7jz4nHu"),true,true,false,{ _,_ -> },{})
                        Action(R.string.add_parent) {}
                    }
                    Sample.HOME -> Home(emptySet()) {}
                    Sample.SETTINGS -> SettingsPage(role, Appearance.SYSTEM) {}
                    Sample.PAIRING_DONE -> PairingDone(Role.BABY,true) {}
                    else -> Everyday(snap,role,options,10000,Power(62,3,1),true,{},{},
                        if (sample == Sample.SOUND_CHECK) ({ SoundCheck({},{}) { Secondary(R.string.test_alarm) {} } }) else null) {
                        VolumeNote(Loudness.FINE)
                    }
                }
            }
        }
    }
}

@Preview(widthDp = 360)
@Preview(widthDp = 320, fontScale = 2f)
annotation class PhonePreview

@PhonePreview @Composable private fun LivePreview() = SampleScreen(Sample.LIVE,false)
@PhonePreview @Composable private fun OffPreview() = SampleScreen(Sample.OFF,true)
@PhonePreview @Composable private fun ConnectingPreview() = SampleScreen(Sample.CONNECTING,false)
@PhonePreview @Composable private fun ClosedPreview() = SampleScreen(Sample.CLOSED,true)
@PhonePreview @Composable private fun OpenPreview() = SampleScreen(Sample.OPEN,false)
@PhonePreview @Composable private fun LostPreview() = SampleScreen(Sample.LOST,true)
@PhonePreview @Composable private fun MicPreview() = SampleScreen(Sample.MIC,false)
@PhonePreview @Composable private fun OutputPreview() = SampleScreen(Sample.OUTPUT,true)
@PhonePreview @Composable private fun LowPreview() = SampleScreen(Sample.LOW,false)
@PhonePreview @Composable private fun WaitingPreview() = SampleScreen(Sample.WAITING,true)
@PhonePreview @Composable private fun ConnectedPreview() = SampleScreen(Sample.CONNECTED,false)
@PhonePreview @Composable private fun BabyOffPreview() = SampleScreen(Sample.BABY_OFF,true)
@PhonePreview @Composable private fun DegradedPreview() = SampleScreen(Sample.DEGRADED,false)
@PhonePreview @Composable private fun SettingsPreview() = SampleScreen(Sample.SETTINGS,true)
@PhonePreview @Composable private fun HomePreview() = SampleScreen(Sample.HOME,false)
@PhonePreview @Composable private fun PairedPreview() = SampleScreen(Sample.PAIRED,false)
@PhonePreview @Composable private fun MultiplePreview() = SampleScreen(Sample.MULTIPLE,true)
@PhonePreview @Composable private fun SearchingPreview() = SampleScreen(Sample.SEARCHING,false)
@PhonePreview @Composable private fun SoundCheckPreview() = SampleScreen(Sample.SOUND_CHECK,false)
@PhonePreview @Composable private fun PairingDonePreview() = SampleScreen(Sample.PAIRING_DONE,true)
