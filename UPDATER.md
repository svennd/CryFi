# CryFi in-app updates

CryFi can update itself from GitHub Releases, without Google Play. Updates are always started by the user and never run during monitoring. [Obtainium](README.md#privacy-and-updates) remains supported and uses the same releases.

## User experience

**Settings → Check for updates** is available on both baby and parent phones.

1. The first tap looks up the latest release. The row shows either that the installed version is up to date or that a newer version is available.
2. The second tap downloads the APK and shows progress, then opens the Android installer.
3. Android asks for permission to install unknown apps if CryFi does not have it, then asks for confirmation.

If the user cancels the installer, the row stays on **Install update** until they leave Settings. If a check or download fails, the row shows an error and can be tapped again. The installed app is unaffected.

## Distribution

The [Android workflow](.github/workflows/android.yml) publishes a signed universal APK for each stable tag. See [the release guide](docs/RELEASING.md). There is no separate update manifest. The app depends on these conventions:

| What | Value |
| --- | --- |
| Latest release | `https://api.github.com/repos/svennd/CryFi/releases/latest`, field `tag_name` |
| Tag | `vMAJOR.MINOR.PATCH` |
| APK | `https://github.com/svennd/CryFi/releases/download/<tag>/CryFi-<tag>.apk` |
| Version code | major × 1,000,000 + minor × 1,000 + patch |

The version code formula exists in both [app/build.gradle.kts](app/build.gradle.kts) and `releaseCode` in [Update.kt](app/src/main/java/be/localbabymonitor/Update.kt). Change them together. Only a higher version code is offered, so downgrades are never suggested.

## Implementation

- [Update.kt](app/src/main/java/be/localbabymonitor/Update.kt) contains the check, download, APK check, installer launch and settings row.
- The manifest declares `REQUEST_INSTALL_PACKAGES` and a private `FileProvider`, limited to `updates/` in the app cache.
- The APK is downloaded over HTTPS to the app cache. Its package name and version code must match the expected release before the installer opens.
- Android enforces the signing key. An APK signed with a different key cannot replace CryFi.
- A failed or cancelled download is deleted. A completed APK stays in the cache until the next download replaces it or Android clears the cache.
- Debug and provisioning builds show a message instead of checking, because they use a different signing key.

## Monitoring safety

- While a monitoring session exists, including starting and reconnecting, tapping the row only asks the user to stop monitoring.
- Leaving Settings cancels a check or download. Monitoring is started from other screens, so the two do not overlap.
- Monitoring state is checked again before the installer opens.
- CryFi contacts GitHub only when the user taps the row. A network failure cannot prevent monitoring from starting.

## Testing

`UpdateTest` covers version codes and rejects unexpected tags. The build and lint pass. The full flow has not yet been tested on a phone.

Version 0.1.3 and earlier do not have this option, so they need one more update through Obtainium or by hand. A real in-app update can be tested from the first release that includes it to the next one.

- [ ] Update between two signed releases on Android 8 and on a current version. Settings and pairing survive.
- [ ] Install permission missing, denied and granted.
- [ ] Installation cancelled, then retried.
- [ ] Phone offline, and connection lost during a download.
- [ ] Row refuses to check, download or install while monitoring is active or reconnecting, on both roles.

## Not included

Automatic checks, update prompts, changelogs, a configurable update server, an extra checksum check, silent installation and forced updates.
