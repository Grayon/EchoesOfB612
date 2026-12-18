"""Homeward / 归航. A through-arranged stereo concert cue for the exhibition.

The 16-second game assets stay independent of this longer listening version.
The fifth phrase resolves to C6/9 so letting the last chord decay is natural.
"""
from pathlib import Path
import subprocess
import sys
import wave

import numpy as np

from master import CHAIRS, SENDS, FF, RATE, pan, room_return, save

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))
from music import players as p
from music.render import DESKS, perform, room

SOURCE = ROOT / "app/src/main/res/raw"
OUT = ROOT / "app/build/showcase"
BEAT = p.BEAT
N = p.FRAMES
SAMPLES = N*5+2*RATE


def levels(t, keys):
    times, values = zip(*keys)
    return np.interp(t, times, values).astype(np.float32)


def game(name):
    with wave.open(str(SOURCE / f"stem_{name}.wav"), "rb") as w:
        assert w.getparams()[:4] == (1, 2, RATE, N)
        return np.frombuffer(w.readframes(N), "<i2").astype(np.float32)/32768


def phrase(voice, notes, transfer):
    player, *controls = DESKS[voice]
    return perform(voice, (lambda: player(notes), *controls), transfer).astype(np.float32)



def piano(events):
    """Linear, half-pedaled part. A new strike damps its own string only."""
    signal = np.zeros(SAMPLES)
    next_on = {}
    for beat, length, key, touch in reversed(sorted(events)):
        start = round(RATE * BEAT * beat)
        duration = min(BEAT*length, next_on.get(key, 99)-beat*BEAT+.04)
        next_on[key] = beat*BEAT
        t = p.clock(min(duration+1.72, (SAMPLES-start)/RATE))
        tone = p.sample("felt", key, t, -1.65)
        phi = np.pi * 2 * p.hz(key) * t
        # Resinous low strings ring even after the damper catches the treble.
        wood = (np.sin(phi*.9991+.24) + .34*np.sin(phi*2.0019)) * p.ramp(t/.037)
        strike = tone * (.86+.14*touch) + wood*.30*np.exp(-t*.95)
        damper = np.exp(-np.maximum(t-duration, 0)*4.8)
        env = p.ramp(t/.0016)*damper*p.ramp((t[-1]-t)/.13)
        signal[start:start+len(t)] += strike * env * touch
    f = np.maximum(1., np.fft.rfftfreq(len(signal), 1/RATE))
    eq = 1/np.sqrt(1+(68/f)**6+(f/5950)**8)
    eq *= 1 - .25*np.exp(-.5*(np.log2(f/370)/.59)**2)
    signal = np.fft.irfft(np.fft.rfft(signal) * eq)
    signal *= .068 / p.rms(signal[:8*RATE])
    return signal.astype(np.float32)


# Piano takes the signal down an octave. Leave an empty beat after the first
# question, then answer in broken tenths. The harp takes the top of the arc.
KEYS = [
    (.106,2.22,64,.84),(1.528,.59,67,.62),(2.078,1.55,69,.93),
    (2.95,1.08,53,.38),(3.49,.96,60,.29),
    (4.013,3.19,55,.54),(4.084,1.26,67,.78),(5.51,.62,64,.56),
    (6.08,1.38,62,.71),(7.45,.45,59,.47),
    (8.03,2.61,52,.54),(8.068,2.21,59,.32),(8.14,1.23,64,.75),
    (9.59,.51,62,.55),(10.04,1.35,59,.66),(11.51,.52,62,.43),
    (12.00,2.57,57,.42),(12.065,1.47,60,.71),(13.48,.47,59,.39),
    (14.06,1.28,57,.59),(15.02,.41,60,.38),(15.57,.38,64,.38),
    (16.01,3.62,53,.48),(16.07,1.85,60,.35),(16.12,1.03,64,.75),
    (17.49,.49,69,.57),(18.035,1.30,72,.83),(19.54,.51,71,.45),
    (20.03,3.16,55,.41),(20.12,1.35,69,.73),(21.55,.52,67,.53),
    (22.13,1.23,62,.64),(23.43,.47,59,.35),
    # Under the music box, just two quiet answers.
    (27.11,.67,64,.38),(27.64,.39,60,.27),(30.96,1.03,59,.37),
    (38.59,1.12,60,.24),(39.06,.94,64,.37),(39.52,.49,67,.38),
    # The bridge moves around D minor while the reeds sing.
    (48.05,2.46,53,.60),(48.13,2.1,60,.38),(49.54,.60,64,.42),
    (51.07,1.4,69,.51),(51.57,.58,72,.43),(52.04,3.38,52,.51),
    (52.13,1.82,59,.39),(54.52,.59,67,.37),(55.13,.94,71,.55),
    (56.02,3.33,53,.53),(56.1,2.03,60,.40),(57.57,.73,64,.53),
    (59.04,.53,67,.48),(59.51,.51,69,.51),(60.09,1.65,67,.66),
    (61.54,1.41,64,.43),(62.08,1.46,60,.40),(63.55,.34,64,.31),
    (64.03,2.84,53,.57),(64.12,1.81,60,.37),(65.55,.53,64,.57),
    (66.12,.68,65,.58),(67.03,1.11,69,.58),(68.03,2.6,55,.58),
    (68.12,1.8,62,.54),(68.57,.93,67,.53),(69.08,1.03,72,.58),
    (70.09,.96,71,.52),(70.59,.53,67,.40),(71.06,.68,62,.43),
    # The ensemble gives the melody back to the piano. Stretch the last
    # four beats into the decay of C6/9. No pickup back into bar one.
    (96.028,2.82,53,.49),(96.095,2.41,60,.43),(96.14,1.32,76,.75),
    (97.583,.45,79,.51),(98.10,1.59,81,.78),(99.59,.43,76,.37),
    (100.02,2.95,55,.49),(100.10,1.37,79,.69),(101.54,.58,76,.57),
    (102.07,1.72,74,.65),(103.54,.42,71,.37),
    (104.03,2.62,52,.51),(104.10,1.43,67,.60),(105.57,.5,64,.41),
    (106.10,1.28,62,.52),(107.48,.40,59,.32),
    (108.08,2.57,57,.43),(108.15,1.33,64,.60),(109.55,.59,67,.44),
    (110.13,1.48,69,.68),(111.57,.47,72,.41),
    (112.09,3.8,55,.49),(112.15,1.67,62,.36),(112.23,1.6,69,.55),
    (113.70,.72,67,.39),(114.28,1.88,59,.29),(114.36,1.78,62,.49),
    (116.11,4.31,48,.47),(116.20,4.22,55,.36),(116.32,3.95,64,.58),
    (116.93,3.11,69,.31),(117.71,2.91,74,.24),(118.32,3.84,72,.35)
]


