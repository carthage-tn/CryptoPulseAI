"""
Guards the training pipeline before it touches real data:
  1. On a pure random walk the model must NOT beat the baseline (no look-ahead leakage).
  2. On data with a planted momentum effect it MUST beat the baseline (it can learn).
"""
import json
import os
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))


def run(signal):
    out = tempfile.mkdtemp()
    subprocess.run([sys.executable, os.path.join(HERE, "train.py"), "--synthetic", "--signal", str(signal), "--out", out],
                   check=True, stdout=subprocess.DEVNULL)
    return json.load(open(os.path.join(out, "metrics.json")))


def main():
    rw = run(0.0)
    for h in rw["horizons"]:
        if h["beats_baseline"]:
            raise SystemExit("LEAK? random walk beats baseline at %dd (%.3f vs %.3f)" % (h["days"], h["accuracy"], h["baseline"]))
    print("random walk: no false edge  OK")
    sig = run(0.35)
    h1 = [h for h in sig["horizons"] if h["days"] == 21][0]
    if not h1["beats_baseline"]:
        raise SystemExit("model failed to detect planted signal at 21d (%.3f vs %.3f)" % (h1["accuracy"], h1["baseline"]))
    print("planted signal detected at 21d: %.3f vs %.3f  OK" % (h1["accuracy"], h1["baseline"]))


if __name__ == "__main__":
    main()
