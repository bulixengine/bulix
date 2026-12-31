package io.github.bulixengine.core.l5_host.frame_handoff;

import io.github.bulixengine.core.l1_base.primitives.Clock;

/**
 * 論理の側が仕事を片付けるたびに公開する起床の条件（BX-338）。
 *
 * @param now   今フレームが要るか（再描画の求め・無効化・台帳・補間・スクロールの減速・{@code requestAnimationFrame}・3D の変更）
 * @param dueMs いちばん早いタイマーの時刻（{@code clock} のミリ秒。無ければ {@code Double#POSITIVE_INFINITY}）
 * @param clock ビューの時計（タイマーの時刻はこの時計で比べる）
 * @param hidden ビューが見えないか（描く側の事情では起きない。BX-376）
 */
public record Wake(boolean now, double dueMs, Clock clock, boolean hidden) {
    /** 今から次に起きるまでのミリ秒（0 = 今。{@code Double#POSITIVE_INFINITY} = 知らせが来るまで）。 */
    public double untilMs() {
        if (now) return 0;
        if (dueMs == Double.POSITIVE_INFINITY) return Double.POSITIVE_INFINITY;
        return Math.max(0, dueMs - clock.now());
    }
}
