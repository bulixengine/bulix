package io.github.bulixengine.core.l5_host.live_view;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.TransformTree;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.BoxLayoutQuery;

/**
 * 画面の座標と、3D の板（BX-213J）の中の文書の座標の行き来。シーンの位置の問い（{@link EngineView#locate}）は、板を文書の左上に
 * 置いた座標で答えるので、それと画面の点を比べる入力の部品（文字の編集・スクロールバー・一覧・フォーカスの移動）はここで写してから比べる。
 * 板の外の要素では何も変えない。1 枚の板を何枚かの窓が映していれば、今のイベントが通った窓、次に最後に押した窓で写す（{@code Scene3DSnapshots#viewportOf}）。
 * 状態は持たない。
 */
public final class PanelSpace {
    private PanelSpace() { }

    /** {@code node} を囲む板の要素（板の外なら null）。 */
    public static HtmlNode panelOf(HtmlNode node) {
        for (HtmlNode n = node; n != null; n = n.parent()) if (n.is(ElementRole.SCENE_PANEL)) return n;
        return null;
    }

    /** {@code node} の外側の要素: 親。板なら、板を映す窓の要素（板が絵に出ていなければ null）。 */
    public static HtmlNode outer(EngineView view, HtmlNode node) {
        if (!node.is(ElementRole.SCENE_PANEL)) return node.parent();
        BoxLayoutQuery.Frame f = view.queryFrame();
        ViewportSnapshot shown = f == null || !node.hasNodeId() ? null : f.worlds().viewportOf(node.nodeId());
        SceneLayer l = shown == null ? null : f.scene().layerByNodeId((int) shown.id());
        return l == null ? null : l.source().element();
    }

    /** 画面の点 {@code (x, y)} の、要素 {@code node} のある面の文書の座標。板が絵に出ていなければ null。 */
    public static double[] toLayout(EngineView view, HtmlNode node, double x, double y) {
        if (panelOf(node) == null) return new double[]{x, y};
        SceneHit at = view.localCoords(node, x, y);
        return at == null ? null : new double[]{at.absX() + at.localX(), at.absY() + at.localY()};
    }

    /** 要素 {@code node} のある面の文書の座標の矩形 {@code rect}（x・y・幅・高さ）が画面で占める外接矩形。板が絵に出ていなければ null。 */
    public static float[] toScreen(EngineView view, HtmlNode node, float[] rect) {
        HtmlNode panel = panelOf(node);
        if (panel == null || rect == null) return rect;
        BoxLayoutQuery.Frame f = view.queryFrame();
        double[] xs = {rect[0], rect[0] + rect[2], rect[0] + rect[2], rect[0]}, ys = {rect[1], rect[1], rect[1] + rect[3], rect[1] + rect[3]};
        HtmlNode viewport = f == null ? null : BoxLayoutQuery.leavePanel(f, panel, xs, ys);
        if (viewport == null) return null;
        for (HtmlNode a = viewport; a != null; a = a.parent()) BoxLayoutQuery.transform(f, a, xs, ys);
        return TransformTree.hull(xs, ys);
    }
}
