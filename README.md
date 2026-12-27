<p align="center">
  <img src="docs/cryfi.svg" alt="" width="76">
</p>
<h1 align="center">CryFi</h1>
<p align="center"><strong>Turn two Android phones into a local Wi-Fi baby monitor.</strong></p>
<p align="center">
  <a href="https://github.com/svennd/CryFi/actions/workflows/android.yml"><img src="https://github.com/svennd/CryFi/actions/workflows/android.yml/badge.svg?branch=main" alt="Android build on main"></a>
  <a href="https://github.com/svennd/CryFi/releases">Releases</a> ·
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22be.localbabymonitor%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fsvennd%2FCryFi%22%2C%22author%22%3A%22svennd%22%2C%22name%22%3A%22CryFi%22%7D">Add to Obtainium</a> ·
  <a href="docs/SETUP.md">Setup guide</a>
</p>

Give an old phone a second job. Leave it in the baby’s room and listen on the phone you carry. CryFi sends live audio directly between the two phones over encrypted Wi-Fi. It works without an internet connection, an account or a cloud service.

> [!WARNING]
> **CryFi is experimental.** We heard clear audio in two-phone tests, but also experienced dropouts. A stopped or suspended parent phone can miss alarms. Keep another way to check on your baby and never rely on CryFi alone.

<p align="center">
  <img src="docs/screens/13-parent-live.png" width="30%" alt="Continuous listening with live sound, and baby phone battery">
  <img src="docs/screens/15-parent-sound-activated-quiet.png" width="30%" alt="Night theme with sound activation waiting for sound">
  <img src="docs/screens/21-parent-connection-lost.png" width="30%" alt="Alarm asking the parent to check on the baby">
</p>
<p align="center"><em>Parent phone previews with simulated readings · <a href="docs/screens/README.md">See every screen</a></em></p>

## What you hear

**Continuous** plays everything the baby phone picks up. Start here to check that you can hear speech, even with both screens locked.

**Sound activated (VOX)** keeps the speaker quiet until a sound crosses your chosen threshold. The microphone keeps streaming, so CryFi can still check the connection during quiet periods. A one-second buffer helps preserve the start of a sound. Very quiet sounds can be missed. Tap **Continuous** to return to live audio.

## Get started

You need two phones running Android 8 or later on the same home network. Two Wi-Fi networks in one home usually work too, see [two Wi-Fi networks](docs/SETUP.md#two-wi-fi-networks). Up to four parent phones can listen to one baby phone. Guest networks that isolate devices can prevent pairing.

1. **Install the same build on both phones.** Look for the signed APK under [Releases](https://github.com/svennd/CryFi/releases). If no APK is available yet, follow the [build instructions](docs/SETUP.md).
2. **Choose a role on each phone.** Choose **Baby phone** in the room and **Parent phone** on the one you carry. Tapped the wrong one? Go back and choose again.
3. **Pair privately.** Tap **Show pairing code** on the baby phone. On the parent phone, tap **Scan QR code**. The coloured border shows how much of the five minutes is left. Allow the permissions each phone asks for. Keep the one-time code private.
4. **Tap Start monitoring on both phones.** Plug in the baby phone. Wait for **Monitoring** and check that you hear live sound. Until the first connection, the parent shows **Not listening yet** and does not sound connection alarms. A short sound confirms that listening has started.
5. **Test before use.** The parent phone asks whether you hear the baby phone and the alarm. Repeat the alarm test any time under **Settings → Alerts → Test alarm**. With both screens locked, turn off the baby phone’s Wi-Fi and verify that the parent alarms after three minutes. Reconnect and confirm audio resumes.

To add, name or remove parent phones, open **Settings → Device → Paired phones** on the baby phone. This also works while it is monitoring.

CryFi remembers each phone’s role and pairing. You start monitoring explicitly each time. Stop the parent first to avoid a connection-loss alarm.

## What happens if something goes wrong?

CryFi checks the connection, microphone stream and playback separately. Once connected, the parent phone shows any fault right away and keeps trying to get the sound back. The alarm starts after three minutes without sound and repeats every minute. You can change the delay under **Settings → Alerts → Alert sounds**, or silence the alarm for 10 minutes.

- **Settings → Alerts → Alert sounds** lets you choose and preview a different sound and vibration for each event, including low battery and charger removal.
- **Settings → Listening** lets you adjust sensitivity or calibrate the room with a fan running. Try speaking softly by the baby phone after adjusting it.
- **Settings → Checks and tests → Setup checks** helps you check permissions, volume, audio routing and Do Not Disturb.

## Privacy and updates

To update, stop monitoring and open **Settings → Check for updates** on each phone. CryFi contacts GitHub only when you use this option. The first time, Android asks you to allow CryFi to install apps, then confirms each update.

Audio stays on your local network. CryFi saves no recordings and includes no analytics. The parent camera is used only when you choose to scan a pairing code. [How pairing and encryption work](docs/SECURITY.md)

<details>
<summary>Install updates through Obtainium</summary>

Install [Obtainium](https://github.com/ImranR98/Obtainium/releases/latest), then [add CryFi](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22be.localbabymonitor%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fsvennd%2FCryFi%22%2C%22author%22%3A%22svennd%22%2C%22name%22%3A%22CryFi%22%7D) or paste `https://github.com/svennd/CryFi` into **Add app**. You can also scan this code from another screen. This QR code adds the app source to Obtainium. Use the private code on the baby phone for pairing.

<img src="docs/obtainium.png" width="180" alt="Add the CryFi repository to Obtainium">

Obtainium tracks signed GitHub releases. Android may ask you to confirm installation. Update both phones while monitoring is stopped.

**Switching from a debug build?** The release uses a different signing key. Uninstalling the debug app clears pairing and settings, so plan to pair again. Subsequent releases signed with the same key can update in place.

</details>

## Build and contribute

CryFi is built with Kotlin and Jetpack Compose. With JDK 17, Android SDK Platform 37.0 and Build Tools 36.0.0 installed, run the following from the repository root.

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions also builds and tests each push. For a fresh build of the latest code, open [Android Actions](https://github.com/svennd/CryFi/actions/workflows/android.yml), choose **Run workflow** and select **main**.

[Setup and troubleshooting](docs/SETUP.md) · [Release guide](docs/RELEASING.md) · [Audio](docs/AUDIO.md) · [Protocol](docs/PROTOCOL.md) · [USB provisioning](docs/PROVISIONING.md) · [Test results and remaining checks](docs/TEST_PLAN.md)
