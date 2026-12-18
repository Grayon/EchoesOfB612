#!/usr/bin/env python3
"""Audition the six dry music stems as a single stereo loop without a headset.

Keep one shared sample clock. The pan follows SpatialSymphonyEngine's concert
ring projected onto the listener's left/right axis. This is an offline mix.
"""
from array import array
from math import sin, sqrt, tau
from pathlib import Path
import sys
import wave

ROOT = Path(__file__).resolve().parents[1]
STEMS = ("home", "rose", "twilight", "ring", "well", "ridge")
RATE = 44100
FRAMES = RATE * 16


def load_stem(name):
    path = ROOT / "app/src/main/res/raw" / f"stem_{name}.wav"
    with wave.open(str(path), "rb") as source:
        if source.getparams()[:5] != (1, 2, RATE, FRAMES, "NONE"):
            raise ValueError(f"{path} must be a 16-second 44.1 kHz mono PCM16 loop")
        samples = array("h", source.readframes(FRAMES))
    if len(samples) != FRAMES or not any(samples):
        raise ValueError(f"{path} is incomplete or silent")
    if sys.byteorder != "little":
        samples.byteswap()
    return samples


def render():
    mix = array("f", [0.]) * (2 * FRAMES)
    for i, name in enumerate(STEMS):
        pan = sin(tau * i / len(STEMS))
        left, right = sqrt((1 - pan) / 2), sqrt((1 + pan) / 2)
        for j, sample in enumerate(load_stem(name)):
            mix[2*j] += sample * left
            mix[2*j+1] += sample * right
    # One gain for both channels preserves spatial balance.
    gain = .85 * 32767 / max(map(abs, mix))
    pcm = array("h", (round(sample * gain) for sample in mix))
    if sys.byteorder != "little":
        pcm.byteswap()
    path = ROOT / "app/build/validation/b612-symphony-stereo.wav"
    path.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(path), "wb") as output:
        output.setparams((2, 2, RATE, FRAMES, "NONE", "not compressed"))
        output.writeframes(pcm.tobytes())
    print(f"Stereo listening copy: {path}")


if __name__ == "__main__":
    render()
