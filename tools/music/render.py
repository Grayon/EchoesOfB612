"""Circular room, EQ, gain staging and quantization for object audio."""
from pathlib import Path
import wave

import numpy as np

from . import players
from .players import FRAMES, RATE, rms

BINS = np.fft.rfftfreq(FRAMES, 1 / RATE)
# player, dB RMS, HP, LP, room send, broad bell filters (centre, dB, width in octaves)
DESKS = {
    "rose": (players.rose, -22.6, 124, 7200, .388, [(1020,-2.4,.48),(3650,-1.5,.71)]),
    "home": (players.home, -21.8, 115, 6650, .288, [(310,-1.8,.70),(2600,-2.1,.54)]),
    "twilight": (players.twilight, -26.6, 155, 6150, .334, [(640,-1.65,.70),(1350,1,.50)]),
    "ring": (players.ring, -25.4, 176, 8910, .314, [(420,-2,.6),(2300,1.8,.49)]),
    "well": (players.well, -24.6, 88, 8320, .18, [(232,-2.7,.53),(1650,2.2,.88)]),
    "ridge": (players.ridge, -20.5, 45, 5020, .156, [(93,2.7,.59),(245,-2.8,.68),(1120,-2,.55)]),
}


def shape(hp, lp, bells=()):
    f = np.maximum(BINS, 1.)
    curve = (1 / (1 + (hp/f)**6) / (1 + (f/lp)**8))**.5
    for centre, db, width in bells:
        curve *= 10**(db / 20 * np.exp(-.5 * (np.log2(f/centre)/width)**2))
    curve[0] = 0
    return curve


def room(seed, decay=2.54, predelay=.032):
    """Early wood reflections and a softer high-frequency tail.

    Return the transfer function of a single room. Circular convolution
    includes the previous revolution even when a listener joins mid-orbit.
    """
    rng = np.random.default_rng(seed)
    length = round(RATE * (decay + predelay))
    t = np.arange(length)/RATE - predelay
    tail = rng.standard_normal(length)
    tail *= players.ramp(t/.050) * 10**(-3 * t / decay)
    tail /= np.linalg.norm(tail)
    ir = np.fft.rfft(tail, FRAMES) * shape(155, 3600)
    early = np.zeros(FRAMES)
    for delay, strength in ((.014,.27),(.025,-.18),(.039,.22),(.064,-.12),(.089,.095)):
        early[round(RATE * (delay + rng.uniform(-.003,.003)))] = strength
    return ir + np.fft.rfft(early) * shape(153,6800)


def perform(label, desk, transfer):
    play, level, hp, lp, amount, bells = desk
    x = play()
    spectrum = np.fft.rfft(x) * shape(hp, lp, bells)
    dry = np.fft.irfft(spectrum)
    late = np.fft.irfft(spectrum * transfer)
    y = dry + late * (amount * rms(dry)/rms(late))
    # Preserve the internal balance in any subset of the six voices. Only
    # the occasional high crest from a pluck gets a rounded tape-style knee.
    y *= 10**(level/20) / rms(y)
    knee = .46
    y = np.sign(y) * (np.minimum(abs(y), knee) + .33*np.tanh(np.maximum(abs(y)-knee,0)/.33))
    y = np.fft.irfft(np.fft.rfft(y)*shape(25,13900))
    assert np.all(np.isfinite(y)) and abs(y).max() < .91
    print(f"{label:10} rms {20*np.log10(rms(y)):5.2f} dBFS  peak {20*np.log10(abs(y).max()):5.2f} dBFS")
    return y


def render(directory):
    folder = Path(directory)
    folder.mkdir(exist_ok=True, parents=True)
    room_ir = room(612)
    tracks = {name: perform(name, desk, room_ir) for name, desk in DESKS.items()}
    total = sum(tracks.values()) * .62  # SignalMix.MUSIC_TRIM
    print(f"Ensemble at game trim {20*np.log10(abs(total).max()):.2f} dBFS peak, {FRAMES} frames each")
    assert abs(total).max() < .80
    rng = np.random.default_rng(2026)
    for name, y in tracks.items():
        pcm = np.rint(y*32767 + rng.random(FRAMES) - rng.random(FRAMES)).astype("<i2")
        with wave.open(str(folder/f"stem_{name}.wav"), "wb") as w:
            w.setparams((1,2,RATE,FRAMES,"NONE","not compressed"))
            w.writeframes(pcm.tobytes())
