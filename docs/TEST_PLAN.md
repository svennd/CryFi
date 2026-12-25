# Validation through milestone 7

## Local results on Bazzite

The offline debug, provisioning and unsigned release builds succeeded. 33 JVM tests passed with no skips. These include binary frame boundaries, short reads, partial writes, cancellation, overrun and playback stalls, actual loopback TLS, invitation replay and expiry, credential rejection, USB syntax and freshness, health deadlines, power transitions, calibration rejection, activity cooldown, gate opening, pre-roll and bypass. The APK marker check confirms only the provisioning build includes the private USB request handler. The CLI syntax and invalid-argument path were checked.

Debug lint reported zero errors and 11 warnings. Provisioning lint reported zero errors and four warnings. Open issues include the custom certificate pinning trust manager review, obsolete AndroidX lifecycle lint checks, backup compatibility guidance, version notices and the missing launcher icon.

## Physical tests pending

No phone was listed by ADB during this run. No APK installation, Android instrumentation, live Wi-Fi session or overnight test was performed. Use the actual pair and repeat on API 26 and a current release where available. Record device models, OS, power policy, output route, DND, notification channel configuration and times. Use a separate supervision method throughout testing.

1. Install the normal debug APK on both phones. Check first-run permission denial and grant, local speech test, QR and full text transfer, bad code, expiry, cancellation and removal. Check lost acknowledgement retry. Verify that no unpaired microphone frames are sent.
2. Start both roles on the same subnet. Disconnect WAN. Test DNS-SD and manual addresses with multicast blocked. Check isolation, VPN and Wi-Fi loss, no cellular fallback, re-addressing and reauthentication. Measure continuous delay with a common external clock and an audible impulse. Target under 300 ms on a healthy LAN.
3. Lock both screens. Turn off baby Wi-Fi, then force-stop the baby app separately. Measure from disruption to audible parent alarm, targeting five seconds. Verify vibration, lock-screen warning, 30-second acknowledgement, repeated warning and three seconds of stable recovery. Check stale buffers on reconnect. Force-stop the parent to demonstrate the missing-alarm limitation.
4. Interrupt just heartbeat, capture, or playback with a controlled test build. Check privacy toggles, muted media, route changes, calls, audio focus, DND and notification denial. Confirm true silence and a closed gate do not trigger disconnect. Check charger removal, charging versus plugged idle, falling charge, 20% and 10% crossings and unknown battery fields.
5. Calibrate with fan noise, short impulses, silence and sustained noise. Check adaptive threshold, attenuation, short and quiet events, delayed onset, bypass, raw activity cooldown, no baseline drift, calibration interruption and reconnect. Verify the default remains continuous on a fresh install.
6. For the provisioning APK test an authorized USB phone, locked phone, revoked debugging, missing permissions, expired request and result cleanup. Check pairing, status and diagnostics, unplug USB during monitoring and verify continued operation. Repeat with the ordinary APK to verify exclusion.
7. Test rotation, leaving and returning to the app, repeated Stop and restart, screen-off endurance for at least eight hours, battery consumption, thermals, memory, CPU and outages. Record gaps and actual alarm delays. Check each failure rather than relying on the status banner. See [the full acceptance matrix](../ANDROID_BABY_MONITOR_SPEC.md).
