# Local Baby Monitor — Android implementation specification

**Revision:** 2 — 25 December 2026  
**Audience:** autonomous AI coding agent  
**Goal:** build a reliable, private, audio-only baby monitor using two Android phones.  
**Delivery:** a complete, buildable Android repository and installable APK, not just a prototype or mockup.

## 1. Instructions to the coding agent

Implement the project described below. Make small, reviewable commits and keep the repository buildable. Inspect the existing repository first; if it is empty, initialise a new Android project. Follow its AGENTS.md if present.

Prioritise in this order:

1. Detect failures promptly and visibly: silence must never be confused with working monitoring.
2. Reliable background audio on both phones, including when their screens are locked.
3. Private, authenticated, encrypted local communication.
4. Predictable recovery from temporary Wi-Fi outages.
5. Straightforward setup and clean UI.

Use reasonable defaults rather than asking about cosmetic details. Ask before changing the security model or expanding scope. Do not mark anything as implemented merely because the UI exists. If physical Android devices are unavailable, clearly distinguish emulator/unit-test results from untested real-world behaviour. Do not claim that the app is safe or reliable overnight until real-device validation has been completed.

## 2. Scope

One APK, installed on two Android devices, with two selectable modes:

- **Baby device:** microphone capture and audio sender.
- **Parent device:** audio receiver, playback, status and warning alarms.

Typical use: an old Android phone in the baby's room, a newer Android phone with the parent. Both are on the same home Wi-Fi network. No SIM card is needed.

### Must have

- Continuous live mono audio with minimal delay.
- Operation with both screens off after the user starts monitoring.
- A persistent Android foreground-service notification on each device.
- Local device discovery (mDNS/DNS-SD) with a manual IP fallback.
- Secure local pairing and persistent device identity.
- Connection-loss, stalled-audio, microphone-failure and playback-failure alarms on the parent.
- Automatic reconnect while services remain active.
- Baby-to-parent heartbeat every second with battery percentage, external-power source, charge state, capture health and fresh audio progress; separate local playback watchdog.
- Charger-disconnected and low/critical-battery notifications.
- Screenless provisioning of an already USB-debugging-authorised baby phone, using a restricted local Linux ADB tool and the normal Android permission/foreground-service model.
- A warning/test screen for notification permission, sound volume and other common failure conditions.
- Continuous unfiltered listening by default; optional adjustable noise gate, learned ambient-noise baseline, noise attenuation, onset pre-buffer and sound activity alerts.
- Night-friendly light/dark visual design with reusable Compose components and unambiguous status states.
- Explicit start/stop controls; no hidden recording.

### Out of scope for v1

Video, remote listening via the internet, cloud services, accounts, subscription payments, advertising, analytics, recordings, talk-back, multi-parent streaming, AI cry classification, breathing or medical monitoring, and browser support.

Do not build an HTTP server that makes the microphone available without authentication. Do not expose ports over the internet, request port forwarding, add a relay service or attempt to bypass isolated guest Wi-Fi.

## 3. Technology and repository

- Native Android, Kotlin, coroutines, Flow/StateFlow and structured concurrency.
- Jetpack Compose and Material 3. Keep the UI small and accessible.
- Gradle Kotlin DSL, Gradle wrapper, AndroidX, JDK 17 or the JDK required by the selected stable Android Gradle Plugin.
- Initial minimum SDK: API 26 (Android 8). Verify the intended old handset before changing this. Use version guards where needed.
- Compile and target the latest stable SDK supported by the installed tooling, documenting the exact versions. Do not deliberately use an outdated target SDK to evade privacy or background-execution requirements.
- Android SDK APIs for audio, foreground services, networking, battery and cryptographic key storage.
- DataStore for ordinary preferences; Keystore-backed encryption for pairing secrets. No secrets in unencrypted preferences or backup archives.
- Prefer minimal open-source dependencies, pin versions, document licenses, and avoid proprietary or paid SDKs.
- No Google Play Services requirement. The APK must also work when sideloaded.
- Suggested application ID: `be.localbabymonitor` (change before public distribution if desired).

Suggested layout (adapt to existing project conventions):

```text
app/
  src/main/java/be/localbabymonitor/
    app/                  Application, navigation, dependency wiring
    ui/                   Setup, baby, parent, pairing, diagnostics
    service/              BabyMonitorService, ParentMonitorService
    audio/                Capture, playback, levels, audio health
    transport/            TLS connections, frame codec, sessions
    discovery/            DNS-SD, network changes, endpoint resolution
    security/             Device identity, pairing, secret storage
    monitoring/           Watchdogs, state machines, reconnect policy
    notifications/        Persistent notifications and alarms
    data/                 Settings, paired device repository
    model/                Shared models
  src/test/
  src/androidTest/
docs/
  ARCHITECTURE.md
  PROTOCOL.md
  SECURITY.md
  TEST_PLAN.md
  DESIGN_SYSTEM.md       Implement the visual guide in section 11
  PROVISIONING.md        Supported USB setup and its limitations
tools/
  provision-baby.sh      Local, authorised ADB provisioning (Linux)
README.md
```

Keep Android-specific components behind interfaces where practical. The frame codec, pairing validation, retry logic and watchdog logic should be testable on the JVM with an injectable monotonic clock.

## 4. Architecture

```text
Baby device                                     Parent device
+------------------------+                      +------------------------+
| Microphone / AudioRecord|                     | AudioTrack / speaker   |
| Capture health & level |                      | Playback health        |
| Bounded PCM frame queue|                      | Bounded jitter buffer  |
| TLS server + auth      |<--- home Wi-Fi ----->| Pinned TLS client      |
| NSD advertisement      |                      | NSD discovery          |
| Power / heartbeat      |                      | Independent watchdogs  |
| Microphone FGS         |                      | Media playback FGS     |
+------------------------+                      +------------------------+
```

Each foreground service owns its respective session lifecycle independently of any Activity. UI observes immutable status via StateFlow and sends explicit commands. Turning off the screen, rotating the device, or navigating away must not stop an active session. Launch microphone capture only following a visible, deliberate user action.

### Transport choice

Use direct TLS over TCP for v1, instead of WebRTC. This is a deliberately constrained two-device LAN system: uncompressed mono PCM is small enough, and this removes SDP/ICE/signalling complexity and native media dependencies. Do not hand-roll encryption or a cryptographic handshake.

