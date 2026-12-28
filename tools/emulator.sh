#!/bin/bash
# Only install locally retrieved APKs. Every operation re-checks the selected AVD.
set -euo pipefail
cd "$(dirname "$0")/.."
avd=${B612_AVD:-Pico_Emulator_6_3}
device=${B612_DEVICE:-}
package=com.b612.echoes
activity=.platform.LaunchActivity
mode=${2:-}
case "${1:-debug}" in
  debug) apk=app/build/outputs/apk/debug/app-debug.apk ;;
  release) apk=app/build/outputs/apk/release/app-release-local.apk ;;
  launch) apk= ;;
  verify)
    [[ $# == 1 ]] || { echo "Usage: $0 verify" >&2; exit 2; }
    apk=app/build/outputs/apk/release/app-release-local.apk
    mode=journey ;;
  *) echo "Usage: $0 [debug|release|launch] [demo_mode] | verify" >&2; exit 2 ;;
esac
case "$mode" in
  ""|pier|cockpit|boarding|journey|reel|autopilot|landing|tour|berth|sun_station|rose|twilight|ring|well|ridge|station|shadow|finale|finale_wide|awaken|sunset|shortwave|sahara_noon|sahara_sunset|sahara_night|rose_surface|rose_surface_night) ;;
  *) echo "Unknown demo_mode: $mode" >&2; exit 2 ;;
esac
if [[ -n "$apk" && ! -f "$apk" ]]; then
  echo "Missing $apk. Use ./tools/devbox.sh build or ./tools/devbox.sh release first." >&2
  exit 1
fi

b612_avd_status() {
  local args=(--format json)
  if [[ -n "$device" ]]; then args+=(--adb-device "$device"); fi
  pico-cli emulator status "${args[@]}" | python3 -c '
import json,sys
d = json.load(sys.stdin)["data"]
avd, serial = sys.argv[1:]
if d.get("adbOnline"):
    target = d.get("adbDeviceId")
    if (d.get("state") or {}).get("avd") != avd or (serial and target != serial):
        sys.exit("Another emulator is active. Check B612_AVD and B612_DEVICE.")
    print(target)
' "$avd" "$device"
}

online=$(b612_avd_status)
if [[ -z "$online" ]]; then
  pico-cli emulator list --format json | python3 -c '
import json,sys
if not any(a["name"] == sys.argv[1] for a in json.load(sys.stdin)["data"]["avds"]):
    sys.exit("Missing AVD: " + sys.argv[1])
' "$avd"
  started=$(pico-cli emulator start --avd "$avd" --format json | python3 -c '
import json,sys
d = json.load(sys.stdin)["data"]
if d.get("avd") != sys.argv[1] or not d.get("adbDeviceId"):
    sys.exit("Unable to confirm the started emulator")
print(d["adbDeviceId"])
' "$avd")
  [[ -z "$device" || "$started" == "$device" ]] || exit 1
  device=$started
else
  device=$online
fi

b612_ready() {
  [[ -n "$device" && "$(b612_avd_status)" == "$device" ]]
}
for ((attempt=1; attempt<=60; attempt++)); do
  if b612_ready && [[ "$(pico-cli shell --device "$device" -- getprop sys.boot_completed)" == 1 ]]; then
    break
  fi
  sleep 1
done
if ((attempt > 60)); then echo "Emulator not ready: $device" >&2; exit 1; fi

if [[ -n "$apk" ]]; then
  b612_ready
  pico-cli app install "$apk" --device "$device" --replace
fi
b612_ready
pico-cli app stop "$package" --device "$device"
b612_ready
if [[ -n "$mode" ]]; then
  pico-cli shell --device "$device" -- am start -n "$package/$activity" --es demo_mode "$mode" --ez keyboard_only true
else
  pico-cli app launch "$package" --activity "$activity" --device "$device"
fi
# Process creation precedes GLB and audio loading. Await the app's own readiness signal.
b612_ready
pico-cli shell --device "$device" -- 'i=0; while [ "$i" -lt 60 ]; do
  pid=$(pidof com.b612.echoes)
  if [ -n "$pid" ]; then
    lines=$(logcat -d --pid="$pid" -s B612:I AndroidRuntime:E)
    if echo "$lines" | grep -q "FATAL EXCEPTION"; then echo "$lines"; exit 1; fi
    if echo "$lines" | grep -q "Sahara flight scene attached"; then
      echo "$lines" | grep -E "Loaded |Sahara.glb loaded|Symphony prepared|scene attached|failed|fallback"
      exit 0
    fi
  fi
  i=$((i+1)); sleep .5
done; echo "Scene readiness timed out"; exit 1'

[[ "${1:-}" == verify ]] || exit 0
export B612_DEVICE="$device" B612_AVD="$avd"
report=$(mktemp -d app/build/validation-flight.XXXXXXXX)
echo "Saving emulator evidence in $report"
b612_ready
pico-cli shell --device "$device" -- 'path=$(pm path com.b612.echoes | head -1 | cut -d: -f2)
  test -n "$path" && sha256sum "$path"' > "$report/installed.sha256"
[[ "$(awk 'NR==1 {print $1}' "$report/installed.sha256")" == "$(shasum -a 256 "$apk" | cut -d' ' -f1)" ]] ||
  { echo "Installed Release does not match $apk" >&2; exit 1; }

# Poll this launch only. No simulated input, log clearing or changes to saved progress.
b612_capture_run() {
  b612_ready
  pico-cli shell --device "$device" -- '
    pid=$(pidof com.b612.echoes)
    test -n "$pid" || exit 1
    i=0
    while [ "$i" -lt 90 ]; do
      test "$(pidof com.b612.echoes)" = "$pid" || exit 1
      lines=$(logcat -d --pid="$pid" -s B612:I AndroidRuntime:E AssimpLoader:E ControllerTrackingProvider:E)
      if echo "$lines" | grep -Eq "FATAL EXCEPTION|phase=FREE_ROAM" ||
         echo "$lines" | sed -n "/BOARDING_BEAM .*landed=planet_rose/,/LANDED_IDLE /p" | grep -q "LANDED_IDLE .*landed=planet_rose"; then
        break
      fi
      i=$((i+1)); sleep 1
    done
    echo "$lines"' > "$report/$1.log"
  python3 tools/verify_demo.py "$report/$1.log"
}
b612_capture_run journey
./tools/emulator.sh launch finale
b612_capture_run finale
./tools/emulator.sh launch
echo "Verified Release journey and finale. Ordinary play restored."
