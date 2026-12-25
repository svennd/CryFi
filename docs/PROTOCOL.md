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