TCP retransmission can increase delay during Wi-Fi loss; therefore queues must be bounded and stale audio must be discarded. If testing demonstrates unacceptable latency or resilience, document the evidence and propose Opus or WebRTC as a later revision, not a second transport in the initial MVP.

## 5. Audio pipeline

### Capture

Use `AudioRecord` with:

| Parameter | Default |
|---|---|
| Sample rate | 16,000 Hz |
| Channels | Mono |
| Encoding | Signed 16-bit PCM, little-endian on wire |
| Frame duration | 20 ms |
| Samples/frame | 320 |
| Payload/frame | 640 bytes |
| Raw bandwidth | 256 kbit/s (~32 KB/s) |

Use `AudioRecord.getMinBufferSize`, verify initialization, and implement short-read accumulation. If the device does not support 16 kHz, try a supported rate (e.g. 48 kHz), then explicitly resample to the negotiated wire format with a tested implementation. For a first milestone, clearly reject unsupported configurations rather than silently produce invalid audio.

Prefer unprocessed capture when genuinely supported; fall back to MIC. Do not assume VOICE_COMMUNICATION processing is suitable for detecting quiet sounds. Do not apply a gate, echo cancellation or aggressive noise suppression at the sender by default. The sender must transmit genuine microphone frames even during silence. Keep the optional listening filter on the parent, so raw transport/capture progress remains independent of filtering and the parent can instantly return to unfiltered listening.

Use a dedicated capture worker and a bounded queue (start with 5–10 frames). Never let a socket stall block microphone capture indefinitely. On overflow, discard oldest frames and update health telemetry; repeated overflow is a degraded stream and should trigger a session reset. Handle recorder initialization/start/read failures, permission changes, and `ERROR_DEAD_OBJECT`. Recreate the recorder on recoverable faults; notify the parent meanwhile.

On API 29+, observe audio-recording configuration and system-silencing callbacks where available. Treat microphone privacy toggles, capture interruption, and revoked permissions as monitoring faults. Older versions may lack equivalent detection; flag diagnostics accordingly. Genuine silence is valid; neither a zero-level meter nor periodic network heartbeats alone proves that microphone capture is working.

### Playback

Use `AudioTrack` in streaming mode, mono PCM16, with matching sample rate. Start with a 60–120 ms transport jitter buffer, cap the transport/application jitter buffering at about 250 ms, and tune against real devices. The optional fixed-delay listening pre-buffer in gated modes is separate and deliberately user-visible. Handle partial writes, underruns, audio route changes, interruption and `ERROR_DEAD_OBJECT`. Monitor the playback head/timestamp where available, not only successful network receipt.

Use appropriate media audio attributes; manage audio focus according to Android version. Do not silently ignore playback focus loss. User-selectable volume controls must not overwrite system volume without explanation. Show the current output route and warn when Bluetooth/headphones or a muted media stream may prevent intended listening.

After a gap or backlog, flush stale buffers and reinitialise playback if needed. Do not play seconds of old sound after a reconnect. Never generate fake audio frames to make status appear healthy.

Measure actual end-to-end delay; target under 300 ms in Continuous mode on a healthy local Wi-Fi network (not a guaranteed bound), excluding the explicitly selected gated-mode delay. Do not use subjective delay as the only test.

### Sound activity and noise management

The parent always receives the raw, continuously captured PCM stream. Use an in-memory processing chain after authenticated frame receipt and before AudioTrack:

```text
Raw PCM ──┬──> capture/stream watchdog + raw level meter
          ├──> raw sound activity detector + optional notification
          └──> optional delay/ring buffer -> filter/gate -> volume -> AudioTrack
```

The watchdog, battery alarms and connection-loss alarm must be independent of any threshold or filter. Do not infer the health of the microphone from whether the gate is open. An intentionally attenuated/quiet output is a valid listening mode, **not** a disconnected monitor. A stalled stream remains a fault even if recent buffered audio is playing.

#### Listening modes

| Mode | Behaviour |
|---|---|
| Continuous (default) | Play all received audio; no noise gate or artificial onset pre-buffer. |
| Fixed noise gate | Reduce output when raw sound is below a manually adjustable threshold. |
| Adaptive noise gate | Establish an ambient-noise baseline and reduce output below baseline plus a configurable margin. |

Continuous is the first-run and safest listening default. Filtering can suppress genuine quiet sounds; provide a persistent mode label, a one-tap **Listen unfiltered** action, and a short explanation when first enabling a gate. Never claim to recognise cries or wake events.

#### Raw level and threshold

- Compute RMS and peak dBFS over short windows (e.g. 20–100 ms) with a tested unclipped arithmetic implementation. Define the silence floor and display dBFS, not acoustic sound-pressure level (dB SPL).
- Present a responsive raw level meter with current level, threshold marker, and adaptive baseline marker when applicable. Show actual output state separately: “Passing sound” or “Reducing background sound”.
- Fixed threshold: initial -45 dBFS, adjustable from -65 to -20 dBFS; tune on actual hardware. These are engineering starting points, not recommended thresholds for every baby or room.
- Opening: require roughly 100–300 ms above the threshold, with configurable sensitivity and optional faster peak-triggered opening. Use around 4 dB hysteresis so the gate does not chatter. Start with a 2-second hold/release window, adjustable 0.5–5 seconds, and a brief gain ramp to avoid clicks.
- Default closed-gate attenuation about -20 dB instead of hard muting; permit stronger attenuation or explicit mute only with an obvious warning that quieter sounds may be lost. All gain calculations must avoid clipping.
- Optional sound-activity alerts run on the **unfiltered** signal, using a distinct setting for threshold/duration and cooldown. Never suppress health alarms using sound detection. No alert spam for each frame.

#### Adaptive ambient baseline

1. A parent initiates **Calibrate room noise** while the room is quiet apart from its normal background sound (fan, ventilation, white noise). Keep live unfiltered listening during calibration.
2. Collect approximately 15–30 seconds of raw RMS windows, show progress and derive a robust low percentile/median estimate (e.g. 20th percentile), ignoring transient loud outliers. Show the resulting baseline for review. Abort or refuse an unstable/no-data calibration rather than silently choose an unsafe threshold.
3. Compute a detection threshold as calibrated baseline plus an initial 8 dB margin (adjustable 3–15 dB); clamp to the documented valid range. Expose both values and allow manual override, reset or recalibration.
4. If continuous adaptation is enabled, update slowly only during confidently quiet periods; freeze the baseline while the gate is open, during bursts or sustained loud/ambiguous sound, during loss/reconnect, and when calibration is invalid. Physically cap baseline drift and threshold rise above the last accepted calibration (e.g. no more than +3 dB without explicit recalibration).
5. Never train the baseline on sustained crying or assume loud sustained sound is normal. If ambient conditions change substantially, preserve the prior safe configuration or fall back to continuous listening, and request recalibration. A failed calibration must not disable live audio.

