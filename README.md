# Local Baby Monitor

Milestone 2 includes a foreground-only audio test on one phone. Both roles use the same test. Monitoring is off. There is no pairing, network transport or alarm in this build. Do not rely on it for supervision.

## Build on this Bazzite machine

The rootless Podman container `babyphone-build` mounts the repository at `/work`. It holds JDK 17, the SDK at `/opt/android`, Gradle caches and the development signing key. Keep the container to reuse these. Run from this directory.

```sh
podman start babyphone-build
podman exec babyphone-build ./gradlew --offline assembleDebug testDebugUnitTest lintDebug
```

Offline builds need a populated cache. On another Linux machine install JDK 17, Android SDK Platform 37.0, Build Tools 36.0.0 and platform tools. Set ANDROID_HOME to the SDK directory and run `./gradlew assembleDebug testDebugUnitTest lintDebug` with internet access for the first build. The wrapper pins Gradle 9.6.0 with SHA-256 verification. Android Gradle Plugin 9.5.0 uses built-in Kotlin. Minimum Android version is 8.0 (API 26). Compile and target API are 37.

## USB setup

Use a data cable, unlock the phone, enable USB debugging in Developer options and authorize this computer on the phone. The working display allows normal setup. No screenless provisioning is needed. The local ADB binary runs on the host.

```sh
.tools/platform-tools/adb devices -l
.tools/platform-tools/adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
```

Replace SERIAL with the identifier of an authorized device marked `device`. Open Local Baby Monitor, try both roles, rotate the screen, and check that Back returns to role selection. No audio should start.

## Local audio test

1. Set a comfortable media volume and check where playback will go. Choose either role.
2. Tap **Start audio test**. If prompted, allow microphone access, then tap Start again.
3. Speak during the three-second microphone phase. Watch the RMS and peak values change. They measure digital levels relative to full scale, with a display floor of −96 dBFS.
4. The microphone stops before playback. Listen for clear speech without gaps or repeated syllables. Verify the microphone indicator clears. A completed test cannot establish audibility.
5. Repeat and tap **Stop test** during capture and playback. Check that leaving the app or locking the phone cancels the test. Try denying permission and muting media volume. Confirm the test reports a problem and can be restarted.

The test holds at most 150 encoded [audio frames](docs/PROTOCOL.md) in RAM and clears them on exit. No file or network output is used. Capture uses an eight-frame queue. Playback primes four frames and caps outstanding audio at ten frames. The test deliberately separates capture and playback to avoid feedback. Its delay does not measure live monitoring latency.

The test requires 16 kHz mono PCM16. Unsupported devices report failure. On a device or stream fault, restart manually to create fresh audio resources. Older Android versions below API 29 lack the recording silencing check. Automatic live session recovery, background operation and independent health alarms are pending.

## Pending validation

Physical installation, local capture and playback, screen-off monitoring, alarm delivery, recovery and an eight-hour test on the actual pair of phones remain pending. See [the specification](ANDROID_BABY_MONITOR_SPEC.md) for milestones and acceptance criteria.
