// Apache-2.0. Change => bump CodecWire.PROTOCOL_VERSION.
package com.arkiv.player.codec.contract;

import android.os.Bundle;

interface IExternalAudioDecoder {
    /** CodecWire.KEY_SAMPLE_RATE and KEY_CHANNEL_COUNT of the PCM decode() returns. Output is 16-bit PCM only in v1. */
    Bundle outputFormat();
    /** One access unit in; PCM 16-bit little-endian interleaved out (may be empty). flags: CodecWire.FLAG_*. */
    byte[] decode(in byte[] accessUnit, long timeUs, int flags);
    /** Drops buffered state (after a seek). */
    void flush();
    void release();
}