No machine learning service, recordings or network calibration are needed.

#### Onset pre-buffer and latency

For gated modes keep an optional 1-second (adjustable 0.25–1 second) **in-memory** rolling PCM buffer on the parent. At the detection decision, use pre-roll so the beginning of a sound that occurred before the gate opened is audible. Implement as a bounded fixed-delay playout path for gated modes, maintaining sample order and using look-ahead from the raw detector. Do not replay old queued audio on reconnection or send a burst faster than real time. At 16 kHz/mono/PCM16, one second occupies around 32 KB.

This intentionally adds the selected pre-buffer duration to gated-mode listening delay; label the delay in settings. Continuous mode retains its under-300 ms healthy-LAN target. When bypassing the gate, flush the delayed path and return directly to fresh live sound. Health and critical warning alerts are never delayed by this buffer.

Test short, quiet and sustained events, fan/white-noise backgrounds, opening/closing transitions, calibration rejection, baseline drift, false negatives, reconnect and quick bypass. Include a warning and revert to continuous listening if a processing error occurs; never fail silently.

#### Optional noise reduction

Do not enable aggressive suppression by default. If a separate reduction feature is included, use a small reviewed local DSP implementation (e.g. conservative spectral attenuation) on the parent; test with quiet and transient sounds. Prefer a simple gate over unreviewed denoising. Android NoiseSuppressor is an optional capture-side device-dependent effect and must not be silently enabled; report support/actual state, release it on teardown, and clearly label that enabling it changes captured sound before raw-stream analysis. Treat this as a separately tested optional feature. Provide a one-tap bypass and never modify the critical alarm channel.

## 6. Local network and discovery

Baby registers a versioned DNS-SD service, e.g. `_localbaby._tcp.`, with Android `NsdManager`. The app uses a dynamically allocated port; advertise only a service name, protocol version and non-secret random device ID. Do not put credentials, pairing tokens, audio or sensitive names into DNS-SD TXT records.

Parent discovers services, resolves addresses and connects to selected/paired identity. Discovery is a convenience, never authentication. Display multiple discovered devices only as candidates, and filter by paired identity when reconnecting.

- Manual local IP address and port entry is a fallback when multicast is unavailable.
- Bind listening and outbound connections to the selected Wi-Fi network/interface; support valid local IPv4 and IPv6 addresses. Use Android network APIs and react to network loss/changes, not just a stored IP.
- Do not require internet validation: the monitor must work on a functioning Wi-Fi LAN with no WAN connection.
- Do not fall back to the cellular network or silently connect via a VPN/internet.
- Re-resolve on reconnection (DHCP address or AP may have changed). Keep the pinned identity, not a permanent IP.
- Handle multicast filtering, AP/client isolation, guest networks, missing local-network permission, and Wi-Fi off with useful errors.

Check the latest Android local-network protection documentation. For apps targeting API 37+, implement the applicable ACCESS_LOCAL_NETWORK permission flow (or an appropriate documented picker flow if it supports both device roles). Other releases may behave differently. Do not request unrelated location permissions just to obtain the Wi-Fi SSID. Acquire multicast locks only if the Android version and discovery operation require them, then release them.

## 7. Secure pairing and connections

Threat model: a neighbour or another device on the same LAN must not be able to listen, spoof the baby monitor, silently enrol a parent, or inject audio. The user's unlocked phones are trusted. A compromised OS is outside scope.

Use standard TLS 1.2/1.3, preferring 1.3 where supported; no plaintext fallback.

### First-time pairing

1. The baby phone creates a long-lived EC signing key in Android Keystore and a suitable local TLS certificate with documented lifecycle. Private key material must remain non-exportable.
2. The user explicitly opens pairing on the baby phone. Create a 256-bit token using SecureRandom, valid for at most 5 minutes, single successful enrolment, held only as long as needed.
3. Display a local QR containing protocol version, random baby ID, endpoint, SHA-256 certificate fingerprint and token. QR scanning is optional and only on the parent during pairing; no video monitoring or persistent camera access. Provide a manual/importable full pairing string fallback. Never use a short numeric PIN alone.
4. Parent imports the out-of-band data. Establish TLS and validate the expected certificate fingerprint, validity and cryptographic checks before sending any credential. A self-signed local certificate is accepted **only when explicitly pinned**; never use a permissive trust manager or global hostname-verification bypass. Document the identity model: the authenticated pin is the device identity, not the DHCP hostname.
5. Parent generates a random 256-bit per-parent authentication secret and securely stores it as pending. Inside the pinned TLS channel it submits the pairing token, parent ID and new authentication secret. Baby verifies token, expiry and pairing mode; optionally require physical confirmation on the baby screen. Persist the credential in protected storage (or a cryptographic hash sufficient to verify it) and atomically consume the token before accepting streaming.
6. Confirm success; parent persists the paired state. If acknowledgement is lost after commit, parent can retry regular authentication using its pending secret instead of reusing the consumed token.
7. For later sessions, verify the pinned baby certificate and authenticate the parent using its secret exclusively inside TLS. Use constant-time comparison when verifying token/hash/secret values. Reject invalid or revoked credentials before transmitting any audio.

The baby supports one paired parent for MVP. Pairing again requires an explicit local unpair/replace action. The existing active parent should be disconnected when revoked; clear stored credentials and terminate sessions. New certificate identity requires re-pairing, not automatic trust-on-first-use.

Keystore-backed storage: encrypt credentials using AES-GCM keys managed by Keystore, with unique nonces. Exclude secrets from Android Auto Backup. Do not persist the one-time token unnecessarily. Do not send pins/tokens/credentials to logs, analytics, crash reports, or discovery records.

Bound handshake deadlines, incoming sockets, session/frame sizes and invalid-auth attempts. An unauthenticated incoming connection must not block or replace the active legitimate session. Prefer reviewed platform/standard crypto primitives. Include a short security review with the final code.

### Broken-screen / USB provisioning

