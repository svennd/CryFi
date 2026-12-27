# Listening and sound activation

Continuous sends incoming room audio straight to normal playback. Sound activated (VOX) keeps capture, authenticated transport, raw level measurement, heartbeat and power reporting running. It changes only the parent playback path. The default is Continuous. No denoiser or cry classifier is used.

## Detector

Each 20 ms frame contains 320 mono PCM16 samples. Higher sensitivity lowers the fixed threshold from −20 towards −65 dBFS, or the automatic margin from 15 towards 3 dB. Defaults are −45 dBFS and 8 dB. A sound normally needs 140 ms above threshold. A short peak can open early if it exceeds the threshold by at least 12 dB, exceeds frame RMS by 6 dB and the RMS reaches at least threshold minus 6 dB. These are engineering defaults. A quiet voice may be missed and a door closing may trigger playback.

When open, sound within 4 dB below threshold refreshes the hold. The default hold is two seconds beyond delayed playback of the last qualifying frame. Gain ramps over 160 samples. Closed output starts at zero gain. Advanced audio settings allow partial attenuation instead.

## Calibration

Automatic adjustment uses an explicitly approved background measurement. Calibration switches to Continuous for 1,000 raw frames, about 20 seconds. The 20th percentile limits the effect of brief loud peaks. A floor at or below −95 dBFS, above −30 dBFS, or a gap above 8 dB between the 20th and 75th percentiles fails validation. Choose a quiet time because a sustained sound can look like stable background. Review before enabling. The approved baseline stays frozen, so drift is zero. Its sum with the margin is clamped to the fixed threshold range.

Old fixed settings map to VOX without automatic adjustment. Old adaptive settings require a stored baseline in range. Invalid automatic settings and unreadable options produce a warning and unfiltered playback. The new format is saved with the next preference edit.

## Delay and fault handling

With the default one-second onset buffer the gate retains 50 frames, about 32 KB of sample data, only in memory. Look-ahead opens the delayed path before the sound arrives at the speaker. Advanced audio allows 260–1,000 ms or no delay. Disabling it can cut off onsets. Switching back to Continuous discards the delayed frames and flushes the previous output track. The normal playback queue primes 15 frames (300 ms). After a stall up to 25 more can wait (500 ms). Older frames are skipped. An underrun, skipped audio or a changed output route restarts playback without ending the connection. Reconnect starts a new detector and queue.

Quiet output still writes frames derived from actual received samples and checks AudioTrack progress. Capture sequence, raw frame age, heartbeat age and speaker progress are measured separately. Filter failure requests Continuous and displays a warning. Connection, microphone and playback failure notifications use separate Android alarm channels. An alarm starts after three minutes without live sound by default and repeats every minute. Playback faults such as a phone call are retried every second without dropping the connection. A changing fault uses its new channel on the next repeat to avoid cutting the current sound short. Recovery verification retains the last failure channel. The optional restored notification requires a cleared alarm and stable live playback. Actual audibility depends on system settings, routing and scheduling. See the [validation plan](TEST_PLAN.md).
