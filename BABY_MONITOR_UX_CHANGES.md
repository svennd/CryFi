# Local Baby Monitor — Simplified UX and VOX listening

**Change request:** 25 December 2026  
**Audience:** AI coding agent working on the existing Android application  
**Baseline:** `ANDROID_BABY_MONITOR_SPEC.md`, revision 2

## 1. Objective

The current preview screens expose too many technical details in everyday use. Redesign the UI to behave like a conventional baby monitor: turn it on, choose how to listen, adjust volume and immediately know whether it is working.

Keep the existing engine, secure local network protocol, Android compatibility, watchdogs, battery telemetry and USB provisioning. Do not start a new application or remove working functionality. This change request supersedes the earlier presentation and listening-mode requirements in sections 5 and 11 of the main specification. Update the project's design and audio documentation to match.

The intended user is a tired parent, not a sysadmin. Use progressive disclosure rather than separate Basic and Advanced app modes.

## 2. First-time setup and navigation

- Ask whether this phone will listen (Parent phone) or send sound (Baby phone) during initial setup only.
- Remember the role and paired device. Subsequent launches go directly to the appropriate main screen.
- Keep the existing guided permission, pairing, playback/connection-loss alarm and screen-off checks. Move their detailed results to Settings.
- Provide a deliberate Change phone role action under Settings > Device. Changing role must stop the current session first and preserve secure pairing rules.
- Remember the selected listening mode, sensitivity and appearance. Remembering preferences is not permission to automatically restart microphone capture or imply the monitor is working.

## 3. Parent phone — everyday screen

Use the existing colour palette and app branding. Replace the vertically stacked technical cards with a compact, single-purpose layout. Use a standard settings icon instead of prominent Diagnostics and Setup checks buttons.

Example normal screen (schematic):

```text
┌───────────────────────────────┐
│ Baby monitor              ⚙  │
│                               │
│             ⏻                │
│          Monitoring           │
│        Listening live         │
│                               │
│          ▂▅▃▆▃▂              │
│                               │
│ [ Continuous | Sound activated ]
│                               │
│ Baby phone         82%  ⚡    │
│ Volume       ━━━━━●━━━━        │
└───────────────────────────────┘
```

Required elements:

1. One large power control, clearly labelled for accessibility (Start monitoring / Stop monitoring). Start is a single action; confirm a deliberate stop while monitoring or reconnecting to prevent accidental termination.
2. Prominent human-readable connection/monitoring status based on the real service state.
3. Small live sound-activity indicator from actual raw microphone audio, without dBFS numbers or a permanent chart.
4. Two clearly labelled listening choices described below. Keep selection compact; do not make a separate third mode.
5. Baby phone battery percentage and whether it is plugged in/charging. Highlight low battery or unplugging when relevant; place detailed charger types in Settings.
6. Volume control with an ordinary speaker icon. Remove “Media volume 10 of 25” and redundant descriptive text. Show an actionable warning when volume is muted or an unintended audio route is active.
7. Settings icon in the top bar.

Use a concise title such as “Baby monitor”, or the configured room name. No oversized “Parent device” heading. Avoid decorative metrics, duplicate status descriptions, explanatory paragraphs and a separate card for every row.

A typical 360dp-wide device should present the complete normal listening screen without unnecessary scrolling at normal font scale. At larger font scales, allow scrolling rather than clipping or shrinking text. The main status and power control must remain easy to reach.

### States

| Actual state | Primary label | Supporting information if needed |
|---|---|---|
| Stopped | Monitoring off | Tap to start |
| Connecting / buffering | Connecting… | Waiting for live sound |
| Healthy, continuous | Monitoring | Listening live |
| Healthy, sound activated, gate closed | Monitoring | Waiting for sound |
| Healthy, sound activated, gate open | Monitoring | Sound detected |
| Degraded | Connection unstable | Attempting to recover |
| Connection/audio failure | Connection lost or specific fault | Baby audio unavailable; reconnecting… |
| Playback failure | Sound unavailable | Check phone volume / audio output as applicable |

Do not label a connected socket as Monitoring unless heartbeat, real microphone progress and playback checks pass. An intentionally closed sound gate is not a fault and must not turn the healthy status into a misleading “Off”.

### Fault screen

