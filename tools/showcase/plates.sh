#!/bin/bash
# Cut the device capture at native aspect. The editor handles framing.
set -euo pipefail
cd "$(dirname "$0")/../.."
work=app/build/showcase-work
source_clip=app/build/validation/b612-boarding.mp4
test -s "$source_clip"
ffmpeg_bin=${FFMPEG:-ffmpeg}
function extract_b612_shot() {
  local name=$1 start=$2 rate=$3 frames=$4 width=$5
  mkdir -p "$work/footage/$name"
  "$ffmpeg_bin" -v error -nostdin -y -ss "$start" -threads 3 -i "$source_clip" -an \
   -vf "fps=$rate,scale=$width:-2:flags=lanczos" -frames:v "$frames" -start_number 0 \
   -threads 3 -q:v 2 "$work/footage/$name/%04d.jpg"
  test -s "$work/footage/$name/$(printf '%04d' $((frames-1))).jpg"
  echo "$name $frames frames"
}
extract_b612_shot pier 6.43 30 320 1440
source_clip=app/build/validation/b612-landing.mp4
extract_b612_shot orbit 16.99 15 240 1120
extract_b612_shot descent 40.92 20 160 1440
source_clip=app/build/validation/b612-journey-final.mp4
extract_b612_shot end 86.4 30 160 1440
