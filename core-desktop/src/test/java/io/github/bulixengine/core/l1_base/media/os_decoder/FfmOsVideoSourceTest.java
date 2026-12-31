package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.platform.media.NativeCall;

import io.github.bulixengine.desktop.FfmNativeCall;

/** 本番の経路の試験（{@link OsVideoSourceContract}。HTTP とローカルのファイル・同期・繰り返し）を FFM 版の口で回す（BX-216）。 */
class FfmOsVideoSourceTest extends OsVideoSourceContract {
    @Override
    protected NativeCall nativeCall() {
        return new FfmNativeCall();
    }
}
