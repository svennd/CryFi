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

enum class Sample { HOME, SETUP, WAITING, LIVE, DEGRADED, LOST, MIC, OUTPUT, LOW, GATED, CALIBRATION, SETTINGS }

@Composable
fun SampleScreen(sample: Sample, night: Boolean) {
    val phase = when (sample) {
        Sample.SETUP -> Phase.OFF
        Sample.WAITING -> Phase.WAITING
        Sample.DEGRADED -> Phase.HEARTBEAT
        Sample.LOST -> Phase.NETWORK
        Sample.MIC -> Phase.MIC
        Sample.OUTPUT -> Phase.OUTPUT
        else -> Phase.LIVE
    }
    val role = if (sample == Sample.WAITING || sample == Sample.MIC) Role.BABY else Role.PARENT
    val snap = Snapshot(role = role,phase = phase,alarm = sample in listOf(Sample.LOST,Sample.OUTPUT),
        lastAudio = if (phase == Phase.LIVE) 9900 else 3000, rms = -49.3,
        power = if (sample == Sample.LOW) Power(9,1,3) else Power(82,3,1),
        lastPower = if (phase == Phase.LIVE) 9900 else 3000,route = android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        calibration = if (sample == Sample.CALIBRATION) 540 else 0, passing = false)
    val options = if (sample == Sample.GATED) Settings(mode = Mode.ADAPTIVE,baseline = -53) else Settings()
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
                val title = when (sample) {
                    Sample.HOME -> R.string.app_name
                    Sample.SETTINGS -> R.string.prefs
                    Sample.CALIBRATION -> R.string.options
                    else -> role.label()
                }
                val child = sample in listOf(Sample.SETTINGS,Sample.CALIBRATION)
                AppHeader(title, if (child) ({}) else null, if (child) null else ({}))
                when (sample) {
                    Sample.HOME -> Home(setOf(Role.PARENT)) {}
                    Sample.SETTINGS -> SettingsPage(role, Appearance.SYSTEM) {}
                    Sample.SETUP -> {
                        MonitorStatusBanner(snap, false)
                        Panel {
                            PermissionCheckRow(R.string.wifi,true)
                            PermissionCheckRow(R.string.access,false)
                            Action(R.string.permissions) {}
                        }
                    }
                    Sample.CALIBRATION -> {
                        MonitorStatusBanner(snap)
                        Panel { ModeSummary(options,snap); AudioLevelMeter(snap.rms,options) }
                        CalibrationPanel(snap,{},{},{})
                        StopButton {}
                    }
                    else -> {
                        MonitorBody(snap,options,10000,Power(62,3,1),{}) {
                            Detail(R.string.volume,androidx.compose.ui.res.stringResource(R.string.volume_level,10,25))
                            Slider(0.4f,{})
                            Note(androidx.compose.ui.res.stringResource(R.string.volume_help))
                            Secondary(R.string.test_alarm) {}
                        }
                        StopButton {}
                    }
                }
            }
        }
    }
}

@Preview(widthDp = 360, heightDp = 820)
@Preview(widthDp = 320, heightDp = 1600, fontScale = 2f)
annotation class PhonePreview

@PhonePreview @Composable private fun HomePreview() = SampleScreen(Sample.HOME,false)
@PhonePreview @Composable private fun SetupPreview() = SampleScreen(Sample.SETUP,true)
@PhonePreview @Composable private fun WaitingPreview() = SampleScreen(Sample.WAITING,false)
@PhonePreview @Composable private fun LightPreview() = SampleScreen(Sample.LIVE,false)
@PhonePreview @Composable private fun NightPreview() = SampleScreen(Sample.LIVE,true)
@PhonePreview @Composable private fun DegradedPreview() = SampleScreen(Sample.DEGRADED,true)
@PhonePreview @Composable private fun DisconnectedPreview() = SampleScreen(Sample.LOST,false)
@PhonePreview @Composable private fun MicrophonePreview() = SampleScreen(Sample.MIC,true)
@PhonePreview @Composable private fun PlaybackPreview() = SampleScreen(Sample.OUTPUT,false)
@PhonePreview @Composable private fun BatteryPreview() = SampleScreen(Sample.LOW,true)
@PhonePreview @Composable private fun GatePreview() = SampleScreen(Sample.GATED,true)
@PhonePreview @Composable private fun CalibrationPreview() = SampleScreen(Sample.CALIBRATION,false)
