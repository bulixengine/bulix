#!/usr/bin/env sh
# BX-216 ② の分離器のテストの見本と、ffmpeg が書いた包みの一覧（独立の神託）を作る（計画書 §3.8 BX-216 ②。dev だけ）。
# 出力は core/src/test/resources/media/。ffmpeg 9 系（libx264・libvpx・libopus・libvorbis・libmp3lame を含むもの）で作った。
# 使い方: FFMPEG=/path/to/ffmpeg scripts/file-generation/make-demux-fixtures.sh
set -eu
FF="${FFMPEG:-ffmpeg}"
D="$(cd "$(dirname "$0")/../.." && pwd)/core/src/test/resources/media"
mkdir -p "$D" && cd "$D"
V='testsrc2=size=160x90:rate=15,format=yuv420p'
A='sine=f=440:r=48000,aformat=channel_layouts=stereo'
q="-hide_banner -loglevel error -y"
"$FF" $q -f lavfi -i "$V" -f lavfi -i "$A" -t 2 -c:v libx264 -profile:v high -g 10 -bf 2 -b:v 100k -c:a aac -b:a 64k -movflags +faststart h264_aac.mp4
"$FF" $q -i h264_aac.mp4 -c copy h264_aac_moovlast.mp4
"$FF" $q -i h264_aac.mp4 -c copy -movflags frag_keyframe+empty_moov+default_base_moof h264_aac_frag.mp4
"$FF" $q -f lavfi -i "$V" -f lavfi -i "$A" -t 2 -c:v libvpx-vp9 -g 10 -b:v 100k -deadline good -cpu-used 5 -c:a libopus -b:a 64k vp9_opus.webm
"$FF" $q -f lavfi -i "$V" -f lavfi -i "$A" -t 2 -c:v libvpx -g 10 -b:v 100k -c:a libvorbis -q:a 2 vp8_vorbis.webm
"$FF" $q -f lavfi -i "sine=f=440:r=44100" -t 2 -ac 2 -c:a libmp3lame -b:a 128k cbr.mp3
"$FF" $q -f lavfi -i "sine=f=440:r=44100" -t 2 -ac 2 -c:a libmp3lame -q:a 4 vbr.mp3
"$FF" $q -f lavfi -i "sine=f=440:r=22050" -t 2 -ac 1 -c:a libmp3lame -b:a 32k mpeg2_mono.mp3
"$FF" $q -f lavfi -i "sine=frequency=440:duration=2:sample_rate=48000" -ac 2 -c:a libopus -b:a 64k -fflags +bitexact -map_metadata -1 opus.ogg
"$FF" $q -f lavfi -i "sine=frequency=330:duration=2:sample_rate=44100" -ac 1 -c:a libvorbis -q:a 2 -fflags +bitexact -map_metadata -1 vorbis.ogg
for f in *.mp4 *.webm *.mp3 *.ogg; do "$FF" $q -i "$f" -map 0 -c copy -f framemd5 "$f.framemd5"; done
"$FF" $q -i h264_aac.mp4 -map 0:v -c copy -bsf:v h264_mp4toannexb -f framemd5 h264_aac.annexb.framemd5
# 復号した映像（yuv420p）のフレームごとの MD5（OS のデコーダの神託。BX-216 ③ の OsDecoderTest）
for f in h264_aac.mp4 vp9_opus.webm vp8_vorbis.webm; do "$FF" $q -i "$f" -map 0:v -pix_fmt yuv420p -f framemd5 "$f.decoded.framemd5"; done
