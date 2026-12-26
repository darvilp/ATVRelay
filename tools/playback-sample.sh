#!/usr/bin/env bash
# Create local media for TV acceptance. Requires FFmpeg with libx264, drawtext,
# flite, and DejaVu Sans. No network or third-party footage is used.
set -euo pipefail
out=${1:-build/playback-sample}
mkdir -p "$out"
out=$(cd "$out" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export XDG_CACHE_HOME="$work"
font_dir=${FONT_DIR:-/usr/share/fonts/truetype/dejavu}
bold="$font_dir/DejaVuSans-Bold.ttf"
mono="$font_dir/DejaVuSansMono.ttf"
test -r "$bold" && test -r "$mono" || { printf '%s\n' 'Set FONT_DIR to a directory with DejaVu fonts.' >&2; exit 1; }

# English voice tracks use distinct synthetic voices and identify themselves.
# Numbered cues in the middle of each five-second interval leave a visible gap.
printf 'WEBVTT\n\n' > "$work/captions.vtt"
for cue in {0..7}; do
    printf '00:00:%02d.300 --> 00:00:%02d.300\nCaptions on   /   Marker %d of 8\n\n' \
        "$((cue * 5))" "$((cue * 5 + 4))" "$((cue + 1))" >> "$work/captions.vtt"
done

cat > "$work/frame.filters" <<EOF
[0:v]drawbox=x=0:y=0:w=iw:h=8:color=0x83edda:t=fill,
drawtext=fontfile=$bold:text='ATVRelay':fontcolor=0x83edda:fontsize=29:x=65:y=58,
drawtext=fontfile=$mono:text='01    /    PLAYBACK CHECK':fontcolor=0xbdd2dc:fontsize=17:x=w-tw-66:y=67,
drawtext=fontfile=$mono:text='00\\:%{eif\\:trunc(t)\\:d\\:2}':fontcolor=0xf3f8fc:fontsize=116:x=(w-tw)/2:y=151,
drawbox=x=72:y=305:w=816:h=4:color=0x355569:t=fill,
drawtext=fontfile=$bold:text='●':fontcolor=0x83edda:fontsize=26:x='60+816*t/40':y=295,
drawtext=fontfile=$mono:text='0':fontcolor=0xbdd2dc:fontsize=16:x=68:y=334,
drawtext=fontfile=$mono:text='10':fontcolor=0xbdd2dc:fontsize=16:x=266:y=334,
drawtext=fontfile=$mono:text='20':fontcolor=0xbdd2dc:fontsize=16:x=470:y=334,
drawtext=fontfile=$mono:text='30':fontcolor=0xbdd2dc:fontsize=16:x=674:y=334,
drawtext=fontfile=$mono:text='40':fontcolor=0xbdd2dc:fontsize=16:x=878:y=334,
drawtext=fontfile=$bold:text='Choose Audio & CC to switch voices or captions':fontcolor=0x83edda:fontsize=20:x=(w-tw)/2:y=387[v];
[1:a]aresample=48000,apad=whole_dur=5,atrim=duration=5,aloop=loop=7:size=240000[a1];
[2:a]aresample=48000,apad=whole_dur=5,atrim=duration=5,aloop=loop=7:size=240000[a2]
EOF

ffmpeg -v error -nostdin -filter_complex_threads 1 -threads 1 \
    -f lavfi -i 'color=c=0x0a1d2a:size=960x540:r=24:d=40' \
    -f lavfi -i 'flite=voice=slt:text=You are listening to audio track one.' \
    -f lavfi -i 'flite=voice=kal:text=You are listening to audio track two.' \
    -i "$work/captions.vtt" -filter_complex_script "$work/frame.filters" \
    -map '[v]' -map '[a1]' -map '[a2]' -map 3:s:0 \
    -c:v libx264 -preset veryfast -crf 21 -pix_fmt yuv420p -threads:v 1 -g 24 \
    -c:a aac -b:a 64k -ar 48000 -ac 1 -c:s mov_text -movflags +faststart \
    -metadata title="ATVRelay playback check" \
    -metadata:s:a:0 handler_name='Voice one' -metadata:s:a:1 handler_name='Voice two' \
    -metadata:s:a:0 language=eng -metadata:s:a:1 language=eng -metadata:s:s:0 language=eng \
    -disposition:a:0 default -disposition:a:1 0 -disposition:s:0 0 -t 40 "$work/check.mp4"
cp "$work/check.mp4" "$out/ATVRelay-check.mp4"
cp "$work/captions.vtt" "$out/ATVRelay-check.vtt"

# Optional local copy for testing a different container and embedded SRT cues.
ffmpeg -v error -nostdin -threads 1 -i "$work/check.mp4" -map 0 -c copy -c:s srt \
    -metadata:s:a:0 title='Voice one' -metadata:s:a:1 title='Voice two' "$work/check.mkv"
cp "$work/check.mkv" "$out/ATVRelay-check.mkv"
printf 'Saved test media in %s\n' "$out"
