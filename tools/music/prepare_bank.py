"""Optional. Make the compact offline instrument bank from VSCO 2 CE.

Pass the folder containing the paths listed in sources.tsv. The instrument names
there refer to concert MIDI numbers, regardless of the source octave convention.
The game only needs the rendered music, never these individual recordings.
"""
from pathlib import Path
import csv
import os
import shutil
import subprocess
import sys
import wave

import numpy as np

HERE = Path(__file__).resolve().parent
RATE = 24000
FFMPEG = os.environ.get("FFMPEG", "ffmpeg")


def prepare(source, folder=HERE):
    output = folder / "tones"
    output.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(source / "LICENSE", folder / "VSCO-2-CE-LICENSE.txt")
    with (folder / "sources.tsv").open() as rows:
        for row in csv.DictReader(rows, delimiter="\t"):
            raw = subprocess.check_output([
                FFMPEG, "-v", "error", "-i", str(source / row["file"]), "-vn",
                "-ac", "1", "-ar", str(RATE), "-f", "f32le", "-",
            ])
            x = np.frombuffer(raw, "<f4").astype(float)
            start = round(RATE * float(row["start_ms"]) / 1000)
            x = x[start:start + round(RATE * float(row["seconds"]))]
            x *= np.minimum(1, np.arange(len(x)) / 64)
            x *= np.minimum(1, np.arange(len(x))[::-1] / (RATE * .14))
            x *= 28000 / np.max(np.abs(x))
            with wave.open(str(output / (row["tone"] + ".wav")), "wb") as w:
                w.setparams((1, 2, RATE, len(x), "NONE", "not compressed"))
                w.writeframes(np.rint(x).astype("<i2").tobytes())


if __name__ == "__main__":
    prepare(Path(sys.argv[1]))