Support an old phone with a damaged display or touch digitiser, **only if** USB debugging is already enabled, the Linux host is authorised, the phone can be unlocked (if required), and Android permits the relevant operations. USB debugging cannot normally be enabled or newly authorised without interacting with the device. Do not attempt to bypass its lock screen, RSA prompt, microphone privacy switch, device policy or permissions. A phone that cannot satisfy these prerequisites is not a usable screenless baby device.

Preferred workflow for a device accessible via authorised ADB: document scrcpy screen mirroring/control (or USB-OTG input/external display where the handset supports that). Complete ordinary app setup, permission prompts, pairing and Start using that visible UI. No external monitoring infrastructure is required.

For truly screenless setup, add a dedicated **provisioning/debug build variant** and Linux CLI, compatible with the standard parent's TLS protocol:

- `tools/provision-baby.sh --serial SERIAL status`: verify the authorised USB device, Android version, app installation, app readiness, permission/network state, battery and active monitoring state.
- `... configure --role baby`: select baby mode and initialise its normal Keystore device identity. Optional local endpoint configuration where needed; never collect Wi-Fi passwords.
- `... pair`: explicitly request the existing one-time pairing flow and retrieve the full pairing string (including the pin and ephemeral token) through authorised USB. Use the same expiry, one-use token and authentication rules as QR pairing, and import the string on the parent. Revoke/replace only through a separate explicit confirmation.
- `... start` / `... stop`: deliberate operator requests; Start must initiate the same permission checks and visible Activity-to-microphone-FGS transition as the ordinary UI. Fail with an actionable diagnostic if Android blocks it or needs an on-device interaction. Do not claim that ADB alone can always start microphone capture. Stop remains explicit.
- `... diagnostics`: read safe status metadata, recent error codes, service state and endpoint; never export PCM or stored credentials.

Implementation: use a narrowly scoped, versioned request/result mechanism in the app's private files, accessible on the provisioning debug variant through authorised `adb shell run-as`. Have the normal launcher Activity process and consume a fresh, one-time request only while visible and permitted by the OS. Use fixed command enums and validated bounded fields; no arbitrary commands, file paths or code execution. Launch the normal Activity via Android's usual mechanism; exported intent extras alone must never create a token, grant access, or start recording. Require explicit serial selection and reject unauthorised/offline devices. Keep the ordinary release app non-debuggable and exclude the provisioning mechanism from it; do not expose a network debug server or exported privileged receiver. Prefer USB only, not wireless debugging.

Keep transient requests/results in app-private storage; delete token-bearing results promptly after retrieval and on expiry. Do not write pairing tokens to logcat, shell history, CLI argument lists, clipboard automatically or ordinary diagnostics. The pairing output is intentionally sensitive; warn the operator to treat it as a secret and transfer it locally. Document grant/permission and unlock prerequisites. Once provisioned, the baby device must continue functioning without the USB host while its monitoring service is active. Explain that reboot, force-stop, permission revocation or OS suspension can require re-provisioning/explicit restart; provide no silent auto-recording bypass.

Validate that production APKs reject every provisioning path; also test authorised debug setup, unauthorised host, locked device, missing microphone/notification permissions, expired pairing output, successful pairing and Wi-Fi monitoring after USB is unplugged.

## 8. Application protocol

Document a versioned binary framing protocol within the TLS stream in `docs/PROTOCOL.md`. Suggested v1:

- Header: type (uint8), flags (uint8, must be zero in v1), payload length (uint32 big-endian).
- Maximum payload: 4096 bytes; reject unknown version, invalid type/length or truncated data. Validate before allocating. Never deserialize arbitrary objects.
- All numeric protocol fields big-endian; PCM samples explicitly little-endian.
- Start with a HELLO/version exchange, followed by PAIR or AUTH; no AUDIO until authenticated and negotiated.
- AUDIO payload: unsigned 64-bit sequence number, monotonic capture timestamp (uint64 nanoseconds since sender boot), 640-byte PCM frame. Sequence resets per authenticated stream/session; timestamps are for relative timing, not cross-device wall-clock comparisons.
- BABY_HEARTBEAT (STATUS): unsolicited baby-to-parent frame immediately after authentication, every 1 second using a dedicated monotonic timer, and immediately on important status changes. It must run independently of microphone reads, audio queue, noise detector and user-interface activity. Include session ID; increasing heartbeat sequence; battery percentage (0–100 or explicit unknown); external-power source (none, AC, USB, wireless, dock if known, other, unknown); charging state (charging, full, discharging, plugged/not charging, unknown); battery present/health and temperature only if reliably available; capture state/error; increasing raw capture sequence and milliseconds since last successful genuine microphone read as measured on baby; dropped frame count; raw RMS/peak. Never increment capture progress when capture is stalled, and never fabricate successful frames.
- PING/PONG: authenticated request/response containing nonce and timing information, once per second in both directions as needed to measure RTT and detect peer loss. It complements rather than replaces the unsolicited baby heartbeat.
- A heartbeat and fresh raw audio each have independent watchdog deadlines. Parent stores local monotonic receive time, validates increasing/session-specific heartbeat sequence, and never uses an out-of-order/stale heartbeat to reset the health timer. A heartbeat must not be held behind a growing audio write backlog; reserve bounded control-queue capacity and close the connection on a blocked writer.
- STOP/ERROR: explicit termination and reason code.
- Pair/auth control messages: fixed/bounded, typed encoding with field validation. Specify exact byte layout, state transitions and error codes in protocol document before implementing.

Use readFully-style logic with bounded read/handshake deadlines and a single serialized writer per connection. Network I/O and audio operations must not execute on the UI thread. Cancellation must close sockets and unblock workers. Enable TCP_NODELAY for small interactive frames. Enforce bounded queues and deadlines for blocked writes by closing stalled sockets from a watchdog. Authenticate independently on every new connection.

The parent should detect capture sequence progress **and** recent playback activity. Heartbeat response alone does not establish that the audio path is healthy. To detect a delayed TCP stream, evaluate relative timing/sequence progression plus measured queue age and heartbeat round trips; do not subtract unsynchronised phone clocks. Flush/reconnect when persistent backlog exceeds limits.

### Battery and external power

Use Android BatteryManager and the sticky ACTION_BATTERY_CHANGED result, updates while the service is active, and relevant power-connected/disconnected events. Compute percentage from valid level/scale and distinguish plugged in from actually charging or full. Do not infer charger state from battery percentage. Use explicit unknown values rather than fabricated readings if hardware/OS does not report them; show last-update age when stale or disconnected.

