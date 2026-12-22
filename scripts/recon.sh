#!/usr/bin/env bash
# Read-only recon of an Android device over ADB. Writes every command's output
# to recon/<timestamp>/ and prints a short summary. Changes nothing on the device.
#
# Usage:
#   scripts/recon.sh <ip>[:port]        connect, then recon
#   scripts/recon.sh                    recon whatever `adb devices` already shows
#   MIRROR_MAC=aa:bb:cc:dd:ee:ff scripts/recon.sh --find   print the IP for a MAC
#
# Pairing (Android 11 wireless debugging), if `adb connect` is refused:
#   Settings > About > tap Build number x7
#   Settings > System > Developer options > Wireless debugging > Pair device with pairing code
#   adb pair <ip>:<pair-port>     then     scripts/recon.sh <ip>:<connect-port>

set -u

if [[ "${1:-}" == "--find" ]]; then
  [[ -n "${MIRROR_MAC:-}" ]] || { echo "set MIRROR_MAC=aa:bb:cc:dd:ee:ff" >&2; exit 2; }
  mac="$(echo "$MIRROR_MAC" | tr 'A-F' 'a-f' | sed -E 's/(^|:)0([0-9a-f])/\1\2/g')"
  # Populate the ARP table. Root nmap does an ARP sweep; when sudo has no tty
  # to prompt on, a plain ping sweep resolves ARP for every live host instead.
  base="$(ipconfig getifaddr en0 2>/dev/null | sed -E 's/\.[0-9]+$//')"
  if [[ -n "$base" ]]; then
    if command -v nmap >/dev/null && sudo -n true 2>/dev/null; then
      sudo -n nmap -sn "$base.0/24" >/dev/null 2>&1
    else
      seq 1 254 | xargs -P 64 -I{} sh -c "ping -c 1 -W 300 -q $base.{} >/dev/null 2>&1"
    fi
  fi
  arp -a | grep -i "$mac" || { echo "MAC $MIRROR_MAC not in ARP table; open the mirror's Wi-Fi settings or the router client list." >&2; exit 1; }
  exit 0
fi

command -v adb >/dev/null || { echo "adb missing: brew install --cask android-platform-tools" >&2; exit 2; }

if [[ -n "${1:-}" ]]; then
  target="$1"; [[ "$target" == *:* ]] || target="$target:5555"
  echo "adb connect $target"
  adb connect "$target" | tee /dev/stderr | grep -q "connected" || {
    echo "Connect refused. Pair first (see header of this script)." >&2; exit 1; }
fi

adb get-state >/dev/null 2>&1 || { echo "No device. Run: adb devices" >&2; exit 1; }

root="$(cd "$(dirname "$0")/.." && pwd)"
out="$root/recon/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$out"
summary="$out/SUMMARY.txt"

run() {  # run <file> <adb shell command...>
  local f="$out/$1"; shift
  printf '$ adb shell %s\n\n' "$*" >"$f"
  adb shell "$@" >>"$f" 2>&1
}
note() { printf '%s\n' "$*" | tee -a "$summary"; }

adb devices -l >"$out/adb-devices.txt" 2>&1

# Identity
run getprop-all.txt getprop
run props-key.txt 'for p in ro.product.model ro.product.brand ro.product.manufacturer ro.product.device ro.product.name ro.board.platform ro.hardware ro.build.type ro.build.tags ro.debuggable ro.secure ro.build.version.release ro.build.version.sdk ro.build.version.security_patch ro.build.display.id ro.build.fingerprint ro.build.date ro.bootloader ro.boot.verifiedbootstate ro.boot.flash.locked ro.boot.vbmeta.device_state persist.sys.usb.config sys.usb.config sys.usb.state ro.serialno; do printf "%s=%s\n" "$p" "$(getprop $p)"; done'
run props-vendor.txt 'getprop | grep -iE "vercon|veui|ota|update|fota|rk|rockchip|kiosk|doorbird|fermax"'

