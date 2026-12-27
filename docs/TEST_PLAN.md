# Validation log and acceptance plan

## Dropouts and routed subnets

JVM tests cover a 280 ms stall within the playback buffer, a parent queue filling up, clock drift over ten hours, a returning parent replacing its old session, a baby that opens the connection, the limits of the network search, the alarm delay, private address rules, the port fallback and saving a new baby address. Nothing in this section has run on a phone yet. Install the build on both phones, then check:

1. Listen for an hour with both screens locked. Watch the reconnect count in Diagnostics and `adb logcat -s LocalMonitor` for the reason of any interruption.
2. Move the parent between both Wi-Fi networks while listening. Confirm that audio returns by itself, with the baby phone on the inner and then on the outer network.
3. Turn off the baby phone's Wi-Fi. Confirm that the loss alarm sounds after the chosen delay with the parent locked.
4. Compare overnight battery use on the unplugged parent. Monitoring now keeps the processor awake.

## Simplified status, alarms and pairing

JVM tests cover the status shown before live sound, the shared alarm wording, the pairing border colors and the one-time listening-started sound. Every screen was rendered off-screen with simulated readings, see [the screen review](screens/README.md). On real phones, still check that the QR code scans with its colored border, that both phones confirm the pairing and start from there, that the volume buttons change the baby sound, that the first session asks about the sound and the alarm, that **Listening started** plays once per session, and that a locked parent shows **Check on your baby** in the alarm notification.

## Multiple parents, removal and quiet startup

All 58 JVM tests passed. They cover quiet startup, an armed loss alarm across reconnects, migration of a single-parent record, renaming, the four-parent limit, duplicate sessions, a slow listener, capture failure and two simultaneous parents over loopback TLS with one removed mid-stream. Offline debug, instrumentation, provisioning and release builds, APK isolation checks and lint passed.

Nothing in this section has run on a phone yet. The new preview states have not been rendered. Check these with the baby phone and two parents:

1. Upgrade an already paired baby phone and confirm that its existing parent still connects.
2. Start a parent with the baby phone off. Confirm it waits without alarms, then connects when the baby starts.
3. Add a second parent while the first is listening. Confirm that both hear audio, and that turning off Wi-Fi on one leaves the other uninterrupted.
4. Remove one parent while both listen. Confirm that it disconnects, cannot reconnect and that the other continues.
5. After connecting, stop the baby phone and confirm that both parents still alarm.

## Per-event alert sounds

All 52 JVM tests passed. Channel routing, recovery, independent switches and stable channel IDs are covered. Offline debug, instrumentation, provisioning and release builds passed, as did APK isolation checks. Lint reported zero errors. On the idle Pixel 10a, the silent instrumentation run verified registration and names of all nine alert channels, repeated initialization without resetting sound or vibration, notification category and channel selection, preference persistence and 120 layout renders. The temporary test package was removed.

For audible verification, select different tones and vibration settings for two events. Preview each, stop the test, relaunch and check that both choices persist. Disable one optional event and trigger it, then check that critical events are unaffected. Silence a critical channel in Android and verify the parent screen warns. Restore it and check the warning clears. Repeat the locked-phone tests with the selected sounds, including 30-second silence, re-alert, a change of fault during reconnect and a single optional recovery chime. Confirm battery thresholds on both phones. The earlier audio results below predate these separate channels.

## Simplified interface and VOX

Offline debug, instrumentation, provisioning and unsigned release builds succeeded. All 49 JVM tests passed, including sensitivity, legacy migration, role selection, muted output, soft synthetic tones, transient peaks, hold, pre-buffer, immediate bypass and independent watchdogs. APK handler isolation checks passed. Lint reported zero errors, ten debug warnings and three provisioning warnings, including skipped AndroidX lifecycle checks.

