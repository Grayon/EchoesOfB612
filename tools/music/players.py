"""Performance of the six independent planetary sources. No random runtime state."""
from functools import lru_cache
from math import tau
from pathlib import Path
import wave

import numpy as np

from . import score

RATE = 44100
BEAT = 60 / 90
FRAMES = 24 * round(RATE * BEAT)
TONES = Path(__file__).with_name("tones")


def hz(key):
    return 440 * 2 ** ((key - 69) / 12)


def ramp(x):
    u = np.clip(x, 0, 1)
    return u * u * (3 - 2 * u)


def clock(length):
    return np.arange(round(RATE * length)) / RATE


def rms(x):
    return np.sqrt(np.mean(x * x))


def mix_at(track, beat, note, lag=0):
    """Wrap the actual tail, including pre-rolls. No bar-boundary fade."""
    start = round(RATE * (beat * BEAT + lag)) % FRAMES
    cut = min(FRAMES - start, len(note))
    track[start:start + cut] += note[:cut]
    if cut < len(note):
        track[:len(note)-cut] += note[cut:]


def air(rng, t, center, spread):
    noise = rng.standard_normal(len(t))
    f = np.fft.rfftfreq(len(t), 1 / RATE)
    color = np.exp(-.5 * ((f - center) / spread)**2) * np.minimum(f/600, 1)
    y = np.fft.irfft(np.fft.rfft(noise) * color, len(t))
    return y / rms(y)


@lru_cache(None)
def samples(voice):
    bank = {}
    for path in sorted(TONES.glob(voice + "*.wav")):
        key = int(path.stem[len(voice):])
        with wave.open(str(path), "rb") as w:
            assert w.getparams()[:3] == (1, 2, 24000)
            x = np.frombuffer(w.readframes(w.getnframes()), "<i2").astype(float)
        # Calibrate uneven microphone levels without flattening a player's attack.
        steady = voice in ("violin", "viola", "cello")
        reference = x[7200:48000] if steady else x[:12000]
        bank[key] = x / rms(reference)
    return bank


def sample(voice, key, t, cents=0, offset=0):
    bank = samples(voice)
    base = min(bank, key=lambda n: abs(n - key))
    source = bank[base]
    ratio = 2 ** ((key - base + cents / 100) / 12)
    times = t * ratio if np.isscalar(ratio) else np.cumsum(ratio) / RATE
    return np.interp((times + offset) * 24000, np.arange(len(source)), source, right=0)


def rose(notes=score.ROSE):
    """Celesta. Felt below the strike, tuned bar with short inharmonic modes,
    and a quiet second register resonating under the keys."""
    buf = np.zeros(FRAMES)
    rng = np.random.default_rng(612)
    for beat, units, key, touch in notes:
        hold = units * BEAT
        t = clock(hold + 1.52)
        a = tau * hz(key) * t
        felt = sample("felt", key - 12, t, -1.8)
        bell = sample("bell", key, t, -8)
        strike = ramp(t/.006)
        modes = (np.sin(a) + .30 * np.sin(a*1.0019 + .61) +
                 .14 * np.sin(a*1.998) * np.exp(-t*4.8) +
                 (.05 + .09*touch) * np.sin(a*3.974) * np.exp(-t*9.6) +
                 .086 * np.sin(a*5.406) * np.exp(-t*23))
        tine = modes * np.exp(-t * (1.26 + .15*(key-76)/5)) * strike
        hammer = air(rng,t,2350,1200) * np.exp(-t*96) * strike
        # The upper bar settles into the resonance of its wooden enclosure.
        # A little of the octave below keeps the tune intimate at low level.
        cradle = (.62*np.sin(.4997*a + .34) + .18*np.sin(.2503*a)) * ramp(t/.047)
        tone = (.93 * tine + .115 * bell * touch + .63 * felt +
                cradle * np.exp(-t*1.11) + .047 * hammer * touch)
        env = np.exp(-np.maximum(0, t-hold)*3.2) * ramp((t[-1]-t)/.10)
        mix_at(buf, beat, touch * tone * env * ramp(t/.0015))
    return buf


def home(parts=score.HOME):
    buf = np.zeros(FRAMES)
    rng = np.random.default_rng(611)
    for part, name in zip(parts, ["viola", "viola", "violin"]):
        for beat, units, key, touch in part:
            hold = units * BEAT
            t = clock(hold + .46)
            cents = rng.uniform(-1.6, 1.6) + 1.4*np.sin(t*tau*.42)
            bows = sample(name, key, t, cents, rng.uniform(.018, .16))
            # Differing divisi entrances soften the upper notes while retaining
            # the rosin and slow beating of the original string sections.
            env = ramp(t / rng.uniform(.34,.52)) * ramp((t[-1]-t)/.68)
            swell = .74 + .26 * np.sin(np.pi * t / t[-1])**2
            mix_at(buf, beat, touch * bows * env * swell, -.175)
    return buf


