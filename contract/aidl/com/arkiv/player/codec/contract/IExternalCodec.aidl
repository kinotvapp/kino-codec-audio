// Apache-2.0. Published for anyone implementing an external codec -- copied verbatim, like resolver-contract/ is.
// Change => bump CodecWire.PROTOCOL_VERSION.
package com.arkiv.player.codec.contract;

import android.os.Bundle;
import com.arkiv.player.codec.contract.IExternalAudioDecoder;

interface IExternalCodec {
    /** CodecWire.PROTOCOL_VERSION the codec app implements. */
    int protocolVersion();
    /** format: a CodecFormat bundle. Returns CodecWire.SUPPORT_NONE or SUPPORT_HANDLED. */
    int supports(in Bundle format);
    /** Opens an audio decoder for the format; null = refused. */
    IExternalAudioDecoder openAudio(in Bundle format);
}
