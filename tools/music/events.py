"""One-shot object emitters, rendered offline on the same grid as the six players."""
import math
import random


def render_events(rate, emit):
    beat = 60.0 / 90

    def strike(out, start, note, gain, decay, bell=False):
        """A plucked string with a faster-decaying, slightly stretched bell crown."""
        offset = round(start * rate)
        step = math.tau * 440 * 2 ** ((note - 69) / 12) / rate
        upper = 3.009 if bell else 2.002
        for i in range(min(len(out) - offset, round(6 * decay * rate))):
            phase = i * step
            t = i / rate
            env = min(1., t / .007) * math.exp(-t / decay)
            tone = math.sin(phase) + .29 * math.sin(upper * phase) * env
            out[offset + i] += gain * env * (tone + .16 * math.sin(phase * 4.017) * env**3)

    def echo(out, delay, gain):
        lag = round(delay * rate)
        for i in range(lag, len(out)):
            out[i] += out[i - lag] * gain

    # The bloom reaches its suspended ninth just as the third ripple clears the crystal.
    light = [0.] * round(3.5 * rate)
    for n, pitch in enumerate([55, 64, 69, 74, 79, 83, 88]):
        strike(light, beat * n / 4, pitch, 1 - .072*n, .43 + .04*n, n >= 3)
    echo(light, beat / 2, .22)
    echo(light, .091, .16)
    emit('sfx_awaken', light)

    # Turntable flutter affects only this local response. The orchestra stays in phase.
    sunset = [0.] * (8 * rate)
    rng = random.Random(44)
    groove = 0.
    for i in range(len(sunset)):
        t = i / rate
        groove = .82 * groove + rng.uniform(-.024, .024)
        warp = t + .00057 * math.sin(math.tau*t/1.8)
        brass = sum(math.sin(math.tau * f * warp) for f in (98., 220., 329.63, 392.65))
        warmth = math.tanh(.43 * brass) * min(1., t / .64)
        sunset[i] = (.69 * warmth + groove) * math.exp(-t / 3.3)
    for n, pitch in enumerate([55, 67, 76, 79]):
        strike(sunset, .12 + beat * n / 2, pitch, .44, 1.24)
    echo(sunset, beat * .75, .26)
    emit('sfx_sunset', sunset)

    # Shortwave carrier beating against the bells, followed by an answering echo.
    night = [0.] * (8 * rate)
    for n, pitch in zip([0., .25, 1.5, 4., 4.5, 7.], [76, 88, 83, 79, 86, 76]):
        strike(night, beat * n, pitch, .64 if pitch < 84 else .33, .65, True)
    for i in range(3 * rate):
        t = i / rate
        gate = (.5 + .5 * math.sin(math.tau * t * 3)) ** 3
        night[i] += .082 * gate * math.sin(math.tau*(659.25*t + .39*math.sin(t*12))) * (1-t/3)
    echo(night, beat * .75, .39)
    echo(night, .081, .21)
    emit('sfx_shortwave', night)
