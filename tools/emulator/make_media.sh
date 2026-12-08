#!/usr/bin/env bash
# Builds a tiny local test site: one mp4, one HLS stream with two qualities, and a page that offers both.
set -euo pipefail
OUT="$1"; mkdir -p "$OUT/hls/q240" "$OUT/hls/q480"
mk() { # name size
  ffmpeg -loglevel error -y -f lavfi -i "testsrc=size=$2:rate=15" -f lavfi -i "sine=frequency=440" -t 8 \
    -c:v libx264 -preset ultrafast -pix_fmt yuv420p -c:a aac -f hls -hls_time 2 -hls_list_size 0 \
    -hls_playlist_type vod -hls_segment_filename "$OUT/hls/$1/seg%d.ts" "$OUT/hls/$1/index.m3u8"
}
mk q240 320x240
mk q480 640x480
printf '#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=300000,RESOLUTION=320x240\nq240/index.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x480\nq480/index.m3u8\n' > "$OUT/hls/master.m3u8"
ffmpeg -loglevel error -y -f lavfi -i "testsrc=size=320x240:rate=15" -f lavfi -i "sine=frequency=330" -t 5 \
  -c:v libx264 -preset ultrafast -pix_fmt yuv420p -c:a aac -movflags +faststart "$OUT/clip.mp4"
cat > "$OUT/index.html" <<'HTML'
<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Deeper test page</title></head>
<body><h1>Deeper test page</h1>
<video src="clip.mp4" controls width="300"></video>
<p><a href="hls/master.m3u8">Stream (HLS)</a></p>
</body></html>
HTML

# A static MPEG-DASH stream: separate picture and sound, SegmentTemplate with a timeline.
mkdir -p "$OUT/dash"
ffmpeg -loglevel error -y -f lavfi -i "testsrc=size=320x240:rate=15" -f lavfi -i "sine=frequency=550" -t 8 \
  -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 30 -c:a aac -f dash -seg_duration 2 \
  -use_template 1 -use_timeline 1 -adaptation_sets "id=0,streams=v id=1,streams=a" "$OUT/dash/dashclip.mpd"

# Files for the interruption tests (random, so a wrongly joined file cannot pass the checksum).
for name in killed offline wifionly updated rebooted; do
  head -c $((12 * 1024 * 1024)) /dev/urandom > "$OUT/$name.bin"
done
head -c $((300 * 1024 * 1024)) /dev/urandom > "$OUT/large.bin"
