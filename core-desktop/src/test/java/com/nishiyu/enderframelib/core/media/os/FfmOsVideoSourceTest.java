package com.nishiyu.enderframelib.core.media.os;

import com.nishiyu.enderframelib.desktop.FfmNativeCall;

/** 本番の経路の試験（{@link OsVideoSourceContract}。HTTP とローカルのファイル・同期・繰り返し）を FFM 版の口で回す（M6i）。 */
class FfmOsVideoSourceTest extends OsVideoSourceContract {
    @Override
    protected NativeCall nativeCall() {
        return new FfmNativeCall();
    }
}
