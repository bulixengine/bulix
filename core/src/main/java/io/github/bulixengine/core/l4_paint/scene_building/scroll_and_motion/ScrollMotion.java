package io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion;

import io.github.bulixengine.core.l3_layout.scroll_and_viewport.ScrollOffsets;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.SceneWindows;

/**
 * 確定したフレームの、動いている最中のスクロール（BX-371 ①。{@link ScrollTree} が持つ不変の値）: 確定した量と、減速の曲線の列。描画の側は、論理の側が
 * 次のフレームを確定するまで、自分の時刻の量をここから引く（変形・不透明度の補間 {@code MotionFrame} と同じ形）。
 *
 * <p>シーンは見える範囲に帯を足した窓しか組んでいない（{@link SceneWindows}）ので、描く量は組んだ範囲の端で止める。続きは、論理の側が次の窓を
 * 組んでから進む。</p>
 */
final class ScrollMotion {
    private final DisplayScene scene;
    /** 確定したフレームの量。 */
    private final ScrollOffsets committed;
    private final ScrollCurve[] curves;

    /** シーン {@code scene} を量 {@code committed} で確定するフレームの、曲線 {@code curves}（後で書かない）の動き。 */
    ScrollMotion(DisplayScene scene, ScrollOffsets committed, ScrollCurve[] curves) {
        this.scene = scene;
        this.committed = committed;
        this.curves = curves;
    }

    /** 時刻 {@code ms} の量（確定した量のままなら、その実体）。 */
    ScrollOffsets at(double ms) {
        ScrollOffsets out = committed;
        for (ScrollCurve c : curves) {
            SceneLayer l = scene.scrollerOf(c.number, c.node);
            if (l == null) continue; // シーンに無い箱（中身も見えない）
            float at = committed.getScrollY(c.node), y = Math.clamp(c.yAt(ms), Math.min(at, SceneWindows.builtFrom(l)), Math.max(at, SceneWindows.builtTo(l)));
            out = out.with(c.node, c.number, c.xAt(ms), y);
        }
        return out;
    }

    /** 時刻 {@code ms} に動いている箱があるか。 */
    boolean activeAt(double ms) {
        for (ScrollCurve c : curves) if (c.activeAt(ms)) return true;
        return false;
    }
}
