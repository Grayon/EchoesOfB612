#!/bin/bash
# Compose the 1,920-frame master and combine the stereo score with it once.
set -euo pipefail
cd "$(dirname "$0")/../.."
w=app/build/showcase-work
out=app/build/showcase
mkdir -p "$w/module-cache" "$out"
ff=${FFMPEG:-ffmpeg}
for name in Home Rose Twilight Ring Well Ridge; do
  for ((i=1;i<=80;i++)); do
    path="$w/portraits/$name/$(printf '%04d' "$i").jpg"
    [[ -s "$path" ]] || { echo "Missing scene frame $path" >&2; exit 1; }
  done
done
swiftc -O -module-cache-path "$w/module-cache" tools/showcase/Film.swift -o "$w/cut"
"$w/cut" --proof 48
cp "$w/proof-0048.jpg" "$out/B612-cover.jpg"
"$w/cut" | "$ff" -nostdin -v error -y -f rawvideo -pixel_format bgra -s:v 1920x1080 -framerate 30 -i pipe:0 \
  -i "$w/film-score.wav" -map 0:v:0 -map 1:a:0 \
  -vf 'scale=out_color_matrix=bt709:out_range=tv,format=yuv420p' \
  -color_primaries bt709 -color_trc bt709 -colorspace bt709 -c:v libx264 -preset fast \
  -crf 18 -maxrate 14000k -bufsize 24000k -g 60 -threads 4 -c:a aac -b:a 224k \
  -metadata title="B-612 信号 · Echoes of B-612" -movflags +faststart "$w/finished.mp4"
"$ff" -xerror -v error -i "$w/finished.mp4" -map 0:v -map 0:a -f null - -progress pipe:1 > "$w/decode.log"
grep -qx 'frame=1920' "$w/decode.log"
grep -qx 'progress=end' "$w/decode.log"
mv "$w/finished.mp4" "$out/B612-showcase.mp4"
"$ff" -v error -nostdin -y -i "$out/B612-six-voices.wav" -codec:a libmp3lame -b:a 256k \
  -metadata title="B-612 信号 · 从一颗星到六颗星" -metadata album="Echoes of B-612" "$out/B612-six-voices.mp3"
node tools/showcase/assemble.mjs