Send full current power state in every BABY_HEARTBEAT. On power removal, low/critical threshold crossing or charge status change, send an immediate updated status without waiting for the periodic tick. The default unplug alert is enabled for a baby device expected to be plugged in, with a configurable toggle (e.g. for intended portable use). Debounce repeated cable flapping and clear or update the warning when power returns. If the baby is plugged in but not charging and charge is falling, warn after a configurable sustained interval. Low and critical battery warnings apply regardless of the charge state; use hysteresis around 20% and 10% to avoid repeated threshold alerts.

The parent displays baby battery, power source, charging state and freshness; display its own battery warning separately (parent power loss could prevent every alarm). Do not promise remaining runtime estimates; if exposed, mark them as estimates or unknown. Battery temperature/health are optional diagnostics, not a medical/device-safety guarantee. The app must never claim that a connected charger guarantees uninterrupted monitoring.

## 9. Reliability and failure behaviour

Implement explicit states such as:

```
STOPPED
STARTING
WAITING_FOR_PARENT
CONNECTING
AUTHENTICATING
BUFFERING
MONITORING
DEGRADED
RECONNECTING
ERROR
```

`MONITORING` on parent may be shown only when authenticated, fresh baby heartbeats and genuine microphone frames are arriving, baby reports capture healthy and local playback is functioning. Pairing alone is not monitoring. Show the listening mode independently; “Monitoring · Background sound reduced” is not a fault, but must never override one. Acknowledge/dismiss an alarm without hiding the continuing fault. Never leave a stale green indicator.

Initial engineering targets:

| Condition | Required behaviour |
|---|---|
| No fresh heartbeat OR no fresh raw audio progress for 2 seconds | Degraded indicator; attempt recovery |
| Either heartbeat OR raw audio independently stale for 5 seconds | Audible and visible parent connection/audio alarm; even if the other channel remains healthy |
| Noise gate closed, genuine frames and capture healthy | Continue monitoring; indicate background sound reduction; no disconnect alarm |
| Capture error, privacy silencing or explicit unhealthy status | Immediate parent fault indication and warning |
| Playback fails, is interrupted or cannot progress | Parent audio-output warning; attempt recovery |
| Baby battery below 20% / 10% | Low / critical battery alerts |
| Baby external power removed | Immediate state update and unplug alert by default when configured as plugged-in use |
| Baby charging state changes | Update promptly; warn if charge is falling while plugged but not charging |
| Parent low battery | Local warning separate from baby power warnings |
| Wi-Fi returns | Rediscover, authenticate and resume automatically if services remain alive |
| Recovery | Clear alarm only after stable healthy capture and playback for 3 seconds |

Use a monotonic clock for all deadlines. These values are tunable engineering targets, not a safety guarantee. Reconnect immediately, then after 1, 2, 4 and 8 seconds, capped at 10 seconds with jitter. Avoid busy loops and alert spam. Cancel reconnects on explicit Stop. Disconnected parent must keep its own watchdog active while waiting for recovery.

Handle intended stopping differently: parent Stop ends monitoring without a loss alarm and makes that state obvious; baby Stop unexpectedly received while parent intends to monitor causes a warning. A baby device with no receiver should display `Waiting for parent`, never imply someone is listening. Detect duplicate sessions safely.

The alarm must not depend on receiving a message from the baby. Use an audible local system alert plus vibration (when supported), an ongoing warning notification and prominent error screen. Test notification channels, media/alarm volume, DND and selected output route. Allow temporary acknowledgement/snoozing, with an explicit visible countdown and re-alert if the condition persists; no indefinite suppression of critical warnings. Prefer documented alert APIs, existing system alert tones and user settings; do not force override DND or claim that alerts always break through it.

## 10. Android background operation

Review official Android documentation for each supported API range before implementation.

Baby:

- Request `RECORD_AUDIO` in UI.
- Declare foreground-service type `microphone` and the relevant foreground-service permissions including `FOREGROUND_SERVICE_MICROPHONE` on applicable API levels.
- Start the service from a visible activity in response to Start; call startForeground promptly within the platform deadline before capture work. Newer Android releases enforce while-in-use microphone permissions when creating the service.
- Persistent notification: microphone active / waiting / connected plus a Stop action.

Parent:

- Use a foreground service of type `mediaPlayback` for the ongoing live listening session, with corresponding permission on applicable API levels.
- Persistent notification: connection state, mute/volume status where appropriate, and Stop.
- A separate high-importance warning channel for monitoring failures. Request POST_NOTIFICATIONS on Android 13+ and explain if denied or channels are silenced. Do not show setup as passed if alarms cannot be delivered by the intended path.

Both:

- Manifest entries as appropriate: INTERNET, ACCESS_NETWORK_STATE, foreground-service permissions, WAKE_LOCK if needed, VIBRATE, local-network permission on applicable versions, optional multicast-state permission. Camera only if optional QR scanning is implemented; do not request background camera, storage, location or contacts access by default.
- Use partial wake locks only while actively monitoring or in justified recovery periods if tests show the need; release all locks, audio resources, receivers, NSD callbacks, sockets, and jobs on stop/error. Avoid permanent high-performance Wi-Fi locks; assess version support and battery impact.
- Test default battery optimisation first. Provide a diagnostics link to Android battery settings if the OEM suspends monitoring. Do not automatically request broad battery-optimisation exemption; explain why the user might choose a setting on their own device.
- Handle lock screen, app switching, process lifecycle, audio focus interruptions, network changes, permission revocation and OEM background restrictions.
- Never promise automatic microphone restart after reboot, force-stop or service/process death. Resume only where platform rules permit; otherwise require the user to reopen the app and explicitly start. Do not implement hidden boot-time microphone recording.
- A parent OS force-stop, crash, power loss or suspension can prevent its alarm from sounding. Explain this plainly during setup and in README. The app cannot guarantee an alarm from a process that is not running.

## 11. Visual design system and UX requirements

Implement a calm, minimal product with the provisional app name **Local Baby Monitor**. It is a practical tool for tired parents: healthy/fault status, live listening and power state must be understandable at a glance, including at night. No imagery, advertising, decorative dashboard metrics, gradients or unnecessary headings. Use native Compose Material 3 components and consistent iconography. Implement reusable theme and components, not independent per-screen styling; document them in `docs/DESIGN_SYSTEM.md`.

### 11.1 Colour and themes

