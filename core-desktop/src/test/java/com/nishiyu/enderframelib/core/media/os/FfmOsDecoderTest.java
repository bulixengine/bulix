package com.nishiyu.enderframelib.core.media.os;

import com.nishiyu.enderframelib.desktop.FfmNativeCall;

/** OS のデコーダの試験（{@link OsDecoderContract}。ffmpeg とビットまで一致・正弦波）を FFM 版の口で回す（M6i。単体アプリの口）。 */
class FfmOsDecoderTest extends OsDecoderContract {
    @Override
    protected NativeCall nativeCall() {
        return new FfmNativeCall();
    }
}
