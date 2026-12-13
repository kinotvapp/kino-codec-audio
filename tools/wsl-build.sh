#!/bin/bash
# Builds libs/media3-decoder-ffmpeg-audio.aar inside WSL/Linux (never on a small VM). Needs NDK r28c + JDK 21 + Android SDK.
set -euo pipefail
export JAVA_HOME="${JAVA_HOME:-$HOME/jdk-21.0.13.1+2}"; export PATH="$JAVA_HOME/bin:$PATH"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/sdk}"
export NDK="${NDK:-$HOME/android-ndk-r28c}" HOST=linux-x86_64
export DECODERS="alac flac opus vorbis"
here="$(cd "$(dirname "$0")" && pwd)"
export OUT_AAR="${OUT_AAR:-$here/../app/libs/media3-decoder-ffmpeg-audio.aar}"
exec "$here/build-ffmpeg-decoder.sh" "${1:-$HOME/kino-codec-audio-build}"
