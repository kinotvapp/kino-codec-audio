#!/bin/bash
# Rebuilds app/libs/media3-decoder-ffmpeg-<media3>.aar: media3's FFmpeg audio extension, which Google
# does not publish to Maven. Run it again whenever app/build.gradle.kts moves to another media3 version
# (the extension subclasses media3 internals, so it must match the version the app uses).
#
# Usage: app/libs/build-ffmpeg-decoder.sh [work-dir]   (default work dir: ~/kino-ffmpeg-build, ~1.5 GB)
set -euo pipefail

MEDIA3_TAG="1.11.1"
FFMPEG_BRANCH="release/6.0"            # the branch media3's decoder_ffmpeg README is tested against
NDK="${NDK:-$HOME/Library/Android/sdk/ndk/28.2.13676358}"   # Kino's ndkVersion
HOST="${HOST:-darwin-x86_64}"         # the NDK's macOS toolchain (universal, also on Apple Silicon)
MIN_API=24                             # Kino's minSdk
# Only what Android devices commonly lack. MediaCodec already decodes AAC, MP3, FLAC, Opus and Vorbis.
# "mp3" is not for MP3: media3's FfmpegLibrary.getCodecName asks for the decoder named "mp3" for every MPEG
# audio layer (audio/mpeg, audio/mpeg-L1, audio/mpeg-L2), and FFmpeg's mp3 decoder decodes layers I and II
# too (it dispatches on each frame header). Android has no MP2 decoder, so that is what it is here for;
# "mp2" alone is never looked up ("No mp3 decoder available"). MP3 itself stays on MediaCodec, which comes
# first in Kino's renderer order (see FallbackRenderers.kt).
# NDK, HOST, DECODERS and OUT_AAR are overridable from the environment (the codec fixture builds "alac" on Linux).
read -ra DECODERS <<< "${DECODERS:-ac3 eac3 dca mlp truehd mp3}"

APP_LIBS="$(cd "$(dirname "$0")" && pwd)"
WORK="${1:-$HOME/kino-ffmpeg-build}"
mkdir -p "$WORK" && cd "$WORK"

[[ -d media ]] || git clone --depth 1 --branch "$MEDIA3_TAG" https://github.com/androidx/media.git media
[[ -d ffmpeg ]] || git clone --depth 1 --branch "$FFMPEG_BRANCH" https://github.com/FFmpeg/FFmpeg.git ffmpeg

MODULE="$WORK/media/libraries/decoder_ffmpeg/src/main"
ln -sfn "$WORK/ffmpeg" "$MODULE/jni/ffmpeg"
(cd "$MODULE/jni" && ./build_ffmpeg.sh "$MODULE" "$NDK" "$HOST" "$MIN_API" "${DECODERS[@]}")
(cd "$WORK/media" && ./gradlew -q :lib-decoder-ffmpeg:assembleRelease)

OUT="${OUT_AAR:-$APP_LIBS/media3-decoder-ffmpeg-$MEDIA3_TAG.aar}"
cp "$WORK/media/libraries/decoder_ffmpeg/buildout/outputs/aar/lib-decoder-ffmpeg-release.aar" "$OUT"
# Kino ships arm64-v8a + armeabi-v7a only (abiFilters); the x86 builds would just sit in git.
zip -q -d "$OUT" 'jni/x86/*' 'jni/x86_64/*'
[[ -n "${OUT_AAR:-}" ]] || cp "$WORK/ffmpeg/COPYING.LGPLv2.1" "$APP_LIBS/licenses/ffmpeg-LGPL-2.1.txt"
echo "Built $OUT from media3 $(git -C media rev-parse HEAD) + FFmpeg $(git -C ffmpeg rev-parse HEAD)"
echo "Update the commits in THIRD_PARTY_NOTICES.md if they changed."
