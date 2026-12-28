"""Verify the ordered, app-reported events of one PICO emulator demo."""
from pathlib import Path
import re
import sys


def verify(log, mode):
    # Android can reuse the same PID. Discard previous launches with that PID.
    _, marker, log = log.rpartition("Input: keyboardOnly=")
    if not marker or not log.startswith("true"):
        raise ValueError("Expected a fresh keyboard-only emulator launch")
    failure = re.search(r".*(?:FATAL EXCEPTION|AssimpLoader|ControllerTrackingProvider| B612\s*: .*failed).*", log)
    if failure:
        raise ValueError(failure.group())
    lines = iter(log.splitlines())

    def expect(pattern):
        for line in lines:
            match = re.search(pattern, line)
            if match:
                return match
        raise ValueError(f"{mode} did not reach {pattern}")

    expect(r"Loaded 8/8 PBR world GLBs, scarf=6/6 needle=true")
    expect(r"Sahara\.glb loaded: cabin=true rail=true hull=true pilot=true glass=true harbor=true")
    expect(r"Symphony prepared 9 spatial sources")
    expect(r"scene attached \(demoMode=" + re.escape(mode) + r"\)")
    # On a cold finale the first physics step can log the journal change
    # before that frame's audio update. Check playback independently.
    if "Symphony same-frame play 9/9" not in log:
        raise ValueError("One or more spatial sources failed to start")
    if mode in ("finale", "finale_wide"):
        def event(phase):
            return float(expect(r"Journal count=6/6 .*phase=" + phase + r" .*demo=true t=(\S+)")[1])

        start = event("FINALE_SYMPHONY")
        expect(r"Symphony active=6/6 .*warmup=false")
        duration = event("FREE_ROAM") - start
        # FlightScene logs at frame end, after up to 100 ms of 120 Hz steps.
        if not 24.9 <= duration <= 25.1:
            raise ValueError(f"Unexpected concert duration: {duration}s")
        return f"Six active stems, {duration:.3f}s between concert and free-roam reports"
    if mode != "journey":
        raise ValueError(f"Unknown demo {mode}")
    expect(r"ON_FOOT_SURFACE .*landed=planet_home")
    expect(r"BOARDING_BEAM .*landed=planet_home")
    expect(r"LANDED_IDLE .*landed=planet_home")
    for stage in ("ALIGN", "ACCEL", "BRAKE"):
        expect(r"COCKPIT_FLIGHT .*AUTOPILOT_" + stage + r" target=planet_rose")
    match = expect(r"AUTOPILOT_COMPLETE target=planet_rose dist=(\S+) rel=0(?:\.0+)? ")
    distance = float(match[1])
    if not 29 <= distance <= 35:
        raise ValueError(f"Outside the 32 m stand-off band: {distance}m")
    expect(r"LANDING_ASSIST target=planet_rose")
    impact = float(expect(r"LANDED_IDLE .*landed=planet_rose impact=(\S+)")[1])
    if not 0 < impact <= 7.5:
        raise ValueError(f"Unexpected landing impact: {impact}m/s")
    expect(r"DISEMBARKING .*landed=planet_rose")
    blink = r"ON_FOOT_SURFACE .*landed=planet_rose .*blink=([0-9.]+)"
    first = float(expect(blink)[1])
    # The same teleport timestamp can appear in several successive samples.
    while float(expect(blink)[1]) <= first:
        continue
    expect(r"BOARDING_BEAM .*landed=planet_rose")
    seat = float(expect(r"LANDED_IDLE t=(\S+) .*landed=planet_rose")[1])
    return f"Matched at {distance:.2f}m, impact {impact:.2f}m/s, back in seat at {seat:.2f}s"


if __name__ == "__main__":
    path = Path(sys.argv[1])
    try:
        print(verify(path.read_text(), path.stem))
    except ValueError as exc:
        sys.exit(f"{path}: {exc}")
