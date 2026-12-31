package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.platform.media.NativeCall;

/** 本番の経路の試験（{@link OsVideoSourceContract}）を JNA 版の口で回す（BX-216 ③）。 */
class OsVideoSourceTest extends OsVideoSourceContract {
    @Override
    protected NativeCall nativeCall() {
        return new JnaTestCall();
    }
}
