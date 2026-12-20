package io.github.bulixengine.core.media.os;

import io.github.bulixengine.platform.media.NativeCall;

/** 本番の経路の試験（{@link OsVideoSourceContract}）を JNA 版の口で回す（M6i ③）。 */
class OsVideoSourceTest extends OsVideoSourceContract {
    @Override
    protected NativeCall nativeCall() {
        return new JnaTestCall();
    }
}
