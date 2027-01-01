package io.github.bulixengine.test_support;

import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l4_paint.scene_traversal.Painter;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.SceneDamage;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;

/**
 * 他のパッケージのテストが、ビューの直近のフレームを、描画器と同じ入力（シーン・平行移動の表）で走査器にたどらせる口
 * （BX-217。描画の経路と同じ呼び出し）。
 */
public final class SceneWalkAccess {
    private SceneWalkAccess() { }

    /** ビュー {@code v} の直近のフレームを {@code walker} でたどる（描き直す範囲は求めない）。 */
    public static void walk(StandaloneHost v, SceneWalker walker, double nowMs, Matrix2D frame, Painter painter) {
        EngineView ui = v.ui();
        walker.run(prepared(ui.renderFrame(null, null, nowMs)), frame, painter, null);
    }

    /**
     * ビュー {@code v} の直近のフレームの描き直す範囲（描画器と同じ求め方）: {@code damage} に直近のシーンと今のスクロール量を渡してシーンの違いを
     * 求め、走査器でたどって補間・外の事情で変わる項目・重ね描きの範囲を足す。
     */
    public static SceneDamage.Rects damage(StandaloneHost v, SceneDamage damage, SceneWalker walker, double nowMs, Painter painter) {
        EngineView ui = v.ui();
        SceneDamage.Rects r = damage.next(ui.scene(), ui.propertyTrees());
        walker.run(prepared(ui.renderFrame(null, null, nowMs)), Matrix2D.IDENTITY, painter, r);
        return r;
    }

    /** ビューのフレームを準備した値にする（範囲は求めない。走査器は描くときにシーンをたどる）。 */
    static io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame prepared(io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame f) {
        return io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame.full(f);
    }
}
