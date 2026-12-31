package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.platform.media.NativeCall;

import io.github.bulixengine.desktop.FfmNativeCall;

/** OS のデコーダの試験（{@link OsDecoderContract}。ffmpeg とビットまで一致・正弦波）を FFM 版の口で回す（BX-216。単体アプリの口）。 */
class FfmOsDecoderTest extends OsDecoderContract {
    @Override
    protected NativeCall nativeCall() {
        return new FfmNativeCall();
    }
}
