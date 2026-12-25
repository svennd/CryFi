# Local Baby Monitor

Milestone 1 is a setup preview. You can choose Baby device or Parent device and change roles. The selection survives rotation. Monitoring is off. There is no microphone capture, pairing, network transport or alarm in this build. Do not rely on it for supervision.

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

## Pending validation

Physical installation, screen-off audio, alarms during connection loss, recovery and an eight-hour test on the actual pair of phones remain pending. See [the specification](ANDROID_BABY_MONITOR_SPEC.md) for milestones and acceptance criteria.
