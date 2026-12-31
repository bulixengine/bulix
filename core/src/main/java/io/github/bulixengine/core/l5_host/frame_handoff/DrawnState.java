package io.github.bulixengine.core.l5_host.frame_handoff;

import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;

/**
 * どれかの描画先（ビューの描画器か追加の出力）が描き終えた、いちばん新しい見た目（BX-375）。描画のスレッドが書き、起床の判定
 * （公開の {@code View#untilNextFrameMs}）がどのスレッドからでも読む。描画先ごとの値は {@link DrawTarget}。
 */
final class DrawnState {
    private record Drawn(RenderFrame frame, double at, long redraws) {
        static final Drawn NOTHING = new Drawn(null, 0, 0);
    }

    private volatile Drawn last = Drawn.NOTHING;

    /** 描画先 {@code t} が描き終えた。確定したフレーム {@code committed} を描いた描画先を、古い写しを描いた描画先より優先する。 */
    void note(DrawTarget t, RenderFrame committed) {
        Drawn d = last;
        if (d.frame() == committed && t.frame != committed) return;
        boolean same = d.frame() == t.frame;
        last = new Drawn(t.frame, same ? Math.max(d.at(), t.at) : t.at, same ? Math.max(d.redraws(), t.redraws) : t.redraws);
    }

    /** 描画先が増えた・減った・作り直された: どれかがもう 1 度描き終える（変わりが無いと答える）まで、フレームが要る。 */
    void forget() {
        last = Drawn.NOTHING;
    }

    /** 確定したフレーム {@code committed} と描き直しの求め {@code redraws} をまだ描いていないか、描いた時刻に補間が動いていたか。 */
    boolean stale(RenderFrame committed, long redraws, DrawnMotion motion) {
        Drawn d = last;
        return committed != d.frame() || redraws != d.redraws() || d.frame() != null && motion.activeAt(d.frame(), d.at());
    }
}
