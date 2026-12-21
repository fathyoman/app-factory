#!/usr/bin/env python3
"""Measure the WAVs qa/chunk-player writes, without trusting the harness's own counters.

Same numbers for every file, so before and after are compared by one ruler:
  - duration_ms   how much audio actually reached the speaker
  - steps         jumps between neighbouring samples above -24 dBFS: a cut through a loud part of
                  the waveform. A cut that lands on a zero crossing is still lost audio but no
                  click, so this counts clicks, never cuts: missing_ms is what counts the loss.
  - max_step      the biggest such jump in raw sample units

    qa/chunk-player/measure.py /tmp/cp-out
"""
import sys, wave, os, math

CLICK_STEP = 2000     # ~ -24 dBFS between neighbouring samples: no 24 kHz speech does that
SEPARATION = 480      # 20 ms, so one cut is counted once


def measure(path):
    with wave.open(path, "rb") as w:
        rate = w.getframerate()
        raw = w.readframes(w.getnframes())
    s = [int.from_bytes(raw[i:i + 2], "little", signed=True) for i in range(0, len(raw), 2)]
    clicks = []
    for i in range(1, len(s)):
        step = abs(s[i] - s[i - 1])
        if step >= CLICK_STEP and (not clicks or i - clicks[-1][0] > SEPARATION):
            clicks.append((i, step))
    max_step = max((abs(s[i] - s[i - 1]) for i in range(1, len(s))), default=0)
    return {
        "file": os.path.basename(path),
        "rate": rate,
        "duration_ms": round(len(s) * 1000 / rate, 1),
        "steps": len(clicks),
        "click_ms": [round(i * 1000 / rate, 1) for i, _ in clicks],
        "max_step": max_step,
        "max_step_db": round(20 * math.log10(max_step / 32768.0), 1) if max_step else -120.0,
        "max_abs": max((abs(v) for v in s), default=0),
    }


def main(outdir):
    ref = measure(os.path.join(outdir, "reference.wav"))
    print("%-20s %11s %10s %7s %7s %9s  %s" % (
        "file", "dur_ms", "vs_ref", "steps", "maxstep", "maxstep_db", "click_at_ms"))
    print("%-20s %11.1f %10s %7d %7d %9.1f  %s" % (
        "reference", ref["duration_ms"], "-", ref["steps"], ref["max_step"], ref["max_step_db"], "-"))
    for name in ("before.wav", "before_end.wav", "after.wav"):
        p = os.path.join(outdir, name)
        if not os.path.exists(p):
            continue
        m = measure(p)
        print("%-20s %11.1f %10.1f %7d %7d %9.1f  %s" % (
            name, m["duration_ms"], m["duration_ms"] - ref["duration_ms"],
            m["steps"], m["max_step"], m["max_step_db"], m["click_ms"]))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "."))
