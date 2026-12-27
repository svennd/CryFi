# Version 1 audio frame

The local test uses only the AUDIO codec. No listener or network session exists yet. Future network callers must authenticate and negotiate version 1 inside pinned TLS before using this codec. Control messages and authentication layouts remain pending and must be specified before their implementation.

| Byte offset | Encoding | Meaning |
| --- | --- | --- |
| 0 | uint8 | AUDIO type 3 |
| 1 | uint8 | Reserved flags, zero |
| 2 | uint32 BE | Payload length exactly 656, excluding six header bytes |
| 6 | uint64 BE | Session sequence starting at zero |
| 14 | uint64 BE | Sender elapsed realtime in nanoseconds at frame completion |
| 22 | 320 signed int16 LE | Mono PCM at 16 kHz, 20 ms |

Each frame totals 662 bytes. Kotlin Long holds the raw 64 bits. Compare timestamps only within the sender clock domain. A short frame, unexpected type, nonzero flags or any other length is fatal. Never attempt to resynchronize by scanning PCM. Callers must bound socket reads with deadlines.

## LAN session

Every control uses the same header as AUDIO. Fixed payload sizes below are mandatory. All integers use big endian. Close on errors without disclosing the credential failure reason.

1. Parent sends HELLO (1, one byte version 1), then PAIR (2, 32 token bytes followed by 16 parent ID bytes and 32 secret bytes) or AUTH (4, ID and secret only).
2. After validation the baby replies OK (5, eight random session bytes). PAIR closes here. AUTH starts the stream. Invalid credentials close the connection without OK.
3. Baby sends AUDIO and STATUS (6, 62 bytes). STATUS fields are session, heartbeat sequence, capture sequence (-1 for none), capture age ms, drop count (five int64), battery percent (-1 unknown), source (0 unknown, 1 unplugged, 2 AC, 3 USB, 4 wireless, 5 dock, 6 other), state (0 unknown, 1 charging, 2 full, 3 discharging, 4 plugged idle), capture state (0 starting, 1 healthy, 2 failed), RMS and peak in hundredths of dBFS (two int32), battery present (0 unknown, 1 yes, 2 no), health code and temperature in tenths Celsius (two int32, -1 and INT_MIN unknown), reserved zero byte.
4. Up to four parents may stream at once, with one session per pairing. A new login with the same credentials replaces the earlier session, so a parent can return at once after changing Wi-Fi. All sessions share one microphone capture. Each has its own session bytes, heartbeat numbers and AUDIO sequence starting at zero. A session that falls 250 frames (five seconds) behind is closed without affecting the others.
5. Either side may send PING (7, eight bytes of sender monotonic time) and must echo PONG (8, same eight bytes). STOP (9, one zero byte) and ERROR (10, one byte, 1 capture or 2 output) end a stream. EOF is also terminal.

The baby listens on TCP port 28765, or any free port if that is taken. Pairing uses a separate temporary port. A parent without a session listens on TCP port 28766, or any free port, so a baby behind a second router can open the connection. The roles inside TLS do not change: the baby is always the TLS server and the parent always sends HELLO first. Neither phone advertises the parent port. The parent closes a session when audio arrives five seconds later than the fastest delivery seen, allowing for clock drift.