Replace the normal healthy presentation with a prominent red warning, specific cause and concise consequence. Keep this above the fold.

```text
┌───────────────────────────────┐
│ Baby monitor              ⚙  │
│                               │
│             ⚠                │
│       Connection lost         │
│ Reconnecting automatically…   │
│                               │
│     [ Silence alarm 30s ]     │
│                               │
│ Baby battery 82% (last known) │
│       [ Stop monitoring ]     │
└───────────────────────────────┘
```

Silencing or acknowledging an alarm must be time-limited, show the countdown, keep the fault visible and re-alert if unresolved. Automatic recovery and health criteria remain unchanged. Do not show a stale green battery or healthy sound indicator. Keep a way to Stop monitoring; a manual retry may live in the fault details rather than compete with the main action.

Alarms for microphone capture failure, lost heartbeat/stream, unavailable audio output and critical battery conditions must remain visible and audible as appropriate in either listening mode.

## 4. Exactly two listening modes

Replace the existing Continuous / Fixed gate / Adaptive gate three-mode selector with two user-facing choices:

| Name | What the user hears |
|---|---|
| **Continuous** | All live room audio, including quiet background sounds. |
| **Sound activated (VOX)** | Quiet output while the room is below the selected sensitivity; room audio opens automatically when a qualifying sound is detected. |

Continuous is the default for new installations. Do not call these “raw mode”, “fixed gate” or “adaptive gate” in everyday UI. They remain implementation concepts.

VOX must behave like a conventional sound-activated baby monitor. The microphone continuously captures real samples, and the baby phone continues streaming them over the authenticated local connection. Only the parent phone's listening output is gated. The parent does not need to touch the device whenever a sound is detected.

When VOX is selected for the first time, briefly explain that very quiet sounds may not activate playback and give the user a simple way to test sensitivity. Never claim that every cry, movement or infant sound will be detected.

### Sound sensitivity

In Settings > Listening (or a small sheet reached from the Sound activated selection), expose one ordinary slider:

```text
Sound sensitivity
Loud sounds ─────────●──── Quiet sounds
[ ] Automatically adjust to background noise
    [ Calibrate room noise ]
```

- High sensitivity means **quieter** sounds can open playback. Low sensitivity means a **louder** sound is required. Test that the mapping is monotonic. Do not display technical threshold values by default.
- In fixed mode, map the slider to the existing validated thresholds; start with the previous specification's approximately -45 dBFS default and tune/test on real devices. These are engineering defaults, not safe-detection guarantees.
- With automatic background adjustment enabled, use the existing calibrated ambient baseline plus a sensitivity margin. Make baseline calibration explicit; do not silently learn sustained baby noises as background. Preserve baseline freeze, drift limits, outlier handling and failed-calibration safeguards from the main specification. Disable automatic compensation initially unless the user enables it and a valid calibration exists.
- Show a simple status during calibration, with cancel/reset. Keep sound unfiltered during calibration. If calibration is invalid, explain and fall back to unfiltered Continuous listening or the last valid user-approved configuration; do not silently select an untested threshold.
- Keep advanced threshold (dBFS), baseline, hysteresis, attack, hold, attenuation and pre-buffer duration under Settings > Advanced > Audio. Use existing engineering defaults where appropriate.

### VOX playback behaviour

- In Sound activated mode, intentionally mute the parent's room-audio output below threshold by default, rather than merely reducing it by -20 dB. This is a deliberate change to the original gate default: it should be possible to enjoy a quiet room without hearing constant ventilation or white noise. Optional partial attenuation can remain an advanced preference, not a third listening mode.
- Open promptly on qualifying sound, using the existing RMS/peak detector, configurable attack, hysteresis, short-sound handling and approximately 2-second hold time. Do not cut the first syllable or close abruptly during short pauses.
- Retain the short, bounded in-memory onset pre-buffer (default around 1 second when enabled). The fixed-delay gated playback buffer must preserve the beginning of a qualifying sound; clearly disclose the added delay in Listening settings. Do not retain recordings or replay stale audio on reconnect.
- Switching to Continuous immediately bypasses the gate, flushes any gated-mode delayed path and returns to current unfiltered audio. This toggle is the quick “listen now” escape hatch; do not require multiple Settings taps.
- Optional noise suppression is separate from VOX activation and off by default. Keep it in advanced audio settings if implemented/tested; never silently remove baby sounds from the raw watchdog input.

