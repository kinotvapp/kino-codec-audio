# Kino external codec protocol (v1)

Apache-2.0 (full text in `LICENSE`, next to this file). The rest of Kino is GPL-3.0-or-later; this contract stays Apache-2.0 so
third parties can implement it. Copy this folder's `aidl/` and `kotlin/` verbatim into your project (AIDL package
`com.arkiv.player.codec.contract`). Like `resolver-contract/`, the protocol is **open**: nothing here checks who signed the other side.

This is the wire-level contract for the developer of a **codec app**: a companion APK whose decoder runs in its own process.
v1 covers **audio** only: access units in, 16-bit PCM out.

## Who implements what

A plugin of type `codec` declares the package of a codec app. Kino looks for that package's `<service>` with an `<intent-filter>`
action `CodecWire.ACTION_CODEC` and a `<meta-data>` `CodecWire.META_MIME_TYPES` listing the MIME types it decodes, then binds it
and calls `IExternalCodec`. **Only packages declared by an active `codec` plugin are ever bound.**

```xml
<service android:name=".MyCodecService" android:exported="true">
  <intent-filter><action android:name="com.arkiv.player.action.CODEC" /></intent-filter>
  <meta-data android:name="com.arkiv.player.meta.CODEC_MIME_TYPES" android:value="audio/alac,audio/x-my-codec" />
</service>
```

`META_MIME_TYPES` is a comma list: entries are trimmed and lowercased, each must match `[a-z0-9.+-]+/[a-z0-9.+-]+`, invalid
entries are dropped, at most 32 are read (`CodecWire.parseMimeTypesMeta`).

## The call order

`protocolVersion()` -> `supports(format)` -> `openAudio(format)` -> `outputFormat()` -> `decode()`* -> `flush()` (after a seek, any
number of times) -> `release()`.

- Kino binds only if `protocolVersion()` equals the version it speaks (1); otherwise it drops that codec app (and tries the next one, if any).
- Threading: Kino drives one `IExternalAudioDecoder` serially, never two calls at once on the same decoder, from a background thread; `release()` is the last call. A codec app may receive several decoders (one per playback) at the same time, each used serially.
- `format` is a `CodecFormat` bundle: `KEY_MIME`, optional `KEY_CODECS`, `KEY_SAMPLE_RATE`, `KEY_CHANNEL_COUNT`, `KEY_BITRATE`,
  `KEY_INIT_DATA_COUNT` (0..`MAX_INIT_DATA` = 8) and `keyInitData(i)` byte arrays.
- `supports` answers `SUPPORT_HANDLED` (1) or `SUPPORT_NONE` (0). `openAudio` returns `null` to refuse.
- `outputFormat()` returns a bundle with `KEY_SAMPLE_RATE` and `KEY_CHANNEL_COUNT` of the PCM. **16-bit PCM only in v1.**
- `decode(accessUnit, timeUs, flags)` returns PCM 16-bit little-endian interleaved; an empty array is fine (the decoder needs
  more input). Kino v1 always passes `flags = 0` (`FLAG_END_OF_STREAM` (4) is reserved for a later
  version, never sent), so return the PCM of each access unit in its own reply: there is no draining at the end. Input is at most `MAX_ACCESS_UNIT_BYTES` (256 KiB), output at most
  `MAX_PCM_BYTES` (512 KiB).

## What Kino does

Kino calls each method from a background thread with a timeout, and **drops the codec on any malformed reply** (an oversized or
odd-length PCM buffer, a missing output format, an exception, a timeout) and plays without it. **DRM content is never sent** to a codec app.
