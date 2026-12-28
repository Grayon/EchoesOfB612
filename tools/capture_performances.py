"""Capture the installed, test-signed release with the PICO emulator.

Starts isolated demo sessions, writes per-mode screenshots and Logcat under
app/build, and never edits the normal save. Times are wall-clock samples after
the scene attaches. Use the corresponding log to inspect simulation progress.
"""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import time

from verify_demo import verify


ROOT = Path(__file__).resolve().parents[1]
APK = ROOT / "app/build/outputs/apk/release/app-release-local.apk"
FRAMES = {
    "awaken": (2.3, 4.6),
    "sunset": (2.2, 5.3, 11.0),
    "shortwave": (3.2, 6.3),
    "finale": (5.8, 13.4, 21.8, 26.7),
    "finale_wide": (9.8, 17.4, 22.7, 25.8, 30.7),
}
DISCOVERIES = {"awaken": "planet_rose", "sunset": "station_sun", "shortwave": "planet_shadow"}


def cli(*args):
    return subprocess.check_output(["pico-cli", *args], text=True, timeout=50)


def status(device=None):
    target = ["--adb-device", device] if device else []
    data = json.loads(cli("emulator", "status", *target, "--format", "json"))["data"]
    avd = os.environ.get("B612_AVD", "Pico_Emulator_6_3")
    actual = data.get("adbDeviceId")
    if not actual or not data["adbOnline"] or data["state"]["avd"] != avd or device and device != actual:
        sys.exit(f"Expected online AVD {avd} on {device or 'the selected emulator'}")
    return actual


def shell(device, command):
    return cli("shell", "--device", status(device), "--", command).strip()


def main(modes):
    if any(mode not in FRAMES for mode in modes):
        sys.exit(f"Choose from {list(FRAMES)}")
    device = status(os.environ.get("B612_DEVICE"))
    if shell(device, "getprop sys.boot_completed") != "1":
        sys.exit("Emulator is not ready")
    digest = hashlib.sha256(APK.read_bytes()).hexdigest()
    actual = shell(device, 'p=$(pm path com.b612.echoes | head -1 | cut -d: -f2); sha256sum "$p"')
    if not actual.startswith(digest + " "):
        sys.exit("Install the matching release with ./tools/emulator.sh release first")
    report = Path(tempfile.mkdtemp(prefix="performances-", dir=ROOT / "app/build"))
    print(report, flush=True)
    (report / "installed.sha256").write_text(actual + "\n")
    for mode in modes:
        subprocess.run([str(ROOT / "tools/emulator.sh"), "launch", mode], check=True,
                       env={**os.environ, "B612_DEVICE": device}, cwd=ROOT, timeout=120)
        start = time.monotonic()
        for index, delay in enumerate(FRAMES[mode]):
            # Leave room for status and capture startup on the host.
            time.sleep(max(0, start + delay - time.monotonic() - 1))
            path = report / f"{mode}-{index}.png"
            cli("capture", "screenshot", "--device", status(device), "--out", str(path))
            if not path.read_bytes().startswith(b"\x89PNG\r\n\x1a\n"):
                sys.exit(f"Invalid image: {path}")
            print(path.name, f"t+{time.monotonic() - start:.2f}", flush=True)
        log = shell(device, 'pid=$(pidof com.b612.echoes) && logcat -d --pid="$pid" -s B612:I AndroidRuntime:E')
        (report / f"{mode}.log").write_text(log + "\n")
        raw_log = log
        log = raw_log.rpartition("Input: keyboardOnly=")[-1]
        if (not log.startswith("true") or f"scene attached (demoMode={mode})" not in log or
                "Symphony prepared 9 spatial sources + 3 object cues" not in log or
                "Symphony same-frame play 9/9" not in log or
                any(error in log for error in ("FATAL EXCEPTION", "Object cue unavailable", "ANR in "))):
            sys.exit(f"Inspect {report}/{mode}.log")
        if mode in ("finale", "finale_wide"):
            print(verify(raw_log, mode), flush=True)
        elif f"ids=[{DISCOVERIES[mode]}] phase=EXPLORING" not in log:
            sys.exit(f"Missing {mode} discovery in {report}/{mode}.log")


if __name__ == "__main__":
    main(sys.argv[1:] or list(FRAMES))
