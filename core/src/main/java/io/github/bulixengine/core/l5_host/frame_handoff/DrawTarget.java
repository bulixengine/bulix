package io.github.bulixengine.core.l5_host.frame_handoff;

import io.github.bulixengine.core.l1_base.stage_timing.PipelineStage;
import io.github.bulixengine.core.l1_base.stage_timing.StageProfiler;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.ExcludedNodes;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;

/**
 * 1 つの描画先が前に描いたもの（描画のスレッドだけが読み書きする。BX-365B）: フレームの値（確定したフレームが同じ実体で、その補間も止まって
 * いれば描かない）・描いた時刻・除いた要素（変われば同じフレームでも描き直す）・見た描き直しの求めの回数。
 */
public final class DrawTarget {
    RenderFrame frame;

    public RenderFrame frame() { return frame; }
    double at;

    public double at() { return at; }
    ExcludedNodes exclude;

    public ExcludedNodes exclude() { return exclude; }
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
