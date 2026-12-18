"""Stereo print bus for the listening copies. The Android mix remains object based."""
from functools import lru_cache
from pathlib import Path
import os
import re
import subprocess
import wave

import numpy as np

RATE = 44100
FF = os.environ.get("FFMPEG", "ffmpeg")
# Continuous placement from listener's left (-1) to right (+1). Keep bass
# and lead near centre. Double-bass fundamentals must survive mono fold-down.
CHAIRS = dict(rose=-.08, home=-.28, twilight=.29, ring=.54, well=-.50, ridge=.035)
SENDS = dict(rose=.29, home=.42, twilight=.28, ring=.36, well=.19, ridge=.145)


def pan(az):
    return np.sqrt(np.array([1-az, 1+az], dtype=np.float32)/2)


@lru_cache(2)
def hall(side):
    """A shared stereo chamber. Low flutter follows direct sound, then a
    diffuse late field. The high frequencies die sooner than the low mids."""
    rng = np.random.default_rng(612 + side)
    n = RATE * 3
    t = np.arange(n)/RATE
    ir = np.zeros(n)
    for dt, a in ((.019,.43),(.032,-.26),(.053,.24),(.064,.18),(.093,-.16)):
        ir[round((dt + rng.uniform(-.004,.004))*RATE)] = a
    f = np.fft.rfftfreq(n, 1/RATE)
    resp = np.fft.rfft(ir)
    for scale, decay, lo, hi in [(1,2.75,152,2010),(.57,1.62,1800,5740)]:
        envelope = np.clip((t-.028)/.065,0,1) * np.exp(-6.91*t/decay)
        air = rng.standard_normal(n) * envelope
        color = np.minimum(f/lo, 1)**2 / np.sqrt(1+(f/hi)**6)
        resp += np.fft.rfft(air/np.linalg.norm(air))*color * scale
    resp[0] = 0
    return np.fft.irfft(resp/(1+(f/6870)**4)).astype(np.float32)


def room_return(send):
    # Overlap-add from the *same* wet send on both sides. A second,
    # decorrelated room tap supplies depth without widening the bass.
    n = 2**19
    step = n - len(hall(0)) + 1
    wet = np.zeros((len(send), 2), np.float32)
    for ch in range(2):
        ir = np.fft.rfft(hall(ch),n)
        for i in range(0, len(send), step):
            block = np.fft.rfft(send[i:i+step],n)
            result = np.fft.irfft(block*ir, n)
            wet[i:i+n,ch] += result[:len(wet[i:i+n])]
        wet[:,ch] *= .54*np.linalg.norm(send)/max(1.e-6, np.linalg.norm(wet[:,ch]))
    return wet


def glue(y):
    # 10 ms stereo-linked RMS detector with a soft knee. All ratios and
    # maximum reduction are deliberately modest to preserve small rubatos.
    h = RATE//100
    aligned = y[:len(y)//h*h].reshape(-1,2*h)
    db = 10*np.log10(1e-11 + (aligned**2).mean(axis=1))
    desired = np.clip(np.logaddexp((db+18.5)/2,0)*.88,0,3)
    gr = 0.
    for k,g in enumerate(desired):
        gr += (g-gr) * (.34 if g>gr else .056)
        desired[k] = gr
    gain = np.interp(np.arange(len(y))/h, np.arange(len(desired)), 10**(-desired/20))
    return y * gain[:,None].astype(np.float32)


def meter(data):
    text = subprocess.run([FF,"-nostdin","-hide_banner","-nostats","-f","f32le",
        "-ac","2","-ar",str(RATE),"-i","pipe:0","-af","ebur128=peak=true:framelog=verbose",
        "-f","null","-"], input=data.astype("<f4").tobytes(), stderr=subprocess.PIPE,
        check=True).stderr.decode()
    summary = text.rsplit("Summary:", 1)[-1]
    return tuple(float(re.search(field+r":\s+(-?\d+(?:\.\d+)?)", summary)[1])
                 for field in ("I", "LRA", "Peak"))


def print_master(data, lufs):
    y = glue(data)
    current, _, _ = meter(y)
    y *= 10**((lufs-current)/20)
    # Catch sparse hammer transients without a fixed clip on every note.
    knee = .64
    y = np.sign(y) * (np.minimum(np.abs(y),knee) +
                      .216*np.tanh(np.maximum(np.abs(y)-knee,0)/.216))
    level, _, peak = meter(y)
    y *= 10**(min(lufs-level, -1.30-peak)/20)
    return y


def save(path, data, lufs=-16.0):
    audio = print_master(data, lufs) if lufs is not None else data
    level, dynamics, peak = meter(audio)
    assert peak < -1.0 and np.isfinite(audio).all()
    rng = np.random.default_rng(612)
    dither = rng.random(audio.shape, dtype=np.float32) - rng.random(audio.shape, dtype=np.float32)
    with wave.open(str(path),"wb") as dest:
        dest.setparams((2,2,RATE,len(audio),"NONE","not compressed"))
        dest.writeframes(np.rint(audio*32767+dither).astype("<i2").tobytes())
    print(Path(path).name, round(len(audio)/RATE,3), "s", level,"LUFS",dynamics,"LU LRA",peak,"dBTP")