Only the idle Pixel 10a was upgraded. The Xiaomi continued running its previous build. The Pixel reopened an isolated DataStore to verify role and listening preferences and migrated sample legacy JSON. It rendered 120 synthetic Compose layouts across 15 states, Light and Night, 320 and 360 dp, normal and double text. The 360 dp normal live screen measures 585 dp excluding system bars. The selector stacks at large font sizes after review found a mid-word break.

### Locked Pixel alarm checks

These tests use the production watchdog loop, Android alarm channel and VOX detector with synthetic below-threshold frames and simulated progress. They exercise notification audio independently of any live microphone, Wi-Fi session or real AudioTrack failure. The first run detected missing heartbeats, audio and playback in 4.89, 4.92 and 4.89 seconds. The listener heard none of the alerts cancelled after 2.5 seconds. The Pixel had alarm volume 2 of 7, speaker routing and Do Not Disturb off.

The longer run allowed 11 seconds per alarm, including the repeat interval. Android showed alarm audio playback for all three cases. The listener confirmed hearing the heartbeat alarm. The phone unlocked between tests, so the remaining two were run separately after locking again. Missing audio triggered after 4.84 seconds and stalled playback after 4.82 seconds. These timings measure watchdog detection. Time to audible sound remains unmeasured.

To reproduce, install the debug and test packages per the [design guide](DESIGN_SYSTEM.md). Use a spare locked phone, enable notifications and warn listeners. This takes over the app process and deliberately sounds alarms.

```sh
.tools/platform-tools/adb -s SERIAL shell am instrument -w -e check locked-alarms be.localbabymonitor.test/be.localbabymonitor.LayoutChecks
```

Outstanding checks include real speech and brief noises with both phones running this version, actual Wi-Fi and audio faults, audible onset timing, temporary silence and repeat through recovery, and the full endurance plan below. A synthetic pass does not establish monitoring reliability.

## Earlier milestone 8 results on Bazzite

The offline debug, provisioning and unsigned release builds succeeded. 43 JVM tests passed with no skips. These include binary frame boundaries, short reads, partial writes, cancellation, overrun and playback stalls, actual loopback TLS, invitation replay and expiry, credential rejection, USB syntax and freshness, health deadlines, power transitions, calibration rejection, activity cooldown, gate opening, pre-roll and bypass. The APK marker check confirms only the provisioning build includes the private USB request handler. The CLI syntax and invalid-argument path were checked.

Debug lint reported zero errors and 10 warnings. Provisioning lint reported zero errors and three warnings. Open issues include the custom certificate pinning trust manager review, obsolete AndroidX lifecycle lint checks, backup compatibility guidance and version notices.

## Milestone 8 interface validation

Both phones received the updated debug build in place. Both encrypted pairing files remained present. The temporary instrumentation APK was removed from the Pixel after testing.

The Pixel 10a rendered 48 synthetic Compose layouts covering Home, setup, waiting, live, degraded, disconnected, microphone and playback faults, low battery, gated listening, calibration and settings. Each was rendered in Light and Night at 360 dp with normal text and 320 dp with double text. Text-to-card contrast checks passed at 4.5 to 1 or higher for body, secondary, primary and status colors. Visual review found no overlapping or clipped controls in these samples. JVM tests also covered status priority, acknowledgement, waiting for frames and manual address validation. See [the design guide](DESIGN_SYSTEM.md) for reproduction steps.

Manual TalkBack, long translated text, low brightness, live theme changes, notification actions and a new end-to-end session on this build remain unverified. These tests are separate from the earlier audio smoke test below.

## Two-phone smoke test on 25 December 2026

The Mi A2 Lite (Android 10, API 29) served as baby and the Pixel 10a (Android 17, API 37) as parent. Both used ordinary debug APKs on the same Wi-Fi subnet with USB connected. The Xiaomi had previously passed local speech replay. Both confirmed pairing via the full text invitation. The user heard clear live speech on the Pixel speaker.

