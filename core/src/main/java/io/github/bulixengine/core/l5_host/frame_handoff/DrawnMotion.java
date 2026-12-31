package io.github.bulixengine.core.l5_host.frame_handoff;

import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.SceneAnimations;

/**
 * 描画の側が最後に描いたシーンの、補間を描き続ける終わりの時刻（描画のスレッドだけが読み書きする）。論理の側を待たずに「まだ動いているか」を
 * 答える（論理の側の {@code tick} と同じ規則）。
 */
final class DrawnMotion {
    private Object root;
    private double until = Double.NEGATIVE_INFINITY;

    /** フレーム {@code f} を描く: 前に描いたものと違うシーンなら終わりの時刻を求め直して true。 */
    boolean see(RenderFrame f) {
        Object next = f.scene() != null ? f.scene().scene().root : null;
        if (next == root) return false;
        root = next;
        until = f.scene() != null ? SceneAnimations.until(f.scene().scene(), f.nowMs()) : f.nowMs();
        return true;
    }

    /** フレーム {@code f} の絵が時刻 {@code t} に動いているか（シーンの補間の窓の中か、property tree の曲線・減速するスクロールが動いている）。 */
    boolean activeAt(RenderFrame f, double t) {
        return f.scene() != null && (t < until || f.scene().properties().transform.motion().activeAt(t) || f.scene().properties().scroll.activeAt(t));
    }
}
