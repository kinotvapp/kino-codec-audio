# Kino Audio Codecs

A Kino **codec app**: a small Android app that decodes audio formats in its own process and hands the PCM to
[Kino](https://kinotvapp.github.io/kino-plugins/) over an open AIDL contract (`contract/`, Apache-2.0, see `contract/PROTOCOL.md`).
The decoder is FFmpeg, through media3's `decoder_ffmpeg` 1.11.1 extension, built from source with only these decoders:

| MIME type | FFmpeg decoder | Needs from the container (`CodecFormat.initData`) |
|---|---|---|
| `audio/alac` | alac | `[0]` = ALAC magic cookie (24 bytes) |
| `audio/flac` | flac | any entry holding STREAMINFO (34 bytes, optionally `fLaC` + block header) |
| `audio/opus` | opus | `[0]` = `OpusHead` (pre-skip is read from it by FFmpeg) |
| `audio/vorbis` | vorbis | `[0]` = identification header, `[1]` = setup header |

Kino's own FFmpeg build already carries ac3, eac3, dca, mlp, truehd and mp3. ALAC is the format nobody else decodes;
FLAC, Opus and Vorbis are here as a retry target for devices whose own decoder fails on them.
Output is always 16-bit PCM, little-endian, interleaved; up to 8 channels, 8-384 kHz.

How a packet is handled: one access unit in, whatever PCM it produced out (possibly empty for Vorbis/Opus priming or pre-skip
samples). A decode that hangs or errors throws, so Kino drops the codec instead of getting audio out of step.
`supports()` answers `SUPPORT_HANDLED` only when the init data FFmpeg needs is present and well formed.

Patent-encumbered formats (AAC, DTS:X, AC-4, MPEG-H) are deliberately **not** included.

## Build

1. Build the FFmpeg-enabled media3 extension **on Linux** (WSL is fine; NDK r28c, JDK 21 and the Android SDK are needed):

   ```
   tools/wsl-build.sh        # clones media3 1.11.1 + FFmpeg release/6.0, writes app/libs/media3-decoder-ffmpeg-audio.aar
   ```

   `NDK`, `JAVA_HOME`, `ANDROID_HOME` can be overridden. The AAR is not committed (reproducible with the script).
   It is built with `DECODERS="alac flac opus vorbis"`, ABIs arm64-v8a and armeabi-v7a only.
2. `./gradlew assembleDebug` -> `app/build/outputs/apk/debug/app-debug.apk` (needs `sdk.dir` in `local.properties`).
   `./gradlew testDebugUnitTest` runs the init-data/format checks.

Release signing is not set up here; only debug signing is configured.

## Install it in Kino

`kino-plugin.json` is the plugin manifest (type `codec`, apiVersion 39). It has **no `apk` block yet**: the `url` and `sha256`
only exist once a release APK is published. After publishing, add:

```json
"apk": { "url": "https://.../kino-codec-audio-1.0.0.apk", "sha256": "<sha256 of that exact file>" }
```

(use the same shape as the other plugins that ship a companion APK) and publish the manifest.

## Licences

- FFmpeg (release/6.0) is **LGPL-2.1-or-later**. It is configured without `--enable-gpl` or `--enable-nonfree`, and only the four decoders
  above (plus swresample) are compiled in. Text: `licenses/ffmpeg-LGPL-2.1.txt`. The exact source is fetched by `tools/wsl-build.sh`
  (commits are printed at the end), so anyone can rebuild the native library with a modified FFmpeg and re-link the app.
- media3 (`decoder_ffmpeg`, `decoder`, `common`): Apache-2.0.
- `contract/`: Apache-2.0 (`contract/LICENSE`), copied verbatim from Kino.
- ALAC (Apple, open-sourced), FLAC, Opus and Vorbis are royalty-free formats.
- This app's own code (`app/src`, `tools/`) is **Apache-2.0** (`LICENSE`, Copyright 2026 kinotvapp), while the bundled FFmpeg is **LGPL-2.1-or-later** (built without `--enable-gpl`); its licence text ships inside the APK (`assets/licenses/ffmpeg-LGPL-2.1.txt`).
