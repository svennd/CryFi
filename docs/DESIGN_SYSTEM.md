# Local Baby Monitor interface

[Role selection](previews/layout-HOME-360-light.png) · [Live audio](previews/layout-LIVE-360-light.png) · [Night VOX](previews/layout-CLOSED-360-night.png) · [Connection lost at large text](previews/layout-LOST-320-night.png) · [All everyday states](previews/states.png)

These are full-content Compose renders with synthetic values. The same components display real service state in the app.

## Navigation

Choose a phone role at first setup. Upgrades can infer a single existing pairing. The saved role takes priority on subsequent launches. No microphone or listening session starts automatically. Change roles under Device with confirmation. The current service must stop before switching and the two sets of credentials stay separate.

The main screen has a power button, current status, raw activity and power information. The parent also has a two-choice selector and speaker volume. At larger font sizes the choices stack and the page scrolls. A critical fault replaces normal controls with its cause, temporary alarm silence when applicable, last known battery and confirmed Stop. Both the power button and notification Stop require confirmation.

| Settings group | Controls |
| --- | --- |
| Listening | Mode, sensitivity, delay explanation and explicit room calibration |
| Alerts | Test alarm, per-event sound and vibration, previews, temporary silence and optional event switches |
| Device | Role, room name, pairing, local audio test, setup checks and USB help |
| Appearance | System, Light and Night |
| Advanced | Audio tuning and diagnostics, including reconnects, battery source, raw levels, capture, network timing and playback |

The baby phone omits parent listening and alert settings. Paired phones lists each parent with its name, pairing ID and connection state. Parents can be added, renamed and removed on the baby phone while it is monitoring. Removing the pairing on a parent and the local test require a stopped service. Review Setup checks after changing the network, permissions or audio settings. Human checks record what the operator actually heard.

## Typography and layout

Use the system sans serif and scalable sp. Status headings use 28, screen headings 24, section labels 18, actions and body 16, supporting information 14. Use a single centered column up to 560 dp with 16 dp side padding, 12 dp gaps and 16 dp card padding. Cards have 16 dp corners and controls 12 dp corners. Use at least 48 dp for touch targets and 52 dp for primary actions. Stack battery details vertically at large font scales.

## Color and feedback

System follows the phone. Light and Night are per-device DataStore preferences. Status words and icons accompany every signal color.

| Purpose | Light | Night |
| --- | --- | --- |
| Background | #F6F8FB | #101722 |
| Surface | #FFFFFF | #182333 |
| Elevated | #E9EEF4 | #223044 |
| Body | #172435 | #F1F4F8 |
| Supporting | #48586A | #BDCBD8 |
| Primary | #315D91 | #9BC9FA |
| On primary | #FFFFFF | #101722 |
| Healthy | #17643A | #8CD8AD |
| Caution | #875500 | #FFD18B |
| Critical | #B4232D | #FF9B9D |
| Outline | #66788D | #778AA1 |

The status banner and service notification use the same presentation function. Acknowledgement preserves the visible fault and shows the remaining time. The recovery banner stays critical until the service clears the alarm. Major changes use an accessibility live region. The raw dBFS meter does not announce every frame. Numeric options expose their label, current value and slider range. Test actual audibility and system notification settings separately.

## Preview checks

Build the debug and test APKs with the commands below. Use an idle test device. Instrumentation takes over the app process. The runner creates preview-only Compose views with synthetic readings, checks text colors against the card surface and draws those views into private cache files. It does not open the microphone or camera, acquire a Wi-Fi session or capture the device display.

```sh
podman exec babyphone-build ./gradlew --offline assembleDebug assembleDebugAndroidTest
.tools/platform-tools/adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
.tools/platform-tools/adb -s SERIAL install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
.tools/platform-tools/adb -s SERIAL shell am instrument -w be.localbabymonitor.test/be.localbabymonitor.LayoutChecks
```

Review 320 and 360 dp at both normal and 200% text in both themes. The runner also reopens a temporary DataStore to verify role, mode, sensitivity and legacy migration. Recheck TalkBack navigation, focus order, system bars, keyboard handling, long translations and low-brightness readability interactively. The preview runner cannot verify those behaviors.