# Dm9 – Em7 – Fmaj9 – C/E – Dm9 – Gsus4 – G. A larger leap on the second
# breath answers the question in the piano. The last breath leaves room for
# the first note of the concert version of the six planetary signals.
SOLO = [
    (.18,1.31,65,.75,-14),(1.52,.51,64,.51,-4),(2.06,1.11,62,.61,-6),
    (3.63,.40,60,.44,-18),(4.05,1.86,59,.64,7),(6.07,.76,62,.57,-8),
    (6.87,1.13,64,.64,-10),(8.04,1.44,65,.77,-6),(9.53,.50,67,.56,-11),
    (10.02,1.73,69,.89,-18),(12.19,1.48,67,.71,5),(13.75,.69,64,.55,-6),
    (14.39,.90,60,.52,9),(15.93,.99,62,.67,-7),(16.93,.47,65,.55,-11),
    (17.43,1.04,69,.78,-4),(18.48,1.31,72,.85,-18),(20.11,1.13,69,.63,-10),
    (21.27,.63,67,.59,7),(21.94,1.24,62,.56,-7)
]
BASS = [
    (.03,2.95,38,.80),(3.03,.96,45,.54),(4.02,3.55,40,.79),
    (7.54,.51,43,.49),(7.99,3.07,41,.90),(11.05,.99,48,.58),
    (12.0,2.97,40,.78),(14.97,.91,43,.55),(15.96,1.93,38,.87),
    (17.93,1.10,45,.71),(19.03,.96,41,.63),(19.99,2.79,43,.89),
    (22.83,.85,47,.54)
]
CODA = [
    (.04,3.72,41,.80),(3.96,3.1,43,.79),(7.07,.91,47,.52),
    (7.98,3.38,40,.77),(11.43,.62,43,.54),(12.0,3.72,45,.81),
    (15.93,3.89,43,.72),(20.11,3.54,36,.60)
]


def strings(lines):
    parts = []
    for i, line in enumerate(lines):
        part = []
        for j, (key, span) in enumerate(zip(line, [4,4,4,4,4,2,1.76])):
            start = min(4*j,22)+.081*i
            part.append((start, span, key, (.69,.60,.72)[i]*(1.08 if j==4 else 1)))
        parts.append(part)
    return parts


def cascade():
    picks = [(.47,0,.60),(1.05,1,.53),(1.54,2,.44),(2.29,3,.67),
             (2.81,4,.49),(3.19,3,.53),(3.63,2,.36)]
    for bar, chord in enumerate(((57,62,65,69,76),(59,62,67,71,74),
                                (60,64,69,72,79),(60,64,67,72,76),
                                (57,60,65,69,76),(55,62,67,71,74))):
        for t, finger, touch in picks:
            yield (bar*4+t,1.23,chord[finger],touch)


