#!/usr/bin/env bash
set -euo pipefail
usage() { echo "Usage: $0 --serial SERIAL {status|diagnostics|configure --role baby|pair|start|stop}" >&2; exit 2; }
[[ $# -ge 3 && $1 == --serial && $2 =~ ^[a-zA-Z0-9._-]+$ ]] || usage
serial=$2
command=$3
case "$command" in
  configure) [[ $# == 5 && $4 == --role && $5 == baby ]] || usage ;;
  status|diagnostics|start|stop|pair) [[ $# == 3 ]] || usage ;;
  *) usage ;;
esac
adb="$(dirname "$0")/../.tools/platform-tools/adb"
[[ -x $adb ]] || adb=adb
"$adb" devices -l | awk -v id="$serial" '$1==id && $2=="device" && / usb:/ { found=1 } END { exit !found }' ||
  { echo "Connect an authorized USB device. Check adb devices -l." >&2; exit 1; }
device() { "$adb" -s "$serial" "$@"; }
pkg=be.localbabymonitor.provisioning
private() { device shell -T "run-as $pkg sh -c '$1'"; }
private 'mkdir -p no_backup' || { echo "Install the provisioning APK first." >&2; exit 1; }
nonce=$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')
stamp=$(device shell date +%s | tr -d '\r')
[[ $stamp =~ ^[0-9]{10}$ ]] || exit 1
[[ $command != pair ]] || echo "Private single-use pairing code follows. Transfer locally and keep it secret." >&2
printf '1 %s %s %s\n' "$nonce" "$stamp" "$command" |
  private 'cd no_backup && umask 077 && cat > usb-tmp && mv usb-tmp usb-request'
device shell am start --activity-single-top -n "$pkg/be.localbabymonitor.MainActivity" >/dev/null
for ((i=0; i<55; i++)); do
    result=$(private 'cd no_backup && if test -f usb-response; then cat usb-response && rm -f usb-response; fi')
    if [[ $result == "$nonce "* ]]; then
        printf '%s\n' "${result#* }"
        [[ $result != "$nonce ERROR"* ]]
        exit $?
    fi
    sleep .2
done
private 'cd no_backup && rm -f usb-request usb-response'
echo "No response. Unlock the phone and bring the provisioning app to the foreground." >&2
exit 1
