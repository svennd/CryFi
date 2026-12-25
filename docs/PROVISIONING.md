# Optional USB setup

Use the ordinary UI on a working cracked screen. For an already authorized USB debugging connection, an installed scrcpy can mirror the phone with `scrcpy -s SERIAL`. Unlock normally and grant permissions on the device. Never bypass Android authorization or lock-screen prompts.

The separate provisioning build has package ID `be.localbabymonitor.provisioning`. It has its own identity, credentials and permissions. Install it only on a trusted test phone. The ordinary parent APK can pair with it.

```sh
.tools/platform-tools/adb devices -l
.tools/platform-tools/adb -s SERIAL install -r app/build/outputs/apk/provisioning/app-provisioning.apk
tools/provision-baby.sh --serial SERIAL status
tools/provision-baby.sh --serial SERIAL configure --role baby
tools/provision-baby.sh --serial SERIAL pair
tools/provision-baby.sh --serial SERIAL start
tools/provision-baby.sh --serial SERIAL diagnostics
tools/provision-baby.sh --serial SERIAL stop
```

Replace SERIAL explicitly. Complete normal Wi-Fi setup, permission grants and unlock before pairing. The phone must permit launching the visible activity. Pair can be repeated to add parents, up to four, while the baby service is stopped. Pair prints sensitive one-use material to the terminal. Use a private terminal without logging or screen sharing and clear scrollback. The parent accepts only QR codes. Scan the one on the baby phone. If its screen is unreadable, draw the code in your terminal by adding `| qrencode -t ansiutf8` to the pair command, with [qrencode](https://fukuchi.org/works/qrencode/) installed. Pair before starting. Confirm status and live playback before unplugging. Stop and use the UI for explicit removal. Reboot or force-stop can require another visible Start.

The script accepts authorized USB transports only. It writes one versioned, time-limited, nonce-tagged request through run-as. The resumed activity checks the lock state and command. Pairing results are removed on retrieval, with a timed cleanup while the process runs and stale cleanup on resume. An abrupt process kill can leave expired private files. A trusted debugging host can access a debuggable app's private data. Disable debugging when no longer needed.

The ordinary debug and unsigned release APKs exclude the USB parser and file handler. Run `python3 tools/check-apks.py` after assembling all variants. This static check cannot establish device authorization or foreground-start behavior.
