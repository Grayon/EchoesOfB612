#!/usr/bin/env python3
"""
《B-612 信号》(Echoes of B-612) 空间音频素材生成器
使用 NumPy、随项目提供的 CC0 乐器单音和 Python 标准库生成：
1. 6 条严格等长（16.0 秒）、90 BPM、F Lydian / C Major 温暖治愈系无缝循环单声道 WAV 分轨
2. 驾驶舱物理反馈音效（星铃、主推进器循环、反推制动脉冲、继电器咔哒、起落架缓冲、舱门气压、牵引光束循环）
3. 星球局部环境音（中心巨阳日冕涌动、玫瑰星火山呼气、深井洞窟水滴混响）
全部输出为 44100 Hz / 16-bit / 单声道 PCM WAV（适配 PICO Spatial SDK 3D 空间音源）。
"""

import array
import math
from pathlib import Path
import subprocess
import sys
import os
import random
import wave

SAMPLE_RATE = 44100
OUT_DIR = str(Path(__file__).resolve().parents[1] / "app/src/main/res/raw")


def midi_to_freq(midi_note: float) -> float:
    return 440.0 * (2.0 ** ((midi_note - 69.0) / 12.0))


def write_mono_wav(filepath: str, samples: list[float], target_peak: float = 0.85) -> None:
    os.makedirs(os.path.dirname(filepath), exist_ok=True)
    peak = max((abs(s) for s in samples), default=1.0)
    norm = target_peak / peak if peak > 1e-6 else 1.0
    if peak <= target_peak and target_peak == 0.85:
        norm = 1.0
    pcm = array.array("h", (
        max(-32768, min(32767, int(max(-1.0, min(1.0, s * norm)) * 32767)))
        for s in samples
    ))
    with wave.open(filepath, "w") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(SAMPLE_RATE)
        wf.writeframes(pcm.tobytes())
    print(f"Generated: {filepath} ({len(samples) / SAMPLE_RATE:.2f}s)")


