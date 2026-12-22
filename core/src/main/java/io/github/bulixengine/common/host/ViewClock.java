package io.github.bulixengine.common.host;

import io.github.bulixengine.core.kernel.Clock;

/**
 * 公開の {@code View} の時刻の扱い（M6f-9）: 渡された時刻の検査・{@code manualTime()} のビューの時計の歩み・今の時刻・眠る長さへの変換。
 *
 * @param manual {@code manualTime()} のビューの時計（フレームの時刻へ進める）。実時計のビューは null
 */
record ViewClock(Clock.Manual manual) {

    /** 端数つきのミリ秒を受け取る口の検査（NaN と無限は、補間の値と期限の比較を黙って壊す）。 */
    static double finite(double ms) {
        if (!Double.isFinite(ms)) throw new IllegalArgumentException("time must be finite: " + ms);
        return ms;
    }

    /** ビューの時計の今の時刻。 */
    double now(StandaloneHost view) {
        return (manual != null ? manual : view.ui().clock()).now();
    }

    /** 手動の時計を時刻 {@code nowMs} へ進める（戻さない）。論理の側で呼ぶ。 */
    void advanceTo(double nowMs) {
        if (nowMs > manual.now()) manual.advanceNanos(Math.round((nowMs - manual.now()) * 1e6));
    }

    /** 待ち {@code ms} を、眠る口に渡す整数のミリ秒にする（切り上げる。切り捨てると期限の直前に 0 で回り続ける。無限なら {@link Long#MAX_VALUE}）。 */
    static long sleepMs(double ms) {
        return ms == Double.POSITIVE_INFINITY ? Long.MAX_VALUE : (long) Math.ceil(ms);
    }
}
