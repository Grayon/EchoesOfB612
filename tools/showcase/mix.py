"""Make the 24-bar stereo cut and an isolated two-phrase listening demonstration.

Use Blender's bundled Python or any Python 3 with numpy. The six source files
are unmodified. All entries are on one timeline, without concatenating notes.
"""
import json
from pathlib import Path
import wave
import numpy as np

from master import CHAIRS, SENDS, pan, room_return, save

ROOT = Path(__file__).resolve().parents[2]
RAW = ROOT/"app/src/main/res/raw"
OUT = ROOT/"app/build/showcase"
WORK = ROOT/"app/build/showcase-work"
OUT.mkdir(parents=True,exist_ok=True)
WORK.mkdir(parents=True,exist_ok=True)
RATE = 44100
COUNT = RATE * 64
BAR = 8/3
NAMES = ["home", "rose", "twilight", "ring", "well", "ridge"]
# A music-box pickup, a chord bed, then harmony, two ostinati and the bass.
ORDER = ["rose","home","twilight","ring","well","ridge"]


def mono(name):
    with wave.open(str(RAW/(name+".wav"))) as src:
        assert src.getparams()[:3] == (1, 2, RATE)
        return np.frombuffer(src.readframes(src.getnframes()),dtype="<i2").astype(np.float32)/32768


def envelope(samples, keys):
    points = np.array(keys)
    return np.interp(np.arange(samples)/RATE, points[:,0], points[:,1]).astype(np.float32)


def cue(name, at, level, az=0., length=None):
    samples = mono(name)
    n = min(COUNT-round(at*RATE), round(length*RATE) if length else len(samples))
    fade = min(.16,n/RATE*.22)
    signal = np.resize(samples,n) * envelope(n, [(0,0), (min(fade,.015),level),
        (n/RATE-fade,level),(n/RATE,0)])
    start = round(at*RATE)
    mix[start:start+n] += signal[:,None] * pan(az)


mix = np.zeros((COUNT,2),np.float32)
send = np.zeros(COUNT,np.float32)
# Under the launch, make room for the hatch, jet and landing sounds.
first = {
    "home": [(0,.1),(2.6,.62),(6.1,.53),(8.2,.83),(17,.60),(25,.37),(30,.15)],
    "rose": [(0,1.08),(3.6,.86),(5.6,.10),(13,.08),(16,.64),(20.8,.71),(23,.22),(26,1.02),(30,.87)],
    "twilight": [(0,.04),(7,.08),(12,.51),(20,.36),(26,.08),(30,.09)],
    "ring": [(0,0),(7,0),(10.7,.20),(17,.57),(21,.48),(23.6,.05),(30,0)],
    "well": [(0,0),(12,0),(16,.40),(20.55,.33),(23,0),(30,0)],
    "ridge": [(0,.16),(4,.37),(11,.29),(15,.44),(20,.29),(24,.22),(27,.14),(30,.04)]
}
target = dict(home=.95, rose=.98, twilight=1.03, ring=.94, well=.91, ridge=.92)
waves = {}
for name in NAMES:
    original = mono("stem_"+name)
    assert len(original)==16*RATE
    rms = np.sqrt((original.reshape(192,-1)**2).mean(axis=1))
    waves[name] = np.rint(rms/max(rms)*255).astype(int).tolist()
    on = 32 + BAR*ORDER.index(name)
    a = target[name]
    keys = first[name]+[(31.85,0),(on,0),(on+.018,1.06 if name=="rose" else a*1.16),
                       (on+BAR-.2,a*1.12),(on+BAR+.2,a),(58.8,a),(63.27,a*.79),(64,0)]
    voice = np.tile(original,4) * envelope(COUNT, keys)
    mix += voice[:,None]*pan(CHAIRS[name])
    send += voice * SENDS[name]
(WORK/"peaks.json").write_text(json.dumps(waves,separators=(',',':')))
# Give the listening copy a clean start without the room tail of the previous shot.
for section in [slice(0,32*RATE), slice(32*RATE,None)]:
    mix[section] += room_return(send[section])
    mix[section][-RATE//3:] *= np.linspace(1,0,RATE//3,dtype=np.float32)[:,None]
save(OUT/"B612-six-voices.wav",mix[32*RATE:].copy())

# Camera cues follow the source cut; keep the second half purely musical.
cue("amb_sun_corona",.07,.18,.61,4.12)
cue("sfx_tractor_beam_loop",5.86,.245,-.10,1.56)
cue("sfx_hatch_open",6.59,.263)
cue("sfx_thruster_loop",8.75,.27,0,4.23)
cue("sfx_thruster_loop",14.25,.14,.10,2.25)
cue("sfx_retro_pulse",17.50,.28,.12)
cue("sfx_retro_pulse",18.65,.22,-.12)
cue("sfx_landing_gear",22.29,.28,-.18)
cue("sfx_hatch_open",23.41,.26,.08)
cue("amb_rose_volcano",23.87,.18,.42,6.6)
cue("sfx_chime",26.72,.21,.33)
save(WORK/"film-score.wav",mix,-16.5)
