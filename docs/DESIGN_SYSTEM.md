# Local Baby Monitor interface

[Role selection](previews/layout-HOME-360-light.png) · [Live audio](previews/layout-LIVE-360-light.png) · [Night gate](previews/layout-GATED-360-night.png) · [Connection lost at large text](previews/layout-LOST-320-night.png)

These are full-content Compose renders with synthetic values. The actual app scrolls its content and keeps Stop at the bottom of the window.

## Navigation

Choose a phone role from Home. Stored credentials determine which role gets a continue shortcut. Pairing and starting are separate actions. The app bar opens Settings. The parent can open listening options, alerts and power, pairing, appearance, setup checks and diagnostics. The baby phone omits parent audio processing controls. Pairing changes require stopped services. The in-app Stop button asks for confirmation. The notification Stop action remains immediate.

Device checks use current operating system data. Open Setup checks again or choose Check again after changing system settings. Human checks record what the operator heard and verified during role selection. No aggregate badge claims that supervision is safe.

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

Review 360 dp at normal text and 320 dp at 200% in both themes. Recheck TalkBack navigation, focus order, system bars, keyboard handling, long translations and low-brightness readability interactively. The preview runner cannot verify those behaviors.