# Launcher and package landscape
run home-activity.txt cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME
run home-candidates.txt cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME
run packages-all.txt pm list packages -f
run packages-system.txt pm list packages -s
run packages-third-party.txt pm list packages -3
run packages-disabled.txt pm list packages -d
run packages-of-interest.txt 'pm list packages | grep -iE "vercon|veui|mirror|launcher|home|doorbird|fermax|ota|update|fota|gms|gsf|vending|kiosk|sip|voip|intercom"'
# `dpm list-owners` arrived in Android 12; older builds get the dumpsys view.
run device-owners.txt 'o=$(dpm list-owners 2>&1); if echo "$o" | grep -q "unknown command"; then dumpsys device_policy | grep -iE "Device Owner|Profile Owner|Enabled Device Admins|^ {4}[a-zA-Z0-9_.]+/" | head -20; else echo "$o"; fi'
run features.txt pm list features
run users.txt pm list users

# Display and input
run wm-size.txt wm size
run wm-density.txt wm density
run display.txt dumpsys display
run input.txt 'dumpsys input | head -120'

# Hardware, storage, connectivity
run cpuinfo.txt cat /proc/cpuinfo
run meminfo.txt 'head -3 /proc/meminfo'
run df.txt df -h
run mounts.txt 'cat /proc/mounts'
run partitions.txt 'ls -l /dev/block/by-name 2>&1 || ls -l /dev/block/platform/*/by-name 2>&1'
run net.txt 'ip addr; echo; ip route'
run usb.txt dumpsys usb
run bluetooth.txt 'dumpsys bluetooth_manager | head -60'
run id.txt 'id; echo; which su; ls -l /system/xbin/su /system/bin/su /sbin/su 2>&1'

# Settings that matter for the swap
run settings-global.txt settings list global
run settings-secure.txt settings list secure
run settings-system.txt settings list system
run accounts.txt 'dumpsys account | grep -iE "Account \{|type=" | head -40'
run foreground.txt 'dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity|ResumedActivity" | head'
run running-services.txt 'dumpsys activity services | grep -E "^  \* ServiceRecord" | head -80'
run jobs.txt 'dumpsys jobscheduler | grep -iE "vercon|veui|ota|update" | head -40'

# Stock UI screenshot and recent log (both may hold identifiers; recon/ is gitignored)
adb exec-out screencap -p >"$out/screen-stock.png" 2>/dev/null
adb logcat -d -t 500 >"$out/logcat-tail.txt" 2>&1

# Root probe: on user builds adb root prints a refusal and changes nothing. On a
# debuggable build it would restart adbd as root, so there only the value is recorded.
debuggable="$(adb shell getprop ro.debuggable 2>/dev/null | tr -d '\r')"
if [[ "$debuggable" == 0 ]]; then
  adb root >"$out/adb-root.txt" 2>&1
else
  echo "skipped, ro.debuggable=$debuggable" >"$out/adb-root.txt"
fi
adb shell id >>"$out/adb-root.txt" 2>&1

# Summary
{
  echo "recon $(basename "$out")"
  echo
  sed -n '2,$p' "$out/props-key.txt" | grep -E '^(ro.product.model|ro.board.platform|ro.build.type|ro.build.tags|ro.debuggable|ro.secure|ro.build.version.release|ro.build.version.security_patch|ro.build.display.id|ro.build.fingerprint|ro.boot.verifiedbootstate|ro.boot.flash.locked|sys.usb.state)='
  echo
  echo "HOME (revert target): $(sed -n '3,$p' "$out/home-activity.txt" | tr -d '\r')"
  echo "device owners: $(sed -n '3,$p' "$out/device-owners.txt" | tr -d '\r' | grep -v 'unknown command' | tr '\n' ' ')"
  echo "wm: $(sed -n '3,$p' "$out/wm-size.txt" | tr -d '\r' | tr '\n' ' ') $(sed -n '3,$p' "$out/wm-density.txt" | tr -d '\r' | tr '\n' ' ')"
  echo "adb root: $(tail -n 2 "$out/adb-root.txt" | tr -d '\r' | tr '\n' ' ')"
  echo "third-party packages: $(sed -n '3,$p' "$out/packages-third-party.txt" | wc -l | tr -d ' ')"
  echo "disabled packages: $(sed -n '3,$p' "$out/packages-disabled.txt" | wc -l | tr -d ' ')"
  echo
  echo "packages of interest:"
  sed -n '3,$p' "$out/packages-of-interest.txt"
  echo
  echo "features of interest:"
  grep -iE 'usb.host|usb.accessory|ethernet|bluetooth|wifi|touchscreen|camera|microphone|audio.output|telephony' "$out/features.txt"
} >"$summary"

cat "$summary"
echo
echo "Full output in $out"
