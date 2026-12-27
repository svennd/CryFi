# CryFi setup and troubleshooting

[Back to CryFi](../README.md) · [Pair and listen](#pair-and-listen) · [Local audio test](#local-audio-test)

## Build with the existing Bazzite container

The rootless Podman container `babyphone-build` mounts the repository at `/work`. It holds JDK 17, the SDK at `/opt/android`, Gradle caches and the development signing key. Keep the container to reuse these. Run from this directory.

```sh
podman start babyphone-build
podman exec babyphone-build ./gradlew --offline assembleDebug assembleProvisioning assembleRelease testDebugUnitTest lintDebug lintProvisioning
python3 tools/check-apks.py
```

Offline builds need a populated cache. On another Linux machine install JDK 17, Android SDK Platform 37.0, Build Tools 36.0.0 and platform tools. Set ANDROID_HOME to the SDK directory and run `./gradlew assembleDebug testDebugUnitTest lintDebug` with internet access for the first build. The wrapper pins Gradle 9.6.0 with SHA-256 verification. Android Gradle Plugin 9.5.0 uses built-in Kotlin. Minimum Android version is 8.0 (API 26). Compile and target API are 37.

## Install a debug build over USB

Use a data cable, unlock the phone, enable USB debugging in Developer options and authorize this computer on the phone. The working display allows normal setup. No screenless provisioning is needed. The local ADB binary runs on the host.

```sh
.tools/platform-tools/adb devices -l
.tools/platform-tools/adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
```

Replace SERIAL with the identifier of an authorized device marked `device`. Choose a role once. Relaunching opens that phone’s screen. Pairing and starting remain separate. Use **Settings → Device → Change phone role** to stop and switch. Each role retains its own pairing.

## Pair and listen

1. Install the same version of CryFi on both phones. Permissions are requested when you show or scan the pairing code: notifications and, if requested, local network access on both phones, the microphone on the baby phone and the camera on the parent. Use a trusted Wi-Fi network without client isolation. An internet uplink is unnecessary.
2. On the baby phone tap **Show pairing code**. Keep the private, single-use QR code visible. Its border empties over five minutes, turning yellow at half time and red in the last minute.
3. On an unpaired parent phone tap **Scan QR code**, grant camera access when asked and center the entire baby code in the frame. Pairing starts automatically. The scanner closes on success, cancellation, leaving the app or a 60-second timeout. A parent phone needs a working rear camera to pair. Already paired devices skip scanning. If the acknowledgement was lost, retry authentication with Start. If that fails, remove the pairing on both phones and repeat. Changing addresses does not change the pinned identity.
4. Both phones confirm the pairing and offer **Start monitoring**. The order does not matter. The first time, the parent asks whether you hear the baby phone, then plays the alarm. **Later** repeats these questions the next time you open the app. Verify live sound, current battery status, output route and **Test alarm**. If discovery fails, stop the parent and open **Settings → Advanced → Manual connection** and enter the IP and port from **Settings → Checks and tests → Diagnostics** on the baby phone, separated by a vertical bar. Clear this override to return to discovery. The port is normally 28765. Diagnostics shows a different one if another app already uses it.
5. The baby waits for an authenticated parent before opening the microphone. Both services have a notification with Stop. Stop the parent first to avoid a loss alarm. After force-stop or reboot, reopen the app and start explicitly.
6. Verify Wi-Fi interruption and recovery with both screens locked. Check DND, notification channel sounds, Bluetooth, media and alarm volume and manufacturer battery restrictions. Acknowledgement pauses failure alerts for 10 minutes. A missing or stalled stream shows on screen within a few seconds and alarms after the delay under **Alert sounds**, three minutes by default.

### Several parent phones

One baby phone accepts up to four paired parents, and all of them can listen at once. On the baby phone open **Settings → Device → Paired phones** and tap **Add parent phone**. Each parent needs a fresh code. The list shows each phone and whether it is connected. Use **Rename** to tell them apart. If there are several phones and some have no name, those show an ID. Match it with the ID on the parent's own **Paired phones** screen.

**Remove** on the baby phone revokes that parent immediately, even during monitoring. If it was listening, it may sound a loss alarm. Other parents stay connected. Removing the pairing on a parent only makes that phone forget the baby, so remove it on the baby phone too. The parent must stop monitoring first.

### Two Wi-Fi networks

Both arrangements of two routers in a row work without settings, once the phones are paired:

- **Baby phone on the outer router:** the parent connects to it, using the last address that worked or a search of the outer network.
- **Baby phone behind the second router:** the parent cannot reach it, so the baby phone looks for the parent on the outer network and connects from its side. This normally takes up to about 20 seconds, or a minute if the parent has been away for more than ten minutes.

Pair the phones while both are on the same Wi-Fi. The search covers only a `192.168.x.x` network directly above the phone's own, and only while a paired phone is missing. It cannot help if a router isolates its Wi-Fi clients, blocks ping replies, or if both phones are behind different second routers. Switching the second router to access point mode avoids all of this.

### Before the first connection

After Start, the parent shows **Not listening yet** in amber, without connection warnings, until it first authenticates. It keeps waiting silently if the baby phone is off, unreachable or no longer accepts this pairing. Always wait for the green **Monitoring** button before relying on it. **Listening started** plays once at that moment. Change or disable it under **Alert sounds**. After the first connection, the loss alarm remains active through reconnects until you stop monitoring.

### Setup and appearance

Open the gear icon and choose **Appearance** for Follow system, Light or Night. Use **Checks and tests → Setup checks** to review Wi-Fi, permissions, notifications and the listening tests. While the app is open, the volume buttons control the baby sound. The parent phone warns when it is muted or at 20% or less. **Checks and tests → Diagnostics** shows recent audio and heartbeat ages, playback progress, output route and buffer information while listening. Tap the power symbol to start. Tap again and confirm to stop. A hollow button means nobody is listening. It turns solid green once live sound plays.

See the [design guide and example screens](DESIGN_SYSTEM.md).

### Listening options

**Continuous** plays all room audio and is the default. **Sound activated** mutes quiet room audio at the parent phone. Very quiet sounds can be missed. Tap **Continuous** at any time to discard delayed playback and hear current audio. Both modes keep the microphone stream and watchdogs running during monitoring.

In **Settings → Listening**, move sensitivity towards Quiet sounds and try speaking softly near the baby phone. Calibrate for 20 seconds to enable automatic background adjustment. The approved room level stays fixed until recalibration. The default VOX buffer adds one second of delay. **Advanced → Audio** contains timing and threshold controls. See [audio processing](AUDIO.md).

### Alert sounds

On the parent phone open **Settings → Alerts → Alert sounds**. Tap an event to open its Android notification settings. Choose a sound and vibration there, then return and tap **Preview**. Preview sends a test notification even if the optional event switch is off. Android notification settings, volume, routing and Do Not Disturb still apply. **Stop preview** cancels only the test. The general **Test alarm** button uses the connection-loss sound.

Connection loss (including stalled audio and missing heartbeats), microphone failure and playback failure each have a separate channel. These alarms start after the **Alarm after** delay (1 to 15 minutes, 3 by default) and repeat every minute while unresolved unless temporarily silenced. Critical battery has its own one-time warning when either phone falls below 10%. A red warning identifies disabled or silent critical channels. Check audibility with the phone locked.

Low battery, charger removal, drain while plugged in, sound activity, recovery and listening started each have an independent switch. Recovery is off by default and plays once after an alarm clears and live audio is stable. A new session starts quietly.

On upgrade, connection loss keeps the original failure channel and low battery keeps the original events channel. New channels inherit the corresponding alarm or event settings, including silent choices. Fresh installs use Android’s default alarm for critical alerts and notification sound for other events. Select distinct tones for the events you want to tell apart.

See [protocol](PROTOCOL.md), [security](SECURITY.md), [USB provisioning](PROVISIONING.md) and [validation](TEST_PLAN.md).

## Local audio test

1. Set a comfortable media volume and check where playback will go. Choose either role.
2. Choose **Settings → Checks and tests → Local audio test** and tap **Start audio test**. If prompted, allow microphone access, then tap Start again.
3. Speak during the three-second microphone phase. Watch the RMS and peak values change. They measure digital levels relative to full scale, with a display floor of −96 dBFS.
4. The microphone stops before playback. Listen for clear speech without gaps or repeated syllables. Verify the microphone indicator clears. A completed test cannot establish audibility.
5. Repeat and tap **Stop test** during capture and playback. Check that leaving the app or locking the phone cancels the test. Try denying permission and muting media volume. Confirm the test reports a problem and can be restarted.

The test holds at most 150 encoded [audio frames](PROTOCOL.md) in RAM and clears them on exit. No file or network output is used. Capture uses a 50-frame queue. Local replay primes four frames and caps outstanding audio at ten. Live listening primes 15 frames and caps it at 18. The test deliberately separates capture and playback to avoid feedback. Its delay does not measure live monitoring latency.

The test requires 16 kHz mono PCM16. Unsupported devices report failure. On a device or stream fault, restart manually to create fresh audio resources. Older Android versions below API 29 lack the recording silencing check. Live sessions attempt to reconnect while both services remain running.

## Pending validation

The Xiaomi Mi A2 Lite and Pixel 10a passed a short live audio and screen-off check. The user heard the loss alarm after a deliberate service stop. Causes of dropouts have since been fixed in code, but the fixes have not yet run on phones. Actual Wi-Fi outages, locked-screen alarm delivery and eight-hour endurance remain unverified. See [the test report](TEST_PLAN.md).