Use explicit semantic theme tokens. Support system theme, Light, and Dark/Night; Dark is a low-glare alternative with restrained illumination, not a dimming of critical alerts. Do not use dynamic wallpaper colours to redefine semantic health states unless their meaning and contrast remain intact.

| Token | Light | Dark | Purpose |
|---|---|---|---|
| Background | #F6F8FB | #101722 | Full screen |
| Surface | #FFFFFF | #182333 | Cards, sheets |
| Surface elevated | #E9EEF4 | #223044 | Secondary panels |
| Text primary | #172435 | #F1F4F8 | Main text/status |
| Text secondary | #48586A | #BDCBD8 | Labels/details |
| Primary | #315D91 | #9BC9FA | Neutral actions, links |
| On primary | #FFFFFF | #101722 | Filled action text |
| Healthy | #17643A | #8CD8AD | Active/live status |
| Warning | #875500 | #FFD18B | Degraded, low battery |
| Critical | #B4232D | #FF9B9D | Lost monitoring, critical fault |
| Outline | #66788D | #778AA1 | Meaningful boundaries |
| Inactive | #48586A | #BDCBD8 | Stopped/idle state |

Semantic colours are for status text/icons/borders on surfaces; avoid using them as solid backgrounds without appropriate contrasting foreground tokens. Verify contrast of actual rendered combinations against WCAG AA (at least 4.5:1 for normal text, 3:1 for large text and meaningful controls); adjust the actual tokens if needed. Never communicate state by colour alone. Critical alerts get text, icon, vibration/audible feedback where available, and high contrast in either theme. Do not flash or make the whole screen bright red.

### 11.2 Typography, spacing and shape

- Native Android sans-serif (Roboto/system); support user font scaling. No remote font downloads.
- Status title 28sp semibold; screen titles 24sp semibold; section titles 18sp medium; body and action text 16sp; secondary details 14sp. Diagnostics metadata can be 12sp only if legible and nonessential. Avoid tiny decorative text.
- Base spacing scale 4, 8, 12, 16, 24 and 32dp. Screen horizontal padding 16dp; cards 16dp internal; 12dp gap between cards; one logical column on phones and a centered ~560dp maximum-width content column on larger screens.
- Card radius 16dp, controls 12dp, no ornate shadows or heavy outlines. Minimum 48dp touch targets; primary actions normally at least 52dp high. Use standard system bar/inset handling and scrolling at large font sizes.
- Use familiar icons: microphone, speaker, Wi-Fi, battery/charging, warning, link, settings, play, stop. Always label consequential actions; decorative icons have no redundant accessibility description.

### 11.3 Component inventory

| Component | Behaviour |
|---|---|
| MonitorStatusBanner | Large icon + state label + one useful explanation, optional retry/diagnostic action; critical state replaces healthy content immediately. |
| PowerStatusRow | Battery icon, percentage, explicit “Charging / Full / On battery / Plugged, not charging / Unknown”, AC/USB/wireless where known, warning when relevant. Stale values marked as last known. |
| AudioLevelMeter | Raw level with threshold and optional baseline markers; labels include dBFS; animation is restrained. Show gate state separately, no decorative waveform history. |
| ListeningModeChip | Continuous, Fixed gate or Adaptive gate; persistent visible label; one-tap Listen unfiltered when gated. |
| PrimaryButton | One main task per screen (Start monitoring/Pair). Filled primary colour with high contrast. |
| SecondaryButton | Test alarm, diagnostics, calibrate or change mode. Text/outlined style. |
| StopButton | Clearly labelled and visually separated from frequent controls; confirm if ending active monitoring; never hide stopped status. |
| AlertCard | Explicit fault, consequence and action (e.g. “Connection lost — baby audio is unavailable. Reconnecting…”). Acknowledgement does not clear unresolved fault; show snooze countdown. |
| PermissionCheckRow | Pass/warning/fail icon, explanation, and actionable system settings/test. Never mark unchecked as passed. |
| CalibrationPanel | Quiet-condition instruction, elapsed progress, measured baseline/margin, Accept/Cancel/Recalibrate; live listening remains available. |
| SettingsRow | Text label, current value and relevant control. Numeric slider has accessible label, current value, range and reset. |

Use text and icons together. Status UI observes the same service state as notifications; it must not optimistically show success before audio, playback and heartbeat validation. No “all safe” wording.

### 11.4 Screen hierarchy and wireframes

The following are schematic layouts, not mandatory pixel-perfect screenshots. Prioritise the top state banner; put technical details behind Diagnostics. Avoid tab-heavy navigation; Android Back and a simple app bar suffice. All visible controls must be functional.

**Home / role selection**

```text
┌────────────────────────────────┐
│ Local Baby Monitor       [⚙]  │
│                                │
│ [ microphone ] Baby device    │
│ Send sound from this phone     │
│                                │
│ [ speaker ]    Parent device  │
│ Listen on this phone           │
│                                │
│ Previously paired: Bedroom    │
│ [Continue as parent]          │
└────────────────────────────────┘
```

Use the recent device shortcut only if a real paired device exists; otherwise show the two role choices alone. The parent chooses a discovered/paired device, with manual address or pairing string fallback. The baby shows a QR/string during a deliberate pairing session, with expiry countdown, Cancel and paired-parent management. Acknowledgement of pairing is not monitoring. USB setup help links to the README instructions, not a LAN debug toggle.

**Baby device (active)**

```text
┌────────────────────────────────┐
│ Baby device              [⚙]  │
│ ✓ Parent connected            │
│ Microphone active              │
│ Raw mic level      ▂▂▅▆▃       │
│ Battery 82% · USB charging     │
│ Paired with: Parent phone      │
│                                │
│ [Diagnostics]                 │
│                                │
│ [Stop monitoring]             │
└────────────────────────────────┘
```

If no authenticated parent is listening, distinguish Waiting for parent from connected. A microphone error replaces the healthy banner. Present pair/revoke in management settings, not as a casual tap during monitoring. No requirement to leave the screen illuminated; persistent notification indicates service state.

**Parent device (live)**

```text
┌────────────────────────────────┐
│ Bedroom                  [⚙]  │
│ ✓ Monitoring                  │
│ Live audio · Audio received now│
│                                │
│ Baby battery 82% · Charging    │
│ Speaker · Phone                │
│ Volume   ━━━━━━━━━●━━          │
│                                │
│ Raw sound level   ▂▂▆▅▂       │
│ Mode: Continuous         [Edit]│
│                                │
│ [Test alarm]                  │
│ [Stop monitoring]             │
└────────────────────────────────┘
```