def concert():
    transfer = room(612)
    mix = np.zeros((SAMPLES,2),np.float32)
    send = np.zeros(SAMPLES,np.float32)
    t = np.arange(N)/RATE
    joins = {}
    stems = {voice:game(voice) for voice in DESKS}

    def seat(index, voice, faders, events=None):
        start = index*N
        source = stems[voice] if events is None else phrase(voice, events, transfer)
        x = source*levels(t,faders)
        # Preserve the bow and the natural pickup across bar lines. Between
        # different charts, borrow the incoming players' own pre-roll. Swap
        # on a constant-power curve while the outgoing bar is still sounding.
        prev = joins.get(voice)
        if prev and prev[0] == index-1:
            _, old, last, level = prev
            if old is source:
                n = RATE//8
                x[:n] = source[:n]*np.linspace(level, float(levels(t[n-1],faders)), n)
            else:
                n = round(RATE * (.27 if voice in ("home","ridge") else .155))
                a = np.linspace(0, np.pi/2, n, dtype=np.float32)
                last[-n:] = last[-n:]*np.cos(a)+source[-n:]*faders[0][1]*np.sin(a)
        else:
            x *= p.ramp(t/.016)
        joins[voice] = (index,source,x,faders[-1][1])
        sections.append((voice,start,x))

    sections = []

    # Solo entrance and the sound of the first planet, still far away.
    seat(0,"home",[(0,0),(1.9,0),(5.2,.38),(10,.47),(13.3,.65),(16,.48)])
    seat(0,"ridge",[(0,0),(4.6,0),(6.8,.32),(13,.53),(16,.40)])
    seat(0,"ring",[(0,0),(3,0),(10,.29),(12,.52),(14,.34),(16,.20)])
    seat(1,"rose",[(0,.90),(6,1.02),(11,.94),(16,.72)])
    seat(1,"well",[(0,.66),(7,.86),(13,.71),(15.9,.38)])
    seat(1,"home",[(0,.5),(9,.68),(13,.82),(16,.62)])
    seat(1,"ridge",[(0,.50),(7,.72),(13,.80),(16,.68)])
    seat(1,"twilight",[(0,0),(4,.05),(8,.60),(12,.79),(16,.65)])
    seat(1,"ring",[(0,.17),(4,.21),(8,.44),(11,.67),(15,.48),(16,.19)])
    seat(2,"home",[(0,.64),(5,.82),(8,.68),(13,.95),(16,.82)],
         strings([(53,52,53,52,53,55,55),(60,59,60,60,60,60,59),(64,67,69,67,65,67,67)]))
    seat(2,"ridge",[(0,.71),(9,.83),(12,.95),(16,.82)],BASS)
    seat(2,"twilight",[(0,1.46),(5,1.55),(9,1.42),(12,1.56),(16,1.01)],SOLO)
    seat(2,"ring",[(0,.39),(5,.71),(9,.55),(12,.98),(15,.70)],list(cascade()))
    seat(2,"rose",[(0,.20),(6,.28),(11,.38),(15,.43)],
         [(3.14,.65,69,.41),(3.55,.38,72,.33),(7.1,.54,71,.36),
          (11.33,.86,76,.49),(14.08,.68,72,.35),(15.01,.53,67,.31),
          (19.04,.7,69,.51),(19.52,.48,76,.43),(22.62,.62,71,.40)])
    for name, amount in dict(home=.96,rose=1.04,twilight=1.02,ring=.89,well=.86,ridge=.92).items():
        seat(3,name,[(0,amount),(7,amount*.94),(12,amount*1.12),(14.4,amount),(16,amount*.65)])
    seat(4,"home",[(0,.66),(5,.56),(9,.68),(13,.48),(14,.43),(16,0)],
         strings([(53,55,52,57,55,52,52),(60,62,59,60,59,60,60),(64,67,67,64,62,67,64)]))
    seat(4,"ridge",[(0,.65),(6,.53),(9,.6),(13,.41),(14.5,.4),(16,0)],CODA)
    seat(4,"ring",[(0,.47),(5,.32),(9,.2),(10.7,0)])
    seat(4,"twilight",[(0,.64),(3,.53),(5,.58),(9,.35),(10.20,0)])
    for voice, start, x in sections:
        if joins[voice][2] is x:
            x *= p.ramp((16-t)/.56)
        mix[start:start+N] += x[:,None]*pan(CHAIRS[voice])
        send[start:start+N] += x*SENDS[voice]
    rolled = []
    for j,chord in enumerate([(53,60,64),(55,62,64),(52,59,62),(57,60,67),(53,60,69),(55,60,62)]):
        rolled.extend((72+4*j+.036*i,2.73,key,.39-.056*i) for i,key in enumerate(chord))
    keys = piano(KEYS+rolled)
    mix += keys[:,None] * pan(.045)
    send += keys*.43
    mix += room_return(send)
    mix[-2*RATE:] *= p.ramp(np.linspace(1,0,2*RATE))[:,None]
    return mix


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    path = OUT/"B612-homeward.wav"
    save(path, concert(), -16)
    subprocess.run([FF,"-nostdin","-loglevel","error","-y","-i",str(path),
        "-codec:a","libmp3lame","-b:a","256k","-metadata","title=归航 · Homeward",
        "-metadata","album=Echoes of B-612",str(path.with_suffix(".mp3"))],check=True)
