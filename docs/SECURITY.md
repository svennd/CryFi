# Security review through milestone 7

The app trusts the two unlocked phones and whoever controls debugging on a development build. An untrusted LAN peer can disrupt discovery or exhaust a connection budget. Discovery supplies candidates only. A 96-bit random public ID identifies the advertisement. The client uses numeric addresses on the local Wi-Fi subnet and binds the socket to that network. The listener binds to one Wi-Fi address, preferring IPv4. An IPv6-only network requires a non-link-local address. No internet endpoint, recording directory or analytics service is configured.

## Pairing and storage

The unpaired parent requests camera permission only after a tap on Scan QR code. Camera frames stay in memory on the device. Only the decoded invitation enters the same validation and TLS flow as manual input. No camera access is required for monitoring.

The QR and text contain version, public ID, numeric IP, port, SHA-256 certificate pin and 256-bit random token. Anyone with this material during enrollment could become the parent. Share privately. The invitation expires after five minutes on the baby monotonic clock and is consumed on successful enrollment. The baby accepts up to four parents, each with separate credentials and its own invitation. It stores only a digest of each 16-byte parent ID and 32-byte random credential, plus an optional name, in one encrypted record. Records from single-parent versions are read as one parent and rewritten on the next change. Confirmed removal on the baby phone deletes that digest and closes the parent's active connection. Login and removal share a lock, so a removed parent cannot complete a concurrent login. The displayed pairing ID is a truncated hash of the digest and cannot be used to log in. A pending parent record supports regular authentication after a lost acknowledgement.

The EC P-256 signing key stays in Android Keystore. Its local certificate lasts approximately ten years. [Android Keystore TLS digest guidance](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder#setDigests(java.lang.String...)) informs the key authorizations. The parent checks certificate validity, EC public key, exact SHA-256 pin and self-signature inside the TLS trust callback. No global trust or hostname settings change. TLS 1.2 and 1.3 are allowed where supported. The pin identifies the device independently of its IP. Expiration, key invalidation or a changed identity requires removing credentials and re-pairing. Clearing app data removes all settings and identity.

AES-GCM uses a Keystore key, provider-generated IV per write, and the record name as authenticated data. Files reside under noBackupFilesDir. Settings use DataStore. Keep debug signing keys private. The provisioning variant also exposes short-lived results to a trusted debugging host as described in [USB setup](PROVISIONING.md).

## Evidence and limits

The JVM loopback test uses an ephemeral EC key and real TLS sockets. It checks bad pins, token replay, incorrect credentials and success. Device-specific Conscrypt, Keystore, permissions and device transfer remain untested. Lint flags the custom trust manager for review. Review again before release or any protocol change. A compromised device, malicious debugging host or denial of service is outside the confidentiality guarantee. No external security audit has been performed.

The Android runtime dependencies AndroidX, Kotlin, coroutines and ZXing use Apache License 2.0. ZXing Core 3.5.3 generates and decodes QR codes locally. AndroidX DataStore Preferences 1.1.7 stores nonsecret listening options. Version pins are in app/build.gradle.kts. Generate third-party notices before distribution.