On narrow screens prioritise state, live sound and baby battery before settings. For gated mode, prominently show current mode and “Reducing background sound” or “Passing sound”, threshold/baseline markings, plus an easy **Listen unfiltered** control. Keep the raw sound-level meter independent of attenuation. Show gated-mode intentional latency in the audio settings. Do not show the raw data as a medical metric.

**Parent device (connection fault)**

```text
┌────────────────────────────────┐
│ Bedroom                  [⚙]  │
│ ! Connection lost             │
│ Baby audio is unavailable.     │
│ Reconnecting…                  │
│ Last audio: 7 s ago            │
│                                │
│ Baby battery: 82% (last known) │
│ [Acknowledge for 30 s]         │
│ [Retry now]                   │
│                                │
│ [Stop monitoring]             │
└────────────────────────────────┘
```

Keep failure topmost (also on notification/lock screen as permitted). Use distinct text for “Microphone unavailable”, “Playback interrupted”, “No heartbeat”, and “Reconnecting”; state the effect on listening. If the app is acknowledging an alert, retain the fault and show timed re-alert. Restore healthy display only following the watchdog recovery criteria.

**Audio settings and calibration**

```text
┌────────────────────────────────┐
│ Audio settings                 │
│ Listening mode                 │
│ (●) Continuous                 │
│ ( ) Fixed noise gate           │
│ ( ) Adaptive noise gate        │
│                                │
│ Raw level    ▂▂▅▆▂            │
│ Threshold    -45 dBFS          │
│ [Adjust slider]                │
│ Ambient baseline  -53 dBFS     │
│ Threshold margin   +8 dB       │
│ [Calibrate room noise]         │
│                                │
│ Gate hold   2 s                │
│ Pre-buffer  1 s · adds delay   │
│ [Listen unfiltered]            │
└────────────────────────────────┘
```

Only display controls meaningful to the selected mode. A separate optional noise-reduction toggle is shown only when implemented and tested. If continuous mode is selected, hide gate settings or present them in a clearly labelled expandable section. While calibrating, show progress and an explicit cancel action; retain live sound.

**Setup, notifications and diagnostics**

First-run checklist: permissions; same Wi-Fi; authenticated pairing; intended output route; audible live sound; test alarm; deliberately disconnect baby Wi-Fi and confirm parent warning; reconnect; test with both screens locked. Readiness is contingent on actual checks. Show unresolved issues, not an unconditional “ready” badge. Display the limitation that a stopped/suspended parent may not alert. Notification banners mirror monitor states, with a Stop action and an appropriate warning notification channel; never show secrets. Settings groups: Listening, Alerts and power, Paired device, Appearance, Diagnostics. Diagnostics: recent heartbeat/audio age, connection/RTT, battery telemetry freshness, audio route, capture and playback health, permission status, buffer/drop counts and optional local log export without audio or secrets.

### 11.5 Accessibility and night use

Support system font scaling, TalkBack, meaningful Compose semantics, non-colour labels, accessible sliders, high contrast, and appropriate haptic feedback. Avoid continuous screen-reader announcements for rapidly changing meters; announce major monitored-state changes. Do not depend on visual cues for connection-loss alarms. Do not force DND overrides or keep the screen awake as a substitute for foreground monitoring. Test dark mode with a locked/low-brightness device and ensure alarm Test is accessible. Review every screen at narrow width and 200% font scaling, with long localised strings. Default to English strings in resources with localisation-ready design; no hardcoded text in composables.

### 11.6 Design acceptance

Provide Compose previews for light/dark and healthy, waiting, degraded, disconnected, capture-fault, playback-fault, low-battery, and gated states, plus setup and calibration. Implement screenshot or UI tests as appropriate. Inspect the render at phone size and large text. Confirm no clipped labels, overlapping controls, colour-only warnings, fake meter activity, or inaccessible Stop/Test alarm. Distinguish stale power data from measured live data. Prefer consistent status components and replace redundant UI copy with actionable labels.

## 12. Privacy and deployment

- Audio is transient: no recording, files, cloud storage or remote logging, and no clipboard use for audio.
- Logs retain only minimal diagnostic metadata (state transitions, timestamps, error codes, frame counts; never credentials or PCM).
- No external network destinations, analytics calls, accounts, HTTP APIs or ads. Document that INTERNET permission is required for local sockets.
- Keep APK build instructions suitable for Linux: use Gradle wrapper, `adb install -r`, launch app and start each role manually. Include the optional USB provisioning/debug variant and script, scrcpy setup guidance, USB authorisation prerequisites, and verification instructions; never weaken the release app for headless use.
- Include a debug APK for development, a release build configuration and guidance for generating/storing the user's own signing key. Never commit signing keys/passwords or build artifacts containing secrets.
- Build reproducibly where practical. Document all SDK/JDK prerequisites and offline runtime behaviour.

## 13. Testing and acceptance criteria

Provide automated unit tests for frame codec (malformed/truncated/oversized frames), endian conversion, RMS/levels, fixed and adaptive gate logic, pre-roll continuity/latency, baseline drift/outliers, pairing token expiry/replay, USB request validation and production exclusion, credential validation, independent heartbeat/audio/watchdog deadlines, reconnect backoff, power-state transitions, alert acknowledgement/recovery, stale buffers and resource cleanup. Use injectable clocks and fake transports/audio engines.

Provide instrumented tests for service lifecycle, permissions, pairing UI and basic audio path as supported. A real-device test plan is mandatory because emulator results cannot establish microphone sensitivity, screen-off endurance, OEM restrictions or actual alarm audibility.

