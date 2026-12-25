# Local Baby Monitor

Development build through milestone 8. The app supports one baby phone and one parent on the same Wi-Fi subnet. No account or internet service is needed. **A short two-phone test showed intermittent dropouts. Do not rely on this build for supervision.** A suspended or stopped parent cannot deliver alarms.

## Build on this Bazzite machine

The rootless Podman container `babyphone-build` mounts the repository at `/work`. It holds JDK 17, the SDK at `/opt/android`, Gradle caches and the development signing key. Keep the container to reuse these. Run from this directory.

```sh
podman start babyphone-build
podman exec babyphone-build ./gradlew --offline assembleDebug assembleProvisioning assembleRelease testDebugUnitTest lintDebug lintProvisioning
python3 tools/check-apks.py
```

Offline builds need a populated cache. On another Linux machine install JDK 17, Android SDK Platform 37.0, Build Tools 36.0.0 and platform tools. Set ANDROID_HOME to the SDK directory and run `./gradlew assembleDebug testDebugUnitTest lintDebug` with internet access for the first build. The wrapper pins Gradle 9.6.0 with SHA-256 verification. Android Gradle Plugin 9.5.0 uses built-in Kotlin. Minimum Android version is 8.0 (API 26). Compile and target API are 37.

## USB setup

Use a data cable, unlock the phone, enable USB debugging in Developer options and authorize this computer on the phone. The working display allows normal setup. No screenless provisioning is needed. The local ADB binary runs on the host.

```sh
.tools/platform-tools/adb devices -l
.tools/platform-tools/adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
```

Replace SERIAL with the identifier of an authorized device marked `device`. Open Local Baby Monitor, try both roles, rotate the screen, and check that Back returns to role selection. No audio should start.

## Pair and listen

1. Install the same normal debug APK on both phones. Allow notifications and, if requested, local network access. Allow microphone access on the baby phone. Use a trusted Wi-Fi network without client isolation. An internet uplink is unnecessary.
2. On Baby device tap **Open pairing for five minutes**. Keep the private, single-use QR code visible.
3. On an unpaired Parent device tap **Scan QR code**, grant camera access when asked and center the entire baby code in the frame. Pairing starts automatically. The scanner closes on success, cancellation, leaving the app or a 60-second timeout. If the camera is unavailable, enter the full private string and tap **Pair with baby**. Avoid cloud clipboards and messaging services. Already paired devices skip scanning. If the acknowledgement was lost, retry authentication with Start. If that fails, remove the pairing on both devices and repeat. Changing addresses does not change the pinned identity.
4. Start monitoring on the baby phone, then on the parent. Verify live sound, current battery status, output route and **Test alarm**. If discovery fails, stop the parent and open **Manual connection** and enter the current IP and port displayed by the running baby service, separated by a vertical bar. Clear this override to return to discovery. The port can change after restarting the baby service.
5. The baby waits for an authenticated parent before opening the microphone. Both services have a notification with Stop. Stop the parent first to avoid a loss alarm. Stop both before removing credentials. After force-stop or reboot, reopen the app and start explicitly.
6. Verify Wi-Fi interruption and recovery with both screens locked. Check DND, notification channel sounds, Bluetooth, media and alarm volume and manufacturer battery restrictions. Acknowledgement pauses failure alerts for 30 seconds. A missing or stalled stream should warn within five seconds under normal scheduling. This target needs physical measurement.

### Setup and appearance

Open the gear icon and choose **Appearance** for Follow system, Light or Night. Use **Setup checks** in the chosen role to review Wi-Fi, permissions, notifications and the listening tests. The media volume slider changes this phone’s system media volume. **Diagnostics** shows recent audio and heartbeat ages, playback progress, output route and buffer information while listening. The in-app Stop button stays below the scrolling content and asks for confirmation.

See the [design guide and example screens](docs/DESIGN_SYSTEM.md).

### Listening options

Continuous playback is the default. Fixed and calibrated adaptive gates reduce background sound and can suppress quiet sounds. Use **Listen unfiltered** to discard delayed audio and return to continuous playback. The optional pre-buffer adds 260–1000 ms in whole 20 ms frames. Without it, opening can miss the start of sounds. Gate opening, hold, attenuation and threshold are adjustable. Calibrate for 20 seconds in a representative quiet room and review the baseline. The accepted value stays fixed until recalibration. The app does not automatically learn ongoing sounds. Sound activity notifications operate on the unfiltered signal and have independent threshold, duration and cooldown settings.

See [protocol](docs/PROTOCOL.md), [security](docs/SECURITY.md), [USB provisioning](docs/PROVISIONING.md) and [validation](docs/TEST_PLAN.md).

## Local audio test

1. Set a comfortable media volume and check where playback will go. Choose either role.
2. Choose **Local audio test** and tap **Start audio test**. If prompted, allow microphone access, then tap Start again.
3. Speak during the three-second microphone phase. Watch the RMS and peak values change. They measure digital levels relative to full scale, with a display floor of −96 dBFS.
4. The microphone stops before playback. Listen for clear speech without gaps or repeated syllables. Verify the microphone indicator clears. A completed test cannot establish audibility.
5. Repeat and tap **Stop test** during capture and playback. Check that leaving the app or locking the phone cancels the test. Try denying permission and muting media volume. Confirm the test reports a problem and can be restarted.

The test holds at most 150 encoded [audio frames](docs/PROTOCOL.md) in RAM and clears them on exit. No file or network output is used. Capture uses an eight-frame queue. Local replay primes four frames and live listening primes six frames. Playback caps outstanding audio at ten frames. The test deliberately separates capture and playback to avoid feedback. Its delay does not measure live monitoring latency.

The test requires 16 kHz mono PCM16. Unsupported devices report failure. On a device or stream fault, restart manually to create fresh audio resources. Older Android versions below API 29 lack the recording silencing check. Live sessions attempt to reconnect while both services remain running.

## Pending validation

The Xiaomi Mi A2 Lite and Pixel 10a passed a short live audio and screen-off check. The user heard the loss alarm after a deliberate service stop. Initial dropouts and repeated reconnection attempts need investigation. Actual Wi-Fi outages, locked-screen alarm delivery and eight-hour endurance remain unverified. See [the test report](docs/TEST_PLAN.md).
