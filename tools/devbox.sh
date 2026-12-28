#!/bin/bash
# Android builds run exclusively on the configured SSH host.
set -euo pipefail
cd "$(dirname "$0")/.."

case "${1:-run}" in
  build|release|run) mode=${1:-run} ;;
  *) echo "Usage: $0 [build|release|run [demo_mode]]" >&2; exit 2 ;;
esac
host=${B612_DEVBOX:-devbox}
apk=app/build/outputs/apk/debug/app-debug.apk
# A unique workspace prevents stale sources and avoids overwriting remote edits.
work=$(ssh "$host" 'mktemp -d /tmp/EchoesOfB612-build.XXXXXXXX')
[[ "$work" =~ ^/tmp/EchoesOfB612-build\.[a-zA-Z0-9]{8}$ ]] || exit 1
echo "Building on $host in $work"
rsync -a --exclude 'build/' --exclude '.gradle/' --exclude 'local.properties' --exclude '*.keystore' --exclude '*.jks' \
  app gradle gradle.properties gradlew build.gradle.kts settings.gradle.kts "$host:$work/"
reports=app/build/test-results/testDebugUnitTest
release=app/build/outputs/apk/release
if ! ssh "$host" "cd '$work' && bash -s -- '$mode'" <<'REMOTE'
set -euo pipefail
export ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
tasks=(testDebugUnitTest assembleDebug)
if [[ "$1" == release ]]; then tasks+=(lintVitalRelease assembleRelease); fi
./gradlew "${tasks[@]}" --console=plain --max-workers=4
tools="$ANDROID_HOME/build-tools/35.0.0"
debug=app/build/outputs/apk/debug/app-debug.apk
"$tools/apksigner" verify --verbose "$debug"
artifacts=("$debug")
if [[ "$1" == release ]]; then
  # Preserve the unsigned artifact before the second invocation updates the output directory.
  path=app/build/outputs/apk/release
  cp "$path/app-release-unsigned.apk" app-release-unsigned.apk
  "$tools/zipalign" -c 4 app-release-unsigned.apk
  "$tools/aapt" dump badging app-release-unsigned.apk | grep -E '^(package:|sdkVersion:|targetSdkVersion:|native-code:)'
  ./gradlew assembleRelease -Pb612.localRelease=true --console=plain --max-workers=4
  cp "$path/app-release.apk" app-release-local.apk
  "$tools/apksigner" verify --verbose app-release-local.apk
  "$tools/zipalign" -c 4 app-release-local.apk
  artifacts+=(app-release-local.apk app-release-unsigned.apk)
fi
sha256sum "${artifacts[@]}" | tee results.sha256
sha256sum app/build/test-results/testDebugUnitTest/TEST-*.xml >> results.sha256
REMOTE
then
  out=app/build/validation/"${work##*/}"
  mkdir -p "$out"
  rsync -a "$host:$work/$reports/*.xml" "$out/" || true
  echo "Build failed. Reports in $out, remote workspace retained at $host:$work" >&2
  exit 1
fi
mkdir -p "$(dirname "$apk")"
rsync -a "$host:$work/$apk" "$apk"
if [[ "$mode" == release ]]; then
  mkdir -p "$release"
  rsync -a "$host:$work/app-release-*.apk" "$release/"
  echo "Unsigned release and local test release: $release"
fi
mkdir -p "$reports"
rsync -a "$host:$work/$reports/*.xml" "$reports/"
rsync -a "$host:$work/results.sha256" "$reports/"
python3 - "$reports" "$release" "$apk" "$mode" <<'PY'
import hashlib, sys, xml.etree.ElementTree as ET
from pathlib import Path
reports, release, debug = map(Path, sys.argv[1:4])
expected = {str(debug): debug}
if sys.argv[4] == "release":
    for name in ("app-release-local.apk", "app-release-unsigned.apk"):
        expected[name] = release / name
# A previous build can have extra suites. Count only the current remote invocation.
suites = []
for entry in (reports / "results.sha256").read_text().splitlines():
    digest, name = entry.split("  ", 1)
    path = Path(name)
    is_suite = path.parent == reports and path.match("TEST-*.xml")
    if not is_suite:
        path = expected.pop(name)
    sha = hashlib.sha256()
    with path.open("rb") as artifact:
        for block in iter(lambda: artifact.read(1024 * 1024), b""):
            sha.update(block)
    if sha.hexdigest() != digest:
        sys.exit(f"Checksum mismatch after download: {path}")
    if is_suite:
        suites.append(ET.parse(path).getroot())
if expected:
    sys.exit(f"Missing checksums: {list(expected)}")
print(f"SHA-256 verified for all APKs and {len(suites)} test reports")
total, skipped, failed, errors = [sum(int(s.get(k, "0")) for s in suites)
                                  for k in ("tests", "skipped", "failures", "errors")]
print(f"{total} tests, {skipped} skipped, {failed} failed, {errors} errors")
if not total or skipped or failed or errors:
    sys.exit(1)
PY
# Remove only the isolated staging directory created above, after successful retrieval.
ssh "$host" "cd && test -d '$work/app/build/outputs/apk/debug' && rm -rf -- '$work'"
echo "Debug APK: $apk"
if [[ "$mode" == run ]]; then ./tools/emulator.sh debug "${2:-}"; fi