| Test | Pass criterion |
|---|---|
| Fresh install on two phones | Setup, pairing and audio work without account or SIM |
| WAN disconnected | Both phones monitor successfully over Wi-Fi |
| Normal audio | Audible live microphone feed; target under 300 ms measured on healthy LAN |
| Quiet room | Continuous health; silence does not generate false disconnect alarm |
| Heartbeat with baby power telemetry | Parent receives increasing heartbeat and fresh battery/source/state at least every second while raw audio is quiet; power changes reported promptly |
| Stalled heartbeat while audio continues | Parent independently detects/report heartbeat loss within target |
| Fixed gate / quiet sound | Gate respects threshold, attenuates only listening output, shows raw level, never suppresses health alerts; one-tap unfiltered listening works |
| Fan/white noise during calibration | Manual baseline is robust; clear threshold/margin shown; reject unstable calibration |
| Adaptive mode and sustained loud sound | Baseline freezes and does not learn sustained events as background; short/quiet sounds and limits reviewed |
| Gate onset pre-roll | Beginning of above-threshold events remains audible; bounded intentional delay; no stale replay after reconnect |
| Noise-reduction unsupported/fails | Feature shows unavailable or returns to unfiltered listening; alerts remain unaffected |
| Lock both screens | Audio and monitoring remain active |
| Disable baby Wi-Fi / airplane mode | Parent audibly warns within 5 seconds of loss under tested conditions |
| Enable Wi-Fi again / change DHCP address | Parent reconnects, flushes stale audio and shows recovery |
| Kill/stall baby audio capture while TLS stays alive | Parent warns; heartbeats cannot mask failure |
| Microphone permission or privacy toggle | Capture fault reported when detectable; no false healthy status |
| Incoming call/audio focus loss/muted output | Parent presents detectable interruption/output warning |
| Turn off baby phone or force-stop app | Parent detects loss; no claim that baby restarts itself |
| Force-stop parent or switch off parent phone | Document that no parent alarm can be guaranteed |
| Incorrect pin, secret, token, expired token, replay | Rejected before audio; legitimate session unaffected |
| Packet loss/congestion | Bounded memory and latency; degrade/reconnect rather than play growing backlog |
| Battery low, unplug, route change | Relevant fresh state updates and configured warnings; 20%/10% thresholds, cable removal/replug, charging/full/plugged-not-charging/unknown distinguishable |
| USB provisioning on authorised broken-screen phone | Configure, get pairing string, pair and start if permitted; monitor continues after USB disconnect; clear failures when locked or permissions denied |
| USB provisioning in production/unauthorised device | No privileged request handling, token disclosure or capture; release build not debuggable |
| Night mode and accessibility | Light/dark, narrow phone and large fonts render every state legibly; alarm and unfiltered bypass controls accessible |
| Screen-off endurance | Test at least 8 hours on the actual device pair; note battery drain, thermal behaviour, outages and alarm delays |
| UI rotation/return/stop | Status consistent; no duplicate services; all resources released on Stop |

Also test across the minimum supported Android version and a current Android device, including a manufacturer with aggressive background restrictions if available. Measure CPU, memory, battery and thermal health with Android tooling; record observations in test report. Repeat disconnect tests when the parent screen is locked, and with an intended DND/volume configuration.

Safety/setup guidance: keep the phone and charging cable out of the cot and the child's reach; keep it ventilated on a stable surface. Do not use a damaged, swollen or overheating battery. Do not rely on an unvalidated homemade monitor as the sole means of supervision or as a medical/safety alarm. A powered-off/suspended parent, muted sound, blocked notifications or OS failure can prevent warnings. Consider retaining a standalone baby monitor until the real-device reliability tests pass.

## 14. Implementation milestones

1. Project scaffold, documented decisions, simple role UI, tests for models.
2. AudioRecord and AudioTrack pipelines, local test harness, frame codec.
3. TLS/Keystore identity, pairing and credential lifecycle, authenticated integration tests; restricted USB/debug provisioning and CLI.
4. Direct LAN session and DNS-SD discovery, manual endpoint fallback.
5. Foreground services, notifications, network lifecycle, background/lock-screen operation.
6. Independent heartbeat, raw capture, network and playback watchdogs; reconnection, bounded buffers, power telemetry and alarm tests.
7. Fixed gate, adaptive baseline calibration, in-memory pre-buffer and optional tested noise reduction; independent unfiltered activity detection and bypass.
8. Implement the design system and all UI/settings, setup checks, notifications and accessible light/dark state previews.
9. Security review, physical-device test plan, endurance tests, performance tuning, APKs and documentation.

At every milestone run the available Gradle checks. Keep incomplete work explicitly marked. Do not distribute an insecure temporary build that streams unauthenticated microphone audio.

## 15. Final deliverables and definition of done

Return:

- Complete Android Kotlin project with Gradle wrapper and pinned dependency versions.
- Buildable debug APK and release-build instructions; USB provisioning/debug APK variant and Linux provisioning script, with the normal release variant free of provisioning/debug access.
- README: installation, role selection, pairing, usage, troubleshooting, battery/permissions and limitations.
- Architecture, protocol, security, test-plan, USB provisioning and visual-design-system documentation; Compose previews and verified light/dark layouts.
- Automated tests, their results and a real-device validation report (or precise list of tests still requiring physical phones).
- Short summary of design decisions, remaining limitations and any deviations from this specification.

At minimum, demonstrate that the code compiles and automated tests pass, and verify an APK can be installed where an Android test environment is available. Suggested Gradle tasks: `./gradlew assembleDebug testDebugUnitTest lintDebug`, plus `./gradlew connectedDebugAndroidTest` when a device/emulator is available. Never invent passing test results.

Do not call the product ready for unattended use until the actual two phones have passed the lock-screen, disconnection/alarm, and endurance checks.

## 16. Android official references

Review these before coding and whenever target SDK behaviour changes:

- [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types)
- [Foreground service startup restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)
- [Notification runtime permission](https://developer.android.com/develop/ui/views/notifications/notification-permission)
- [AudioRecord](https://developer.android.com/reference/android/media/AudioRecord)
- [AudioTrack](https://developer.android.com/reference/android/media/AudioTrack)
- [Audio focus](https://developer.android.com/media/optimize/audio-focus)
- [Sharing audio input](https://developer.android.com/media/platform/sharing-audio-input)
- [NsdManager](https://developer.android.com/reference/android/net/nsd/NsdManager)
- [Local network protection and permissions](https://developer.android.com/privacy-and-security/local-network-permission)
- [Android Keystore](https://developer.android.com/privacy-and-security/keystore)
- [Android Debug Bridge (ADB)](https://developer.android.com/tools/adb)
- [scrcpy project](https://github.com/Genymobile/scrcpy)
- [Monitor battery level and charging state](https://developer.android.com/training/monitoring-device-state/battery-monitoring)
- [BatteryManager](https://developer.android.com/reference/android/os/BatteryManager)
- [Android NoiseSuppressor — optional, device-dependent](https://developer.android.com/reference/android/media/audiofx/NoiseSuppressor)
- [Wake locks](https://developer.android.com/develop/background-work/background-tasks/awake/wakelock)
- [Doze and App Standby](https://developer.android.com/training/monitoring-device-state/doze-standby)

**End of specification.**