def make_seamless_loop(samples: list[float], fade_sec: float = 0.35) -> list[float]:
    """Crossfade tail into head so noise-based loops wrap with zero click."""
    fade_len = min(int(fade_sec * SAMPLE_RATE), len(samples) // 4)
    if fade_len <= 1:
        return samples
    out_len = len(samples) - fade_len
    out = samples[:out_len]
    for i in range(fade_len):
        # Equal-power crossfade
        t = i / float(fade_len)
        w_head = math.sin(0.5 * math.pi * t)
        w_tail = math.cos(0.5 * math.pi * t)
        out[i] = out[i] * w_head + samples[out_len + i] * w_tail
    return out


def lowpass_filter(samples: list[float], cutoff_hz: float) -> list[float]:
    """Single-pole IIR lowpass filter."""
    rc = 1.0 / (2.0 * math.pi * cutoff_hz)
    dt = 1.0 / SAMPLE_RATE
    alpha = dt / (rc + dt)
    out = [0.0] * len(samples)
    y = 0.0
    for i, x in enumerate(samples):
        y += alpha * (x - y)
        out[i] = y
    return out


def highpass_filter(samples: list[float], cutoff_hz: float) -> list[float]:
    """Single-pole IIR highpass filter."""
    rc = 1.0 / (2.0 * math.pi * cutoff_hz)
    dt = 1.0 / SAMPLE_RATE
    alpha = rc / (rc + dt)
    out = [0.0] * len(samples)
    y = 0.0
    prev_x = 0.0
    for i, x in enumerate(samples):
        y = alpha * (y + x - prev_x)
        prev_x = x
        out[i] = y
    return out


def generate_music_stems() -> None:
    from music.render import render
    render(OUT_DIR)


def generate_sfx() -> None:
    rng = random.Random(612)

    # 1. sfx_chime.wav: Star-bell chime SFX (2.2s)
    chime_len = int(SAMPLE_RATE * 2.2)
    chime = [0.0] * chime_len
    bell_notes = [(0.0, 72), (0.14, 76), (0.28, 79), (0.42, 84)]
    for start_t, midi in bell_notes:
        s_idx = int(start_t * SAMPLE_RATE)
        freq = midi_to_freq(midi)
        for i in range(chime_len - s_idx):
            t = i / SAMPLE_RATE
            env = min(1.0, t / 0.008) * math.exp(-t * 2.3)
            chime[s_idx + i] += 0.35 * env * (
                math.sin(2.0 * math.pi * freq * t)
                + 0.4 * math.sin(2.0 * math.pi * freq * 2.0 * t) * math.exp(-t * 3.5)
            )
    write_mono_wav(os.path.join(OUT_DIR, "sfx_chime.wav"), chime)

    # 2. sfx_thruster_loop.wav: Main thruster low-frequency airflow rumble (4.0s seamless loop)
    fade_sec = 0.4
    raw_len = int(SAMPLE_RATE * (4.0 + fade_sec))
    white = [rng.uniform(-1.0, 1.0) for _ in range(raw_len)]
    rumble = lowpass_filter(lowpass_filter(white, 210.0), 160.0)
    air = highpass_filter(lowpass_filter(white, 900.0), 220.0)
    thruster = [0.0] * raw_len
    for i in range(raw_len):
        t = i / SAMPLE_RATE
        # Gentle turbine hum + turbulent airflow
        hum = (
            0.16 * math.sin(2.0 * math.pi * 55.0 * t)
            + 0.09 * math.sin(2.0 * math.pi * 82.5 * t)
            + 0.04 * math.sin(2.0 * math.pi * 110.0 * t)
        )
        mod = 0.88 + 0.12 * math.sin(2.0 * math.pi * 1.25 * t)
        thruster[i] = (rumble[i] * 2.4 + air[i] * 0.42 + hum) * mod
    write_mono_wav(
        os.path.join(OUT_DIR, "sfx_thruster_loop.wav"),
        make_seamless_loop(thruster, fade_sec),
        target_peak=0.78,
    )

    # 3. sfx_retro_pulse.wav: Retro-rocket / Match Velocity braking jet pulse (1.2s)
    retro_len = int(SAMPLE_RATE * 1.2)
    retro_noise = [rng.uniform(-1.0, 1.0) for _ in range(retro_len)]
    jet_band = highpass_filter(lowpass_filter(retro_noise, 1300.0), 180.0)
    jet_low = lowpass_filter(retro_noise, 180.0)
    retro = [0.0] * retro_len
    phase = 0.0
    for i in range(retro_len):
        t = i / SAMPLE_RATE
        env = min(1.0, t / 0.03) * math.exp(-t * 3.1)
        freq = 145.0 - 85.0 * min(1.0, t / 0.9)
        phase += 2.0 * math.pi * freq / SAMPLE_RATE
        retro[i] = env * (jet_band[i] * 1.15 + jet_low[i] * 2.2 + 0.35 * math.sin(phase))
    write_mono_wav(os.path.join(OUT_DIR, "sfx_retro_pulse.wav"), retro, target_peak=0.82)

    # 4. sfx_lever_click.wav: Wooden throttle / joystick tactile mechanical click (0.18s)
    click_len = int(SAMPLE_RATE * 0.18)
    click_noise = lowpass_filter([rng.uniform(-1.0, 1.0) for _ in range(click_len)], 1800.0)
    click = [0.0] * click_len
    for i in range(click_len):
        t = i / SAMPLE_RATE
        # Warm walnut wood body knock + subtle brass latch overtone
        wood = (
            0.75 * math.sin(2.0 * math.pi * 290.0 * t) * math.exp(-t * 48.0)
            + 0.45 * math.sin(2.0 * math.pi * 640.0 * t) * math.exp(-t * 68.0)
        )
        brass = 0.22 * math.sin(2.0 * math.pi * 1720.0 * t) * math.exp(-t * 90.0)
        transient = 0.55 * click_noise[i] * math.exp(-t * 110.0)
        click[i] = min(1.0, t / 0.0015) * (wood + brass + transient)
    write_mono_wav(os.path.join(OUT_DIR, "sfx_lever_click.wav"), click, target_peak=0.80)

    # 5. sfx_landing_gear.wav: Landing gear touchdown spring & hydraulic cushion (0.9s)
    gear_len = int(SAMPLE_RATE * 0.9)
    gear_noise = highpass_filter(lowpass_filter([rng.uniform(-1.0, 1.0) for _ in range(gear_len)], 1600.0), 300.0)
    gear = [0.0] * gear_len
    phase = 0.0
    for i in range(gear_len):
        t = i / SAMPLE_RATE
        thud_freq = 92.0 * math.exp(-t * 3.0) + 38.0
        phase += 2.0 * math.pi * thud_freq / SAMPLE_RATE
        thud = math.sin(phase) * min(1.0, t / 0.008) * math.exp(-t * 6.5)
        # Spring secondary settle around 0.12s
        spring_t = max(0.0, t - 0.10)
        spring = (
            0.35 * math.sin(2.0 * math.pi * 165.0 * spring_t) * math.exp(-spring_t * 12.0)
            if t >= 0.10 else 0.0
        )
        hydraulic = 0.45 * gear_noise[i] * min(1.0, t / 0.04) * math.exp(-t * 4.2)
        gear[i] = thud + spring + hydraulic
    write_mono_wav(os.path.join(OUT_DIR, "sfx_landing_gear.wav"), gear, target_peak=0.84)

    # 6. sfx_hatch_open.wav: Glass floor hatch pneumatic release & slide (1.1s)
    hatch_len = int(SAMPLE_RATE * 1.1)
    h_noise = [rng.uniform(-1.0, 1.0) for _ in range(hatch_len)]
    hiss = highpass_filter(lowpass_filter(h_noise, 4200.0), 900.0)
    slide = highpass_filter(lowpass_filter(h_noise, 550.0), 120.0)
    hatch = [0.0] * hatch_len
    for i in range(hatch_len):
        t = i / SAMPLE_RATE
        # Initial brass latch unclick
        latch = 0.45 * math.sin(2.0 * math.pi * 1180.0 * t) * math.exp(-t * 65.0)
        # Pneumatic decompression hiss (0.04s - 0.65s)
        hiss_env = (
            min(1.0, (t - 0.03) / 0.05) * math.exp(-(t - 0.03) * 4.8)
            if t >= 0.03 else 0.0
        )
        # Smooth glass rail slide (0.15s - 1.0s)
        slide_env = (
            math.sin(math.pi * min(1.0, (t - 0.15) / 0.85))
            if 0.15 <= t <= 1.0 else 0.0
        )
        motor = 0.18 * math.sin(2.0 * math.pi * (140.0 + 35.0 * t) * t) * slide_env
        hatch[i] = latch + 1.2 * hiss[i] * hiss_env + 0.9 * slide[i] * slide_env + motor
    write_mono_wav(os.path.join(OUT_DIR, "sfx_hatch_open.wav"), hatch, target_peak=0.80)

    # 7. sfx_tractor_beam_loop.wav: Boarding tractor beam warm low hum (3.0s exact seamless loop)
    beam_len = int(SAMPLE_RATE * 3.0)
    beam = [0.0] * beam_len
    for i in range(beam_len):
        t = i / SAMPLE_RATE
        # All frequencies are exact integer multiples of 1/3 Hz so loop boundary is mathematically exact
        lfo = 0.78 + 0.22 * math.sin(2.0 * math.pi * (2.0 / 3.0) * t)
        shimmer = 0.5 + 0.5 * math.sin(2.0 * math.pi * 2.0 * t)
        beam[i] = lfo * (
            0.48 * math.sin(2.0 * math.pi * 110.0 * t)
            + 0.26 * math.sin(2.0 * math.pi * 165.0 * t)
            + 0.15 * math.sin(2.0 * math.pi * 220.0 * t)
            + 0.08 * shimmer * math.sin(2.0 * math.pi * 440.0 * t)
        )
    write_mono_wav(os.path.join(OUT_DIR, "sfx_tractor_beam_loop.wav"), beam, target_peak=0.72)


def generate_ambient_loops() -> None:
    rng = random.Random(613)

    # 1. amb_sun_corona.wav: Central Sun deep plasma corona surge (6.0s seamless loop)
    fade_sec = 0.6
    sun_raw_len = int(SAMPLE_RATE * (6.0 + fade_sec))
    sun_white = [rng.uniform(-1.0, 1.0) for _ in range(sun_raw_len)]
    sun_sub = lowpass_filter(lowpass_filter(sun_white, 110.0), 85.0)
    sun_mid = highpass_filter(lowpass_filter(sun_white, 420.0), 90.0)
    sun = [0.0] * sun_raw_len
    for i in range(sun_raw_len):
        t = i / SAMPLE_RATE
        swell = 0.72 + 0.28 * math.sin(2.0 * math.pi * (1.0 / 3.0) * t)
        drone = (
            0.25 * math.sin(2.0 * math.pi * 36.0 * t)
            + 0.18 * math.sin(2.0 * math.pi * 54.0 * t)
            + 0.09 * math.sin(2.0 * math.pi * 72.0 * t)
        )
        sun[i] = swell * (sun_sub[i] * 3.2 + sun_mid[i] * 0.45 + drone)
    write_mono_wav(
        os.path.join(OUT_DIR, "amb_sun_corona.wav"),
        make_seamless_loop(sun, fade_sec),
        target_peak=0.76,
    )

    # 2. amb_rose_volcano.wav: B-612 Rose mini-volcano soft warm exhalation (5.0s seamless loop)
    fade_sec = 0.5
    vol_raw_len = int(SAMPLE_RATE * (5.0 + fade_sec))
    vol_white = [rng.uniform(-1.0, 1.0) for _ in range(vol_raw_len)]
    breath_air = highpass_filter(lowpass_filter(vol_white, 720.0), 160.0)
    warm_bed = lowpass_filter(vol_white, 140.0)
    volcano = [0.0] * vol_raw_len
    for i in range(vol_raw_len):
        t = i / SAMPLE_RATE
        # 2 gentle volcano breaths per 5.0s loop (0.4 Hz)
        exhale = 0.25 + 0.75 * (0.5 - 0.5 * math.cos(2.0 * math.pi * 0.4 * t)) ** 1.6
        ember = 0.10 * math.sin(2.0 * math.pi * 88.0 * t)
        volcano[i] = exhale * (breath_air[i] * 1.45 + warm_bed[i] * 1.35) + ember
    write_mono_wav(
        os.path.join(OUT_DIR, "amb_rose_volcano.wav"),
        make_seamless_loop(volcano, fade_sec),
        target_peak=0.72,
    )

    # 3. amb_well_cave.wav: Deep Well cavern water droplets & subtle reverb (6.0s seamless loop)
    cave_len = int(SAMPLE_RATE * 6.0)
    cave_fade = 0.4
    cave_noise_raw = lowpass_filter(
        [rng.uniform(-1.0, 1.0) for _ in range(int(SAMPLE_RATE * (6.0 + cave_fade)))],
        190.0,
    )
    cave = [s * 0.45 for s in make_seamless_loop(cave_noise_raw, cave_fade)]
    # Ensure exact cave_len
    cave = cave[:cave_len]

    # Add 5 crystalline water droplets with simple multi-tap cave echo (wrapped seamlessly)
    droplets = [
        (0.45, 920.0, 0.55),
        (1.65, 1180.0, 0.42),
        (2.80, 840.0, 0.50),
        (4.10, 1320.0, 0.38),
        (5.15, 980.0, 0.46),
    ]
    echo_taps = [(0.0, 1.0), (0.17, 0.45), (0.36, 0.24), (0.58, 0.12)]
    drop_dur = int(SAMPLE_RATE * 0.14)
    for start_t, base_f, amp in droplets:
        for delay_t, tap_gain in echo_taps:
            s_idx = int((start_t + delay_t) * SAMPLE_RATE)
            for i in range(drop_dur):
                t = i / SAMPLE_RATE
                # Classic rising pitch water-bubble droplet
                f = base_f * (1.0 + 0.55 * (t / 0.14))
                env = min(1.0, t / 0.004) * math.exp(-t * 28.0)
                idx = (s_idx + i) % cave_len
                cave[idx] += amp * tap_gain * env * math.sin(2.0 * math.pi * f * t)
    write_mono_wav(os.path.join(OUT_DIR, "amb_well_cave.wav"), cave, target_peak=0.78)


def main():
    # Blender includes NumPy. A plain macOS python3 can delegate just the
    # performance while keeping the existing one-command offline workflow.
    try:
        import numpy
    except ModuleNotFoundError:
        from glob import glob
        bundled = sorted(glob("/Applications/Blender.app/Contents/Resources/*/python/bin/python3.*"))
        python = os.environ.get("BLENDER_PYTHON") or next(
            (p for p in reversed(bundled) if Path(p).suffix[1:].isdigit()), None
        )
        if not python or Path(python).resolve() == Path(sys.executable).resolve():
            raise SystemExit("Music requires NumPy. Set BLENDER_PYTHON or install numpy.")
        subprocess.run([python, str(Path(__file__).resolve()), "--music-only"], check=True)
    else:
        generate_music_stems()
    if "--music-only" in sys.argv:
        return
    generate_sfx()
    generate_ambient_loops()
    print("All spatial audio stems, cockpit SFX, and planet ambient loops generated successfully.")


if __name__ == "__main__":
    main()
