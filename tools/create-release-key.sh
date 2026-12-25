#!/usr/bin/env bash
# Run interactively on the trusted Bazzite host. Never run this in CI.
set -euo pipefail
umask 077
dir="$HOME/.local/share/cryfi-signing"
key="$dir/cryfi-release.p12"
if [[ -e "$key" || -L "$key" ]]; then
    echo "Refusing to overwrite $key" >&2
    exit 1
fi
mkdir -p "$dir"
podman start babyphone-build >/dev/null
tmp=$(podman exec babyphone-build mktemp -d /dev/shm/cryfi.XXXXXXXX)
trap 'podman exec babyphone-build rm -f -- "$tmp/key.p12"; podman exec babyphone-build rmdir -- "$tmp"' EXIT

echo 'Choose a unique, long password and save it in your password manager.'
echo 'Use printable ASCII for PKCS12 compatibility. Input stays hidden.'
podman exec -it babyphone-build keytool -genkeypair -storetype PKCS12 \
    -keystore "$tmp/key.p12" -alias cryfi -keyalg RSA -keysize 4096 \
    -validity 36500 -dname "CN=CryFi Android Release"
# Copy only a completed keystore. Refuse concurrent overwrites.
set -C
podman exec babyphone-build cat "$tmp/key.p12" > "$key"
test -s "$key"
echo "Saved $key. Back it up encrypted, separately from its password."
echo 'Re-enter the password to see the SHA-256 certificate fingerprint.'
podman exec -it babyphone-build keytool -list -keystore "$tmp/key.p12" -alias cryfi
