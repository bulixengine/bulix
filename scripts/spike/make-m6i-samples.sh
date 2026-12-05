#!/usr/bin/env bash
# M6i ① のスパイクの見本を作る（dev だけ。見本は配布用の枝に入れない。決定 CC）。
# 10 秒・1080p30 の試験の模様に時間方向のノイズを足し（実写に近い符号量にする）、H.264+AAC の MP4・VP9+Opus の WebM・MP3・Opus と、
# スパイクが読む生の流れ（Annex B〈AUD つき〉・IVF・ADTS）を書く。音は 440 Hz と 660 Hz の和に弱いノイズ。
# 使い方: scripts/spike/make-m6i-samples.sh <出力のディレクトリ>   （ffmpeg は PATH か環境変数 FFMPEG）
set -euo pipefail
out="${1:?出力のディレクトリ}"
ff="${FFMPEG:-ffmpeg}"
mkdir -p "$out"
cd "$out"
V='testsrc2=size=1920x1080:rate=30,noise=alls=12:allf=t+u,format=yuv420p'
A='aevalsrc=0.3*sin(2*PI*440*t)+0.2*sin(2*PI*660*t)+0.05*random(0):s=48000:c=stereo'
q=(-hide_banner -loglevel error -y)
"$ff" "${q[@]}" -f lavfi -i "$V" -f lavfi -i "$A" -t 10 -c:v libx264 -preset medium -profile:v high -b:v 8M -maxrate 10M -bufsize 16M \
  -x264-params aud=1 -c:a aac -b:a 128k -movflags +faststart h264_1080p30.mp4
"$ff" "${q[@]}" -i h264_1080p30.mp4 -c:v copy -bsf:v h264_mp4toannexb -an -f h264 h264_1080p30.h264
"$ff" "${q[@]}" -i h264_1080p30.mp4 -c:a copy -vn -f adts aac_48k.adts
"$ff" "${q[@]}" -f lavfi -i "$V" -f lavfi -i "$A" -t 10 -c:v libvpx-vp9 -b:v 5M -deadline good -cpu-used 4 -row-mt 1 -c:a libopus -b:a 128k vp9_1080p30.webm
"$ff" "${q[@]}" -i vp9_1080p30.webm -c:v copy -an -f ivf vp9_1080p30.ivf
"$ff" "${q[@]}" -f lavfi -i "$A" -t 10 -ar 44100 -c:a libmp3lame -b:a 192k sample_44k.mp3
"$ff" "${q[@]}" -f lavfi -i "$A" -t 10 -c:a libopus -b:a 128k sample_48k.opus
ls -l
