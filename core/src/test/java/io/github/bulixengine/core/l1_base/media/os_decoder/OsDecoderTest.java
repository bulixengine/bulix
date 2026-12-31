package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.platform.media.NativeCall;

/** OS のデコーダの試験（{@link OsDecoderContract}）を JNA 版の口で回す（BX-216 ③。MOD の口と同じ JNA）。 */
class OsDecoderTest extends OsDecoderContract {
    @Override
    protected NativeCall nativeCall() {
        return new JnaTestCall();
    }
}
