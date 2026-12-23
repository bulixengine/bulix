package io.github.bulixengine.common.host;

import io.github.bulixengine.core.css.model.CssKeywords;
import io.github.bulixengine.core.paint.RenderFrame;
import io.github.bulixengine.core.paint.scene.SceneHit;
import io.github.bulixengine.core.paint.scene.SceneHitTest;
import io.github.bulixengine.core.paint.scene.SceneLayer;
import io.github.bulixengine.platform.window.WindowEvents;

import java.util.function.Predicate;

/**
 * フレームの点の窓の役（CSS の {@code app-region}。M6c ②）: 窓の枠を頁で描く窓（{@link StandaloneHost#regionAt}）と、公開の
 * {@link io.github.bulixengine.host.FrameSnapshot#regionAt}（M6f-7A）が同じ規則で答える。シーンだけを読む（DOM は読まない）。
 */
final class AppRegions {
    private AppRegions() {}

    /**
     * 点（CSS px）の下で {@code app-region} を持つか {@code maximizeButton}（{@code null} 可）が真の最も手前の箱が、最大化のボタンなら
     * {@link WindowEvents.Region#MAXIMIZE_BUTTON}、{@code drag} なら {@link WindowEvents.Region#CAPTION}（その中の {@code no-drag} の箱は
     * 頁の中）。値を持たない箱は通り抜けるので、ボタンの中の文字や子の箱もボタン。
     */
    static WindowEvents.Region regionAt(RenderFrame f, Predicate<SceneLayer> maximizeButton, double x, double y) {
        if (f == null || f.scene() == null) return WindowEvents.Region.CLIENT;
        SceneHitTest.Context regions = SceneHitTest.Context.of(f.scene().properties(),
                l -> (maximizeButton != null && maximizeButton.test(l)) || appRegion(l) != CssKeywords.AppRegion.NONE, f.offsets().isEmpty(),
                f.scene().scene3d());
        SceneHit hit = SceneHitTest.hitTest(f.scene().scene(), regions, x, y);
        if (hit == null) return WindowEvents.Region.CLIENT;
        if (maximizeButton != null && maximizeButton.test(hit.layer())) return WindowEvents.Region.MAXIMIZE_BUTTON;
        return appRegion(hit.layer()) == CssKeywords.AppRegion.DRAG ? WindowEvents.Region.CAPTION : WindowEvents.Region.CLIENT;
    }

    private static CssKeywords.AppRegion appRegion(SceneLayer l) {
        CssKeywords.AppRegion r = l.style != null ? l.style.typed().visual.appRegion : null;
        return r != null ? r : CssKeywords.AppRegion.NONE;
    }
}
