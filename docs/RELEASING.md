# Publishing CryFi for Obtainium

The [Android workflow](../.github/workflows/android.yml) builds on pushes and pull requests. Branch builds include a temporary debug APK and reports in Actions. The runner's development key can change between runs. Keep using the local development key for USB updates to existing debug installations.

A stable tag such as `v0.1.0` runs the same checks, then signs on a separate runner without a repository checkout. Only the publisher gets write permission. It creates a GitHub Release with one universal APK and its SHA-256 checksum. The provisioning APK stays out of the release. [Obtainium tracks the GitHub repository](https://wiki.obtainium.imranr.dev/deep_links/). **Settings → Check for updates** in CryFi reads the latest GitHub Release and downloads `CryFi-vX.Y.Z.apk`, so keep that file name and the version code formula.

## 1. Create your permanent signing key once

On this Bazzite machine, from the project directory, run the following command in an interactive terminal.

```bash
./tools/create-release-key.sh
```

The helper uses JDK 17 in the existing trusted `babyphone-build` container. Use a unique password from a password manager, ideally 24 or more random printable ASCII characters. Type it twice, then again to display the certificate fingerprint. Input is hidden. The file is stored on the host at `~/.local/share/cryfi-signing/cryfi-release.p12`. The alias is `cryfi`. The key and store use the same password. The certificate is valid for 100 years. The helper refuses to overwrite a key.

Keep two encrypted backups of the file in separate safe locations. Save the password separately. Record the public SHA-256 certificate fingerprint and check a restored copy before the first release. Losing the key or password prevents ordinary updates to existing installations. Anyone with both could sign malicious updates. Never paste either into chat, commit them or attach them to a release. See [Android app signing](https://developer.android.com/studio/publish/app-signing).

You can check the public fingerprint again with this command. It asks for the password.

```bash
openssl pkcs12 -in "$HOME/.local/share/cryfi-signing/cryfi-release.p12" -clcerts -nokeys |
  openssl x509 -noout -fingerprint -sha256
```

## 2. Configure GitHub once

Open [CryFi → Settings → Environments](https://github.com/svennd/CryFi/settings/environments). Create an environment named `release`. Under deployment branches and tags allow only selected **tags** matching `v*`. Protect release tags with a repository ruleset that limits who can create, move or delete them. Enable reviewer approval if available and review the exact tagged workflow before approving. Only tag trusted commits. GitHub Free supports [environment protection for public repositories](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments).

Set these values in that environment. Keep the two secrets out of ordinary repository variables.

| Type | Name | Value |
| --- | --- | --- |
| Secret | `RELEASE_KEYSTORE_BASE64` | Base64 of the entire .p12 file on one line |
| Secret | `RELEASE_KEYSTORE_PASSWORD` | The password you just created |
| Variable | `RELEASE_CERT_SHA256` | The 64 hex digits of the certificate fingerprint, with or without colons. Omit the label. |

On Bazzite, the following copies the encoded file to the Wayland clipboard without printing it. Base64 is reversible. Disable clipboard history and syncing first. Paste directly into the secret field, save it and clear the clipboard with `wl-copy --clear`.

```bash
base64 -w0 "$HOME/.local/share/cryfi-signing/cryfi-release.p12" | wl-copy
```

Alternatively, if you have GitHub CLI installed and authenticated, use these commands after creating the environment. The second command prompts privately. Set the public variable separately in the web interface.

```bash
base64 -w0 "$HOME/.local/share/cryfi-signing/cryfi-release.p12" |
  gh secret set RELEASE_KEYSTORE_BASE64 --env release --repo svennd/CryFi
gh secret set RELEASE_KEYSTORE_PASSWORD --env release --repo svennd/CryFi
```

## 3. Rebuild or publish

| Goal | GitHub action | Result |
| --- | --- | --- |
| Test the latest fix | [Android workflow](https://github.com/svennd/CryFi/actions/workflows/android.yml) → **Run workflow** → **main** → **Run workflow** | A fresh run with a downloadable debug artifact |
| Retry a transient failure | Open the failed run and choose **Re-run failed jobs** | Another attempt using the same commit and workflow |
| Publish an update for Obtainium | Push a new stable tag pointing at the tested commit | Build, sign and create a public release after any required approval |

Changing a version number alone cannot trigger a build. A tag names a specific commit. If the workflow was fixed on GitHub, a local checkout can still be behind it. Fetch the latest branch before tagging. Re-running a failed tag build reuses the old workflow. See [manual runs](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow) and [rerunning jobs](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/re-run-workflows-and-jobs).

### Publish a tested commit

Push your changes to GitHub. Wait for the branch build to pass and review the [physical-device acceptance plan](TEST_PLAN.md). Choose an unused version. The commands below use v0.1.2 as an example. Check that the printed commit matches the successful GitHub run before creating a tag.

```bash
git fetch origin main --tags
git log -1 --oneline origin/main
git tag --sort=-version:refname | head
```

```bash
git tag -a v0.1.2 origin/main -m "CryFi 0.1.2"
git push origin refs/tags/v0.1.2
```

Use strictly increasing `vMAJOR.MINOR.PATCH` tags without leading zeros or suffixes. Major is 0–2099, minor and patch are 0–999. Skip v0.0.0. Android versionCode is major × 1,000,000 + minor × 1,000 + patch. For example, v0.1.0 produces 1000 and v0.1.1 produces 1001. Never move a published tag. Fix mistakes with a higher version. Workflow dispatch tests the build without publishing.

Download both assets into the same folder and run `sha256sum --check CryFi-v0.1.2.apk.sha256`. Compare the signing certificate from `apksigner verify --print-certs CryFi-v0.1.2.apk` against your saved fingerprint. Test the first install and a later update through Obtainium on idle devices. A checksum detects file changes. The signing certificate establishes continuity across updates.