### Preserve safety and monitoring independence

Do not change the transport or make the baby phone send audio only when VOX is active. Continue the genuine audio sequence and independent 1-second heartbeats during quiet periods. Maintain independent capture, heartbeat, network, playback and power watchdogs.

An intentionally muted audio output can use playback silence derived from fresh real input; never fabricate raw audio frames or treat locally produced silence as evidence that capture/transport works. Keep local playback checks meaningful while gated.

A failing gate, stalled stream or unavailable capture must never masquerade as “Waiting for sound”. Promptly warn about any monitoring failure. Bypass faulty optional filtering where possible. Health alarms, alarm volume and warning notifications must not be gated or delayed by sound activation or onset buffering. Keep the existing connection-loss and recovery timing.

## 5. Baby phone — everyday screen

The baby phone should be even simpler:

- One large Start / Stop power control.
- Main status: “Off”, “Waiting for parent”, “Parent connected” or a specific fault.
- Small actual microphone activity indicator.
- Battery percentage and charging status.
- Settings icon for pairing, role, diagnostics and appearance.

Do not expose dBFS, packet statistics, ports or pairing credentials on this everyday screen. QR/manual pairing remains an explicit setup action. Keep the existing foreground-service notification and security model. The display may be locked/off during monitoring.

## 6. Settings and progressive disclosure

Organise settings into the following simple groups; do not create an advanced-mode toggle for the entire application.

| Group | Contents |
|---|---|
| **Listening** | Continuous / Sound activated, sensitivity, automatic background adjustment, calibration, explanation of added audio delay. |
| **Alerts** | Test alarm, sound/vibration behaviour within Android rules, temporary acknowledgement, battery and unplug warnings, optional sound-activity notification. |
| **Device** | Pair/manage baby or parent phone, room/device name, change role, setup checks and broken-screen/USB help. |
| **Appearance** | System, light and dark/night themes. |
| **Advanced** | Technical audio settings and diagnostics, raw dBFS/threshold/baseline, buffer length, latency, heartbeat age, last audio age, power source, capture/playback state, network and reconnect information. |

Keep working options accessible; hide implementation detail from routine use, not from diagnostics. Do not hide critical permission issues or failures of monitoring from the main screen. Test Alarm must remain readily accessible during initial setup and Alerts settings.

## 7. Implementation and acceptance criteria

1. Inspect the existing project and previews. Reuse its Material 3 theme, state flow, services, protocol and existing audio components.
2. Refactor navigation so remembered roles open directly into the appropriate simplified screen. Simplify the existing Compose views; do not create a second UI with duplicate business logic.
3. Refactor the public listening-mode model to two choices: Continuous and Sound activated. Treat automatic background adjustment as a separate VOX setting. Migrate existing preferences: Fixed gate -> Sound activated with automatic adjustment off; Adaptive gate -> Sound activated with automatic adjustment on if prior calibration is valid. Invalid calibration must be surfaced, with an unfiltered fallback.
4. Verify that every visible control is functional and uses actual service state. Preserve Android 8 (API 26) minimum support, security, battery telemetry, notification and USB provisioning requirements.
5. Add or revise previews and screenshot/UI tests for parent live, off, connecting, VOX closed/open, lost connection, microphone/playback fault, low battery, and baby waiting/connected/off. Render light and dark themes at 320dp and 360dp widths, plus large font scaling.
6. Test that softly spoken/transient sounds trigger VOX at appropriate sensitivity, the room remains quiet below threshold, the hold/pre-buffer behaves as intended, and switching to Continuous restores fresh audio promptly. Verify actual audible alarms while the gate is closed and while the screen is locked, including independent loss of heartbeat, microphone stream and playback.
7. Run the existing automated tests and build checks; add tests for preference migration, sensitivity mapping, gated-output/heartbeat independence and role persistence. Perform physical-device tests before claiming reliable monitoring.

Return updated application code, new previews/screenshots, a short description of changed behaviour, and any untested limitations. Do not remove the detailed reliability and endurance acceptance plan from the main specification.

**Design principle:** one button to monitor, two ways to listen, technical detail only when requested.
