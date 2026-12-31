package io.github.bulixengine.core.l5_host.host;

import io.github.bulixengine.core.l1_base.diag.PipelineStage;
import io.github.bulixengine.core.l1_base.diag.StageProfiler;
import io.github.bulixengine.core.l4_paint.ExcludedNodes;
import io.github.bulixengine.core.l4_paint.PreparedFrame;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.RenderFrame;

/**
 * 1 つの描画先が前に描いたもの（描画のスレッドだけが読み書きする。BX-365B）: フレームの値（確定したフレームが同じ実体で、その補間も止まって
 * いれば描かない）・描いた時刻・除いた要素（変われば同じフレームでも描き直す）・見た描き直しの求めの回数。
 */
final class DrawTarget {
    RenderFrame frame;
    double at;
    ExcludedNodes exclude;
    long redraws;
    long fonts;

    /** フレーム {@code shown} を {@code backend} で準備して描く（掛かった時間はビューの計測器へ。BX-362C）。 */
    static PreparedFrame paint(RenderBackend backend, RenderFrame shown, StageProfiler profiler) {
        long t0 = profiler.begin(PipelineStage.PAINT);
        try {
            PreparedFrame prepared = backend.prepare(shown);
            backend.render(prepared);
            return prepared;
        } finally {
            profiler.end(PipelineStage.PAINT, t0);
        }
    }

    /** 描き終えた。 */
    void drew(RenderFrame f, double time, ExcludedNodes without, long seenRedraws, long seenFonts) {
        frame = f;
        at = time;
        exclude = without;
        redraws = seenRedraws;
        fonts = seenFonts;
    }

    /** フレーム {@code f} を時刻 {@code time} に描いた見た目が、前に描いたものと同じか（同じフレームで、その間に補間が動いていない）。 */
    boolean shows(RenderFrame f, double time, ExcludedNodes without, DrawnMotion motion) {
        return f == frame && java.util.Objects.equals(without, exclude)
                && (time == at || !motion.activeAt(f, at) && !motion.activeAt(f, time));
    }

    /** 描画器の大きさを変えた: まだ何も描いていない（次の描画は同じフレームでも全面）。 */
    void reset() {
        frame = null;
        at = 0;
        exclude = null;
        redraws = 0;
        fonts = 0;
    }
}
