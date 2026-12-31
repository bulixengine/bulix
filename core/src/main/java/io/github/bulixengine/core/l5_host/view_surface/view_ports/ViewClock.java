package io.github.bulixengine.core.l5_host.view_surface.view_ports;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;

/**
 * 公開の {@code View} の時刻の扱い（BX-373）: 渡された時刻の検査・{@code manualTime()} のビューの時計の歩み・今の時刻・眠る長さへの変換。
 *
 * @param manual {@code manualTime()} のビューの時計（フレームの時刻へ進める）。実時計のビューは null
 */
public record ViewClock(Clock.Manual manual) {

    /** 端数つきのミリ秒を受け取る口の検査（NaN と無限は、補間の値と期限の比較を黙って壊す）。 */
    public static double finite(double ms) {
        if (!Double.isFinite(ms)) throw new IllegalArgumentException("time must be finite: " + ms);
        return ms;
    }

    /** ビューの時計の今の時刻。 */
    public double now(StandaloneHost view) {
        return (manual != null ? manual : view.ui().clock()).now();
    }

    /** フレームの始めの仕事: 手動の時計をその時刻へ進めてから {@code refresh}（状態の供給元の引き直し）を動かす。 */
    public java.util.function.DoubleConsumer beforeTick(Runnable refresh) {
        return now -> {
            if (manual != null) advanceTo(now);
            refresh.run();
        };
    }

    /** 手動の時計を時刻 {@code nowMs} へ進める（戻さない）。論理の側で呼ぶ。 */
    void advanceTo(double nowMs) {
        if (nowMs > manual.now()) manual.advanceNanos(Math.round((nowMs - manual.now()) * 1e6));
    }

    /** 待ち {@code ms} を、眠る口に渡す整数のミリ秒にする（切り上げる。切り捨てると期限の直前に 0 で回り続ける。無限なら {@code Long#MAX_VALUE}）。 */
    public static long sleepMs(double ms) {
        return ms == Double.POSITIVE_INFINITY ? Long.MAX_VALUE : (long) Math.ceil(ms);
    }
}
