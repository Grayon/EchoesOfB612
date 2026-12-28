#!/usr/bin/env python3
"""
《B-612 信号》(Echoes of B-612) 空间音频素材生成器
使用 NumPy、随项目提供的 CC0 乐器单音和 Python 标准库生成：
1. 6 条严格等长（16.0 秒）、90 BPM、F Lydian / C Major 温暖治愈系无缝循环单声道 WAV 分轨
2. 驾驶舱与地表物理反馈音效（主引擎船体传导低频轰鸣、冷气氮气姿态推力器 RCS 喷射与电磁阀微点击、
   反推制动脉冲、星铃、沙漠/玄武岩脚步声、轻柔掌心菜单触感点击、起落架缓冲、舱门气压、牵引光束循环）
3. 星球局部环境音（中心巨阳日冕涌动、玫瑰星火山呼气、深井洞窟水滴混响）
支持 `--sfx-only`（仅极速重生成 `sfx_*.wav`）和 `--music-only`（仅生成音乐分轨）。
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


def biquad_filter(
    samples: list[float],
    b0: float,
    b1: float,
    b2: float,
    a1: float,
    a2: float,
) -> list[float]:
    """Direct Form II Transposed 2nd-order IIR biquad filter (12 dB/oct)."""
    out = [0.0] * len(samples)
    z1 = 0.0
    z2 = 0.0
    for i, x in enumerate(samples):
        y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        out[i] = y
    return out


def biquad_lowpass(samples: list[float], cutoff_hz: float, q: float = 0.7071) -> list[float]:
    w0 = 2.0 * math.pi * cutoff_hz / SAMPLE_RATE
    cos_w0 = math.cos(w0)
    alpha = math.sin(w0) / (2.0 * q)
    a0 = 1.0 + alpha
    b0 = ((1.0 - cos_w0) * 0.5) / a0
    b1 = (1.0 - cos_w0) / a0
    b2 = b0
    a1 = (-2.0 * cos_w0) / a0
    a2 = (1.0 - alpha) / a0
    return biquad_filter(samples, b0, b1, b2, a1, a2)


def biquad_highpass(samples: list[float], cutoff_hz: float, q: float = 0.7071) -> list[float]:
    w0 = 2.0 * math.pi * cutoff_hz / SAMPLE_RATE
    cos_w0 = math.cos(w0)
    alpha = math.sin(w0) / (2.0 * q)
    a0 = 1.0 + alpha
    b0 = ((1.0 + cos_w0) * 0.5) / a0
    b1 = -(1.0 + cos_w0) / a0
    b2 = b0
    a1 = (-2.0 * cos_w0) / a0
    a2 = (1.0 - alpha) / a0
    return biquad_filter(samples, b0, b1, b2, a1, a2)


def biquad_bandpass(samples: list[float], center_hz: float, q: float = 1.0) -> list[float]:
    """Constant 0 dB peak gain bandpass filter."""
    w0 = 2.0 * math.pi * center_hz / SAMPLE_RATE
    cos_w0 = math.cos(w0)
    alpha = math.sin(w0) / (2.0 * q)
    a0 = 1.0 + alpha
    b0 = alpha / a0
    b1 = 0.0
    b2 = -alpha / a0
    a1 = (-2.0 * cos_w0) / a0
    a2 = (1.0 - alpha) / a0
    return biquad_filter(samples, b0, b1, b2, a1, a2)


def apply_edge_fade(samples: list[float], fade_in_sec: float = 0.002, fade_out_sec: float = 0.012) -> list[float]:
    """Ensure crisp zero-crossing entry and click-free tail fadeout on one-shots."""
    n = len(samples)
    in_n = min(int(fade_in_sec * SAMPLE_RATE), n // 4)
    out_n = min(int(fade_out_sec * SAMPLE_RATE), n // 3)
    for i in range(in_n):
        samples[i] *= i / float(in_n)
    for i in range(out_n):
        samples[n - 1 - i] *= i / float(out_n)
    return samples


def generate_music_stems() -> None:
    from music.render import render
    render(OUT_DIR)


def generate_sfx() -> None:
    from music.events import render_events

    def emit_event(name, samples):
        write_mono_wav(os.path.join(OUT_DIR, name + ".wav"),
                       apply_edge_fade(samples, .005, .32), target_peak=.60)

    render_events(SAMPLE_RATE, emit_event)
    rng = random.Random(612)
    sin = math.sin
    exp = math.exp
    tanh = math.tanh
    two_pi = 2.0 * math.pi
    inv_sr = 1.0 / SAMPLE_RATE

    # 1. sfx_chime.wav: Star-bell chime SFX (2.2s)
    chime_len = int(SAMPLE_RATE * 2.2)
    chime = [0.0] * chime_len
    bell_notes = [(0.0, 72), (0.14, 76), (0.28, 79), (0.42, 84)]
    for start_t, midi in bell_notes:
        s_idx = int(start_t * SAMPLE_RATE)
        freq = midi_to_freq(midi)
        w1 = two_pi * freq
        w2 = two_pi * freq * 2.0
        for i in range(chime_len - s_idx):
            t = i * inv_sr
            env = min(1.0, t / 0.008) * exp(-t * 2.3)
            chime[s_idx + i] += 0.35 * env * (
                sin(w1 * t) + 0.4 * sin(w2 * t) * exp(-t * 3.5)
            )
    write_mono_wav(os.path.join(OUT_DIR, "sfx_chime.wav"), chime)

    # 2. sfx_thruster_loop.wav: Main Engine Hull-Conduction Rumble (4.0s seamless loop)
    # Vacuum-authentic: deep hull-conducted sub-bass structural vibration (38-115 Hz)
    # + warm combustion chamber harmonic resonance + gentle low-mid pressurized fuel-flow rumble,
    # strictly free of harsh white-noise hiss.
    rng_thruster = random.Random(61201)
    loop_sec = 4.0
    fade_sec = 0.45
    loop_len = int(SAMPLE_RATE * loop_sec)
    raw_len = loop_len + int(SAMPLE_RATE * fade_sec)
    white = [rng_thruster.uniform(-1.0, 1.0) for _ in range(raw_len)]
    # 4th-order sub-bass structural hull rumble (36-115 Hz)
    sub_bed = biquad_highpass(
        biquad_lowpass(biquad_lowpass(white, 118.0, q=0.82), 112.0, q=0.75),
        36.0,
        q=0.75,
    )
    # Warm low-mid pressurized fuel-flow rumble (140-440 Hz, steep rolloff above 480 Hz)
    # Gives tactile engine presence on headset near-ear speakers while staying 100% hiss-free.
    flow_bed = biquad_highpass(
        biquad_lowpass(biquad_lowpass(white, 440.0, q=0.76), 400.0, q=0.76),
        140.0,
        q=0.80,
    )
    # Slow organic combustion flutter envelope (< 3 Hz)
    churn_raw = lowpass_filter(lowpass_filter([rng_thruster.uniform(-1.0, 1.0) for _ in range(raw_len)], 3.2), 2.4)
    sub_loop = make_seamless_loop(sub_bed, fade_sec)[:loop_len]
    flow_loop = make_seamless_loop(flow_bed, fade_sec)[:loop_len]
    churn_loop = make_seamless_loop(churn_raw, fade_sec)[:loop_len]

    thruster = [0.0] * loop_len
    # All harmonic frequencies are exact multiples of 1/4.0 = 0.25 Hz -> zero boundary phase discontinuity.
    w42 = two_pi * 42.0
    w56 = two_pi * 56.0
    w73_5 = two_pi * 73.5
    w98 = two_pi * 98.0
    w112 = two_pi * 112.0
    w168 = two_pi * 168.0
    w224 = two_pi * 224.0
    w_lfo1 = two_pi * 0.5
    w_lfo2 = two_pi * 1.25
    for i in range(loop_len):
        t = i * inv_sr
        churn = 0.88 + 0.08 * sin(w_lfo1 * t) + 0.04 * sin(w_lfo2 * t) + 0.14 * churn_loop[i]
        # Warm combustion chamber & bulkhead harmonic modes
        chamber = (
            0.22 * sin(w42 * t)
            + 0.17 * sin(w56 * t + 0.4)
            + 0.14 * sin(w73_5 * t + 1.1)
            + 0.10 * sin(w98 * t + 0.2)
            + 0.07 * sin(w112 * t + 1.8)
            + 0.06 * sin(w168 * t + 0.7)
            + 0.03 * sin(w224 * t + 1.4)
        )
        raw_sample = (sub_loop[i] * 3.1 + flow_loop[i] * 1.65 + chamber) * churn
        thruster[i] = tanh(raw_sample * 1.18)
    # Final subsonic DC cleanup while preserving wrap continuity
    mean_val = sum(thruster) / loop_len
    thruster = [s - mean_val for s in thruster]
    write_mono_wav(
        os.path.join(OUT_DIR, "sfx_thruster_loop.wav"),
        thruster,
        target_peak=0.80,
    )

    # 3. sfx_rcs_hiss_loop.wav: Cold-Gas Nitrogen RCS Attitude Thruster Loop (2.5s seamless loop)
    # Crisp, dry, pressurized cold-gas valve hiss (tightly band-passed 850-4600 Hz + nozzle shimmer).
    rng_rcs = random.Random(61202)
    rcs_sec = 2.5
    rcs_fade = 0.35
    rcs_len = int(SAMPLE_RATE * rcs_sec)
    rcs_raw_len = rcs_len + int(SAMPLE_RATE * rcs_fade)
    rcs_white = [rng_rcs.uniform(-1.0, 1.0) for _ in range(rcs_raw_len)]
    # Steep 4th-order bandpass: 850 Hz HP -> 4600 Hz LP removes all engine-band low rumble & ultrasonic static
    rcs_core = biquad_lowpass(
        biquad_lowpass(
            biquad_highpass(biquad_highpass(rcs_white, 880.0, q=0.78), 850.0, q=0.72),
            4550.0,
            q=0.78,
        ),
        4600.0,
        q=0.72,
    )
    # High-pressure choked-nozzle shimmer resonances around 2.45 kHz and 3.65 kHz
    nozzle_a = biquad_bandpass(rcs_white, 2450.0, q=2.4)
    nozzle_b = biquad_bandpass(rcs_white, 3650.0, q=3.1)
    # Fast pneumatic pressure micro-flutter (8-16 Hz)
    flutter = biquad_lowpass([rng_rcs.uniform(-1.0, 1.0) for _ in range(rcs_raw_len)], 14.0, q=0.7)
    rcs_raw = [
        (rcs_core[i] * 1.35 + nozzle_a[i] * 0.42 + nozzle_b[i] * 0.28) * (0.91 + 0.24 * flutter[i])
        for i in range(rcs_raw_len)
    ]
    rcs_loop = make_seamless_loop(rcs_raw, rcs_fade)[:rcs_len]
    write_mono_wav(
        os.path.join(OUT_DIR, "sfx_rcs_hiss_loop.wav"),
        rcs_loop,
        target_peak=0.74,
    )

    # 4. sfx_rcs_valve_click.wav: Crisp Solenoid Micro-Valve Burst / Shutoff (0.14s)
    # Subtle metallic pneumatic solenoid click + tiny 40ms cold-gas puff.
    rng_valve = random.Random(61203)
    valve_len = int(SAMPLE_RATE * 0.14)
    valve_white = [rng_valve.uniform(-1.0, 1.0) for _ in range(valve_len)]
    valve_puff = biquad_lowpass(biquad_highpass(valve_white, 1150.0, q=0.8), 4700.0, q=0.8)
    valve = [0.0] * valve_len
    w_m1 = two_pi * 1420.0
    w_m2 = two_pi * 2680.0
    w_m3 = two_pi * 4120.0
    w_body = two_pi * 340.0
    for i in range(valve_len):
        t = i * inv_sr
        # Crisp metallic solenoid pin snap (0-18 ms)
        atk = min(1.0, t / 0.0008)
        solenoid = atk * (
            0.34 * sin(w_body * t) * exp(-t * 135.0)
            + 0.42 * sin(w_m1 * t) * exp(-t * 195.0)
            + 0.28 * sin(w_m2 * t) * exp(-t * 265.0)
            + 0.16 * sin(w_m3 * t) * exp(-t * 340.0)
        )
        # Tiny 40ms pressurized cold-gas micro-puff (starting at 3ms)
        if t >= 0.003:
            pt = t - 0.003
            puff_env = min(1.0, pt / 0.004) * exp(-pt * 56.0)
            puff = 0.95 * valve_puff[i] * puff_env
        else:
            puff = 0.0
        valve[i] = solenoid + puff
    write_mono_wav(
        os.path.join(OUT_DIR, "sfx_rcs_valve_click.wav"),
        apply_edge_fade(valve, 0.0006, 0.014),
        target_peak=0.76,
    )

    # 5. sfx_retro_pulse.wav: Deep Authoritative Retro-Brake Surge (1.1s)
    # Deep reverse-venting braking rumble + pressurized low-mid deceleration whoosh.
    rng_retro = random.Random(61204)
    retro_len = int(SAMPLE_RATE * 1.1)
    retro_white = [rng_retro.uniform(-1.0, 1.0) for _ in range(retro_len)]
    retro_sub = biquad_highpass(
        biquad_lowpass(biquad_lowpass(retro_white, 175.0, q=0.8), 150.0, q=0.75),
        34.0,
        q=0.75,
    )
    retro_vent = biquad_highpass(
        biquad_lowpass(biquad_lowpass(retro_white, 920.0, q=0.78), 780.0, q=0.75),
        210.0,
        q=0.8,
    )
    retro = [0.0] * retro_len
    phase_sub = 0.0
    phase_whoosh = 0.0
    for i in range(retro_len):
        t = i * inv_sr
        # Authoritative fast surge, sustained reverse thrust plateau (~0.06-0.28s), smooth decel vent
        surge_env = min(1.0, t / 0.022) * exp(-max(0.0, t - 0.14) * 3.0)
        punch_env = min(1.0, t / 0.012) * exp(-t * 9.5)
        f_sub = 46.0 + 68.0 * exp(-t * 4.5)
        f_whoosh = 120.0 + 230.0 * exp(-t * 2.8)
        phase_sub += two_pi * f_sub * inv_sr
        phase_whoosh += two_pi * f_whoosh * inv_sr
        vent_env = min(1.0, t / 0.045) * exp(-t * 2.55)
        sample = (
            retro_sub[i] * 3.1 * surge_env
            + retro_vent[i] * 1.25 * vent_env
            + 0.42 * punch_env * sin(phase_sub)
            + 0.16 * vent_env * sin(phase_whoosh)
        )
        retro[i] = tanh(sample * 1.15)
    write_mono_wav(
        os.path.join(OUT_DIR, "sfx_retro_pulse.wav"),
        apply_edge_fade(retro, 0.004, 0.06),
        target_peak=0.84,
    )

    # 6. sfx_footstep_sand.wav: Soft Desert Sand / Terracotta Step (0.22s)
    # Natural soft granular sand crunch + gentle boot weight thump (Sahara, B-612 Rose, Well).
    rng_sand = random.Random(61205)
    sand_len = int(SAMPLE_RATE * 0.22)
    sand_white = [rng_sand.uniform(-1.0, 1.0) for _ in range(sand_len)]
    # Soft warm granular sand band (420-2100 Hz, steep rolloff above 2.3 kHz -> earthy, never hissy)
    sand_grains = biquad_lowpass(
        biquad_lowpass(biquad_highpass(sand_white, 460.0, q=0.75), 2100.0, q=0.78),
        1950.0,
        q=0.72,
    )
    sand_dust = biquad_lowpass(biquad_highpass(sand_white, 130.0, q=0.75), 520.0, q=0.75)
    # Sparse deterministic micro-grain modulation for organic granular sand displacement
    grain_impulses = [rng_sand.uniform(0.30, 1.0) if rng_sand.random() < 0.022 else 0.0 for _ in range(sand_len)]
    grain_env = lowpass_filter(grain_impulses, 145.0)
    sand = [0.0] * sand_len
    phase = 0.0
    for i in range(sand_len):
        t = i * inv_sr
        # Soft cushioned boot weight thump into loose sand/terracotta
        thump_f = 52.0 + 38.0 * exp(-t * 30.0)
        phase += two_pi * thump_f * inv_sr
        thump = 0.34 * sin(phase) * min(1.0, t / 0.011) * exp(-t * 34.0)
        # Soft two-phase heel-sink + toe-shift granular sand displacement
        heel = exp(-((t - 0.036) / 0.026) ** 2)
        toe = 0.62 * exp(-((t - 0.105) / 0.044) ** 2)
        friction_env = heel + toe
        crunch = sand_grains[i] * friction_env * (0.48 + 2.4 * grain_env[i])
        body = sand_dust[i] * friction_env * 1.45
        sand[i] = thump + crunch + body
    write_mono_wav(
        os.path.join(OUT_DIR, "sfx_footstep_sand.wav"),
        apply_edge_fade(sand, 0.005, 0.028),
        target_peak=0.72,
    )

    # 7. sfx_footstep_rock.wav: Crisp Basalt / Metal Deck Step (0.18s)
    # Subtle dry rock/gravel crunch + light boot tap (Twilight, Ring, Ridge, Station, Shadow).
    rng_rock = random.Random(61206)
    rock_len = int(SAMPLE_RATE * 0.18)
    rock_white = [rng_rock.uniform(-1.0, 1.0) for _ in range(rock_len)]
    rock_grit = biquad_lowpass(
        biquad_lowpass(biquad_highpass(rock_white, 1150.0, q=0.8), 3700.0, q=0.78),
        3400.0,
        q=0.72,
    )
    rock_mid = biquad_bandpass(rock_white, 680.0, q=1.35)
    rock = [0.0] * rock_len
    phase = 0.0
    pebble_hits = ((0.012, 0.78), (0.033, 0.50), (0.058, 0.36), (0.086, 0.22))
    w_r1 = two_pi * 540.0
    w_r2 = two_pi * 1120.0
    for i in range(rock_len):
        t = i * inv_sr
        # Crisp dry boot sole tap on basalt stone / steel deck
        tap_f = 98.0 + 112.0 * exp(-t * 62.0)
        phase += two_pi * tap_f * inv_sr
        tap = min(1.0, t / 0.0020) * (
            0.56 * sin(phase) * exp(-t * 58.0)
            + 0.24 * sin(w_r1 * t) * exp(-t * 88.0)
            + 0.13 * sin(w_r2 * t) * exp(-t * 125.0)
        )
        # Subtle dry pebble/grit scuff
        grit_env = 0.26 * min(1.0, t / 0.004) * exp(-t * 32.0)
        for hit_t, hit_amp in pebble_hits:
            if t >= hit_t:
                dt_h = t - hit_t
                grit_env += hit_amp * exp(-dt_h * 105.0)
        rock[i] = tap + rock_grit[i] * grit_env * 0.78 + rock_mid[i] * grit_env * 0.52
    write_mono_wav(
        os.path.join(OUT_DIR, "sfx_footstep_rock.wav"),
        apply_edge_fade(rock, 0.0015, 0.020),
        target_peak=0.74,
    )

    # 8. sfx_ui_tick.wav: Gentle Tactile Glass/Wood UI Tick (0.08s)
    # Ultra-soft, pleasant tactile click ONLY for palm menu open (zero harsh hiss).
    tick_len = int(SAMPLE_RATE * 0.08)
    tick = [0.0] * tick_len
    w_wood = two_pi * 490.0
    w_glass1 = two_pi * 1560.0
    w_glass2 = two_pi * 2340.0
    for i in range(tick_len):
        t = i * inv_sr
        atk = min(1.0, t / 0.0018)
        wood = 0.52 * sin(w_wood * t) * exp(-t * 92.0)
        glass = (
            0.34 * sin(w_glass1 * t) * exp(-t * 105.0)
            + 0.18 * sin(w_glass2 * t) * exp(-t * 135.0)
        )
        tick[i] = atk * (wood + glass)
    write_mono_wav(
        os.path.join(OUT_DIR, "sfx_ui_tick.wav"),
        apply_edge_fade(tick, 0.001, 0.012),
        target_peak=0.62,
    )

    # 9. sfx_lever_click.wav: Wooden throttle / joystick tactile mechanical click (0.18s)
    click_len = int(SAMPLE_RATE * 0.18)
    click_noise = lowpass_filter([rng.uniform(-1.0, 1.0) for _ in range(click_len)], 1800.0)
    click = [0.0] * click_len
    for i in range(click_len):
        t = i * inv_sr
        # Warm walnut wood body knock + subtle brass latch overtone
        wood = (
            0.75 * sin(two_pi * 290.0 * t) * exp(-t * 48.0)
            + 0.45 * sin(two_pi * 640.0 * t) * exp(-t * 68.0)
        )
        brass = 0.22 * sin(two_pi * 1720.0 * t) * exp(-t * 90.0)
        transient = 0.55 * click_noise[i] * exp(-t * 110.0)
        click[i] = min(1.0, t / 0.0015) * (wood + brass + transient)
    write_mono_wav(os.path.join(OUT_DIR, "sfx_lever_click.wav"), click, target_peak=0.80)

    # 10. sfx_landing_gear.wav: Landing gear touchdown spring & hydraulic cushion (0.9s)
    gear_len = int(SAMPLE_RATE * 0.9)
    gear_noise = highpass_filter(lowpass_filter([rng.uniform(-1.0, 1.0) for _ in range(gear_len)], 1600.0), 300.0)
    gear = [0.0] * gear_len
    phase = 0.0
    for i in range(gear_len):
        t = i * inv_sr
        thud_freq = 92.0 * exp(-t * 3.0) + 38.0
        phase += two_pi * thud_freq * inv_sr
        thud = sin(phase) * min(1.0, t / 0.008) * exp(-t * 6.5)
        # Spring secondary settle around 0.12s
        spring_t = max(0.0, t - 0.10)
        spring = (
            0.35 * sin(two_pi * 165.0 * spring_t) * exp(-spring_t * 12.0)
            if t >= 0.10 else 0.0
        )
        hydraulic = 0.45 * gear_noise[i] * min(1.0, t / 0.04) * exp(-t * 4.2)
        gear[i] = thud + spring + hydraulic
    write_mono_wav(os.path.join(OUT_DIR, "sfx_landing_gear.wav"), gear, target_peak=0.84)

    # 11. sfx_hatch_open.wav: Glass floor hatch pneumatic release & slide (1.1s)
    hatch_len = int(SAMPLE_RATE * 1.1)
    h_noise = [rng.uniform(-1.0, 1.0) for _ in range(hatch_len)]
    hiss = highpass_filter(lowpass_filter(h_noise, 4200.0), 900.0)
    slide = highpass_filter(lowpass_filter(h_noise, 550.0), 120.0)
    hatch = [0.0] * hatch_len
    for i in range(hatch_len):
        t = i * inv_sr
        # Initial brass latch unclick
        latch = 0.45 * sin(two_pi * 1180.0 * t) * exp(-t * 65.0)
        # Pneumatic decompression hiss (0.04s - 0.65s)
        hiss_env = (
            min(1.0, (t - 0.03) / 0.05) * exp(-(t - 0.03) * 4.8)
            if t >= 0.03 else 0.0
        )
        # Smooth glass rail slide (0.15s - 1.0s)
        slide_env = (
            sin(math.pi * min(1.0, (t - 0.15) / 0.85))
            if 0.15 <= t <= 1.0 else 0.0
        )
        motor = 0.18 * sin(two_pi * (140.0 + 35.0 * t) * t) * slide_env
        hatch[i] = latch + 1.2 * hiss[i] * hiss_env + 0.9 * slide[i] * slide_env + motor
    write_mono_wav(os.path.join(OUT_DIR, "sfx_hatch_open.wav"), hatch, target_peak=0.80)

    # 12. sfx_tractor_beam_loop.wav: Boarding tractor beam warm low hum (3.0s exact seamless loop)
    beam_len = int(SAMPLE_RATE * 3.0)
    beam = [0.0] * beam_len
    for i in range(beam_len):
        t = i * inv_sr
        # All frequencies are exact integer multiples of 1/3 Hz so loop boundary is mathematically exact
        lfo = 0.78 + 0.22 * sin(two_pi * (2.0 / 3.0) * t)
        shimmer = 0.5 + 0.5 * sin(two_pi * 2.0 * t)
        beam[i] = lfo * (
            0.48 * sin(two_pi * 110.0 * t)
            + 0.26 * sin(two_pi * 165.0 * t)
            + 0.15 * sin(two_pi * 220.0 * t)
            + 0.08 * shimmer * sin(two_pi * 440.0 * t)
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
    if "--sfx-only" in sys.argv:
        generate_sfx()
        print("All cockpit and surface SFX generated successfully (--sfx-only).")
        return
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
