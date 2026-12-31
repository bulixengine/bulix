package io.github.bulixengine.core.l5_host.live_view;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitTest;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.BoxLayoutQuery;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.SceneViewport;

/**
 * 窓 {@code <viewport-3d>} の描く範囲（内容の箱）の正規化した座標（左下が (-1, -1)、右上が (1, 1)）と、文書の座標（左上が原点の CSS px）の対応。
 * 要素とその祖先の変形・スクロールも含める（当たり判定と同じ姿勢）。
 */
public final class ViewportSpace {
    private ViewportSpace() { }

    private static float width(SceneLayer l) { return l.w - l.bL() - l.bR() - l.pL() - l.pR(); }

    private static float height(SceneLayer l) { return l.h - l.bT() - l.bB() - l.pT() - l.pB(); }

    private static SceneLocation locate(EngineView view, SceneViewport v) {
        SceneLocation at = v.element().hasNodeId() ? view.locate(v.element()) : null;
        return at == null || !(width(at.layer()) > 0 && height(at.layer()) > 0) ? null : at;
    }

    /** 描く範囲の幅と高さ（描画器と同じ丸め）。まだ配置されていない・つぶれているなら null。 */
    public static int[] size(EngineView view, SceneViewport v) {
        SceneLocation at = locate(view, v);
        return at == null ? null : new int[] {Math.max(1, Math.round(width(at.layer()))), Math.max(1, Math.round(height(at.layer())))};
    }

    /** 正規化した座標の点の、文書の座標。配置されていなければ null。 */
    public static double[] toDocument(EngineView view, SceneViewport v, double nx, double ny) {
        BoxLayoutQuery.Frame f = view.queryFrame();
        SceneLocation at = f == null ? null : locate(view, v);
        if (at == null) return null;
        SceneLayer l = at.layer();
        double[] xs = {at.x() + l.bL() + l.pL() + (nx + 1) / 2 * width(l)}, ys = {at.y() + l.bT() + l.pT() + (1 - ny) / 2 * height(l)};
        for (HtmlNode a = v.element(); a != null; ) {
            BoxLayoutQuery.transform(f, a, xs, ys);
            a = a.is(ElementRole.SCENE_PANEL) ? BoxLayoutQuery.leavePanel(f, a, xs, ys) : a.parent();
        }
        return new double[] {xs[0], ys[0]};
    }

    /** 文書の座標の点の、正規化した座標（窓の外の点もそのまま延ばす）。配置されていなければ null。 */
    public static double[] toNormalized(EngineView view, SceneViewport v, double x, double y) {
        SceneLocation at = locate(view, v);
        SceneHit in = at == null ? null : SceneHitTest.localCoords(view.scene(), view.hitTestContext(), v.element(), v.element().nodeId(), x, y);
        if (in == null) return null;
        SceneLayer l = at.layer();
        return new double[] {2 * (in.localX() - l.bL() - l.pL()) / width(l) - 1, 1 - 2 * (in.localY() - l.bT() - l.pT()) / height(l)};
    }
}