def twilight(notes=score.TWILIGHT):
    """A pair of free reeds with a breath-delayed second tongue."""
    buf = np.zeros(FRAMES)
    rng = np.random.default_rng(329)
    for beat, units, key, touch, bend in notes:
        hold = units * BEAT
        t = clock(hold + .22)
        vibrato = np.sin(t*tau*rng.uniform(4.9,5.55) + .27*np.sin(t*5))
        breath = ramp(t / min(.21,hold*.45)) * ramp((t[-1]-t)/.29)
        cents = bend * np.exp(-t*13) + (4.7*vibrato + 2*np.sin(t*4)) * ramp(t/.53)
        angle = np.cumsum(hz(key) * tau / RATE * 2**(cents/1200))
        tone = np.zeros_like(t)
        for h, level in enumerate((1, .32, .25, .08, .11, .038, .054, .015, .029), 1):
            upper = np.sin(h*angle*1.0047 + h*.58)
            lower = np.sin(h*angle + h*.21)
            tone += level * (lower + .37*upper*ramp(t/.12)) * (1 - .53*(1-breath)*min(h/3,1))
        wind = air(rng,t,1775,840) * (.061 + .13*np.exp(-t*11))
        mix_at(buf, beat, touch * (tone + wind) * breath * (.92 + .046*vibrato), -.104)
    return buf


def ring(notes=score.RING):
    buf = np.zeros(FRAMES)
    for beat, units, key, touch in notes:
        hold = units * BEAT
        t = clock(hold + 1.22)
        # Lift the fingertip from a real harp string, then let undamped strings
        # answer very quietly in fifths. Avoid retuning this into another bell.
        harp = sample("harp", key, t, 6.0)
        a = tau * hz(key) * t
        bloom = (.22*np.sin(a) + .092*np.sin(a*1.498)) * ramp(t/.078) * np.exp(-t*1.76)
        env = ramp(t/.0017)*np.exp(-np.maximum(0, t-hold)*3.7)*ramp((t[-1]-t)/.088)
        mix_at(buf, beat, (harp + bloom) * touch * env, -.007)
    return buf


def well():
    """Nylon guitar. Position-dependent nodes, a slipping attack, a soundboard
    and a left hand that damps the string before the next bass note."""
    buf = np.zeros(FRAMES)
    rng = np.random.default_rng(340)
    for bar, (chord, pattern) in enumerate(zip(score.FRETS, score.PICKING)):
        for beat, finger, units, touch in pattern:
            key = chord[finger]
            hold = units * BEAT
            t = clock(hold + .31)
            thumb = finger == 0
            position = (.248 if thumb else .205) + rng.uniform(-.021, .021)
            # The first 30 ms relax a few cents towards concert pitch.
            phase = hz(key)*tau * (t + .00032*touch*(1-np.exp(-t*34)))
            y = np.zeros_like(t)
            for n in range(1, 19):
                f = hz(key)*n
                body = 1 + .47*np.exp(-((f-202)/35)**2) + .36*np.exp(-((f-417)/63)**2)
                shape = np.sin(n*np.pi*position) / n**1.39
                decay = 1.35 + n*.32 + n*n*(.060 if thumb else .044)
                phase_n = phase*n*(1 + .000026*n*n) + rng.uniform(-.21,.21)
                y += np.sin(phase_n) * body * shape * np.exp(-t*decay)
            nail = air(rng,t,1820 if thumb else 2770,1260)
            y += nail*(.088 if thumb else .11) * np.exp(-t*81)
            y += (.24*np.sin(101*t*tau) + .19*np.sin(202*t*tau)) * np.exp(-t*27)
            y *= ramp(t/.0056) * ramp((t[-1]-t)/.31) * np.exp(-np.maximum(t-hold,0)*12)
            mix_at(buf, bar*4 + beat, touch * y, rng.uniform(.003,.018))
    return buf


def ridge(notes=score.RIDGE):
    buf = np.zeros(FRAMES)
    rng = np.random.default_rng(325)
    for beat, units, key, touch in notes:
        hold = units * BEAT
        t = clock(hold + .32)
        cents = rng.uniform(-2, 2) - (7 if units < 1 else 4) * np.exp(-t*14)
        y = sample("cello", key, t, cents, .21 if units < 1 else .074)
        # Restore a little low-end weight below the much stronger
        # upper partials. Keep the body and bow changes intact.
        a = hz(key)*tau*t
        y += .79*np.sin(a) + .087*np.sin(2*a + .18)
        env = ramp(t/min(.24, hold*.39)) * ramp((t[-1]-t)/.41)
        mix_at(buf, beat, touch * y * env, -.088)
    return buf