The first stream dropped out repeatedly. The updated Pixel build primes 120 ms of live audio, handles temporary ducking separately from sustained focus loss and can refill after an isolated underrun. The Xiaomi retained the earlier capture build. Pairing survived the Pixel update.

Stopping the baby service deliberately resulted in EOF at 07:22:46.478 on the Pixel. Android logged an alarm audio focus request at 07:22:50.822 (4.34 seconds later). The user confirmed hearing the alarm. This estimates alarm initiation, not measured acoustic latency. A separate host-side poll saw the warning 5.46 seconds after initiating the stop tap, including ADB overhead. The Pixel display was awake during the loss test.

After the baby service was restarted, automatic reconnect took multiple attempts. An illegal state and a playback route fault occurred before sustained playback resumed around 07:23:09. The Pixel continued to report Monitoring for a subsequent 65-second check with both displays off and no new session faults observed. Both apps were then force-stopped over USB and Xiaomi microphone shutdown was verified. No unattended reliability conclusion follows from this short check.

## Parent QR scanner

The JVM tests decode generated invitations from rotated, padded luminance data and an IPv6 example. They also cover blank frames, unrelated QR codes and malformed text. The updated debug APK installed on the paired Pixel with the encrypted pairing file still present and camera permission ungranted. The existing pairing was preserved.

On an unpaired parent, check camera denial and the explanation shown, a successful rear-camera scan, an unrelated code, expiry, cancellation and timeout. Verify that the camera indicator clears on exit, pairing and backgrounding. Confirm that the app does not open arbitrary URLs, request camera access for monitoring or replace an existing pairing. These camera tests remain pending.

## Physical tests pending

Repeat after investigating the intermittent failures. Test actual Wi-Fi loss with the parent locked, unplugged operation and the full overnight duration. Use the actual pair and repeat on API 26 and a current release where available. Record device models, OS, power policy, output route, DND, notification channel configuration and times. Use a separate supervision method throughout testing.

1. Install the normal debug APK on both phones. Check first-run permission denial and grant, local speech test, QR pairing, bad code, expiry, cancellation and removal. Check lost acknowledgement retry. Verify that no unpaired microphone frames are sent.
2. Start both roles on the same subnet. Disconnect WAN. Test DNS-SD and manual addresses with multicast blocked. Check isolation, VPN and Wi-Fi loss, no cellular fallback, re-addressing and reauthentication. Measure continuous delay with a common external clock and an audible impulse. Expect about 300 to 500 ms on a healthy LAN, by design.
3. Lock both screens. Turn off baby Wi-Fi, then force-stop the baby app separately. Measure from disruption to audible parent alarm, targeting the chosen alarm delay. Verify vibration, lock-screen warning, 10-minute acknowledgement, repeated warning and three seconds of stable recovery. Check stale buffers on reconnect. Force-stop the parent to demonstrate the missing-alarm limitation.
4. Interrupt just heartbeat, capture, or playback with a controlled test build. Check privacy toggles, muted media, route changes, calls, audio focus, DND and notification denial. Confirm true silence and a closed gate do not trigger disconnect. Check charger removal, charging versus plugged idle, falling charge, 20% and 10% crossings and unknown battery fields.
5. Calibrate with fan noise, short impulses, silence and sustained noise. Check adaptive threshold, attenuation, short and quiet events, delayed onset, bypass, raw activity cooldown, no baseline drift, calibration interruption and reconnect. Verify the default remains continuous on a fresh install.
6. For the provisioning APK test an authorized USB phone, locked phone, revoked debugging, missing permissions, expired request and result cleanup. Check pairing, status and diagnostics, unplug USB during monitoring and verify continued operation. Repeat with the ordinary APK to verify exclusion.
7. Test rotation, leaving and returning to the app, repeated Stop and restart, screen-off endurance for at least eight hours, battery consumption, thermals, memory, CPU and outages. Record gaps and actual alarm delays. Check each failure rather than relying on the status banner. See [the full acceptance matrix](../ANDROID_BABY_MONITOR_SPEC.md).
