package io.github.bulixengine.core.l5_host.host_media;

import io.github.bulixengine.api.frame.WindowRegion;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitTest;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;

import java.util.function.Predicate;

/**
 * フレームの点の窓の役（CSS の {@code app-region}。BX-259 ②）: 窓の枠を頁で描く窓（{@code StandaloneHost#regionAt}）と、公開の
 * {@link io.github.bulixengine.api.frame.FrameSnapshot#regionAt}（BX-365A）が同じ規則で答える。シーンだけを読む（DOM は読まない）。
 */
public final class AppRegions {
    private AppRegions() {}

    /**
     * 点（CSS px）の下で {@code app-region} を持つか {@code maximizeButton}（{@code null} 可）が真の最も手前の箱が、最大化のボタンなら
     * {@link WindowRegion#MAXIMIZE_BUTTON}、{@code drag} なら {@link WindowRegion#CAPTION}（その中の {@code no-drag} の箱は
     * 頁の中）。値を持たない箱は通り抜けるので、ボタンの中の文字や子の箱もボタン。
     */
    public static WindowRegion regionAt(RenderFrame f, Predicate<SceneLayer> maximizeButton, double x, double y) {
        if (f == null || f.scene() == null) return WindowRegion.CLIENT;
        SceneHitTest.Context regions = SceneHitTest.Context.of(f.scene().properties(),
                l -> (maximizeButton != null && maximizeButton.test(l)) || l.source().hasWindowRole(), f.offsets().isEmpty(),
                f.scene().scene3d());
        SceneHit hit = SceneHitTest.hitTest(f.scene().scene(), regions, x, y);
        if (hit == null) return WindowRegion.CLIENT;
        if (maximizeButton != null && maximizeButton.test(hit.layer())) return WindowRegion.MAXIMIZE_BUTTON;
        return hit.layer().source().dragsWindow() ? WindowRegion.CAPTION : WindowRegion.CLIENT;
    }
}
