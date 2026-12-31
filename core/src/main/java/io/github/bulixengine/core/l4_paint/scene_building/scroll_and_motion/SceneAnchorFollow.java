package io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion;

import io.github.bulixengine.core.l2_document.box_tree.box_types.RememberedScroll;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.ScrollPositions;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.AnchorScroll;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * スクロールコンテナの中のアンカーへの追従（CSS Anchor Positioning 1 §3.3・§6.5。計画書 §3.2 の G8。BX-196 で {@link DisplayScene} へ移行）。
 */
public final class SceneAnchorFollow {
    private SceneAnchorFollow() { }

    /** 今のスクロール量 {@code scroll} で、アンカーへ追従する箱をずらす量 {dx, dy}。 */
    public static float[] shift(AnchorScroll a, ScrollPositions scroll) {
        float sx = 0, sy = 0;
        for (HtmlNode n : a.followed()) {
            sx += scroll.getScrollX(n);
            sy += scroll.getScrollY(n);
        }
        return new float[]{a.x() ? -(sx - a.usedX()) : 0f, a.y() ? -(sy - a.usedY()) : 0f};
    }

    /** ずらした箱が包含ブロックからはみ出し、選び直せる候補があるか。 */
    public static boolean needsRecalculation(AnchorScroll a, ScrollPositions scroll) {
        if (!a.retries()) return false;
        float[] d = shift(a, scroll);
        return (d[0] != 0f || d[1] != 0f) && a.overflowsAfter(d[0], d[1]);
    }

    /** 箱が参照するアンカーの上のスクロールコンテナの今の量を写した、覚えたスクロール量。 */
    public static RememberedScroll snapshot(AnchorScroll a, ScrollPositions scroll) {
        HtmlNode[] ns = a.scrollers();
        float[] off = new float[ns.length * 2];
        for (int i = 0; i < ns.length; i++) {
            off[2 * i] = scroll.getScrollX(ns[i]);
            off[2 * i + 1] = scroll.getScrollY(ns[i]);
        }
        return new RememberedScroll(ns.clone(), off);
    }

    public static boolean any(DisplayScene scene) {
        return scene != null && scene.root.anchoredBelow();
    }

    /**
     * シーンにアンカーに合わせて置いた箱があるか（位置の基準だけの流れの外の層は数えない。BX-356 ④: ビューポートに留まる fixed の層は位置の基準を
     * 持つので、根の印 {@code anchoredBelow} だけで見ると、文書の途中に fixed のある文書のスクロールが全て全面になった）。印の付いた道だけを下りる。
     */
    public static boolean anchored(DisplayScene scene) {
        return scene != null && scene.root.anchoredBelow() && anchoredIn(scene.root);
    }

    private static boolean anchoredIn(SceneLayer layer) {
        if (layer.follow() != null && layer.follow().anchored()) return true;
        for (SceneChunk c : layer.children.chunks) {
            if (!c.anchoredBelow) continue;
            for (SceneLayer child : c.layers) if (child.anchoredBelow() && anchoredIn(child)) return true;
        }
        return false;
    }

    /** アンカーに合わせて置いた箱の層（再計算点を判定する。位置の基準だけの層は除く）。 */
    public static void collect(DisplayScene scene, List<SceneLayer> out) {
        if (scene == null || !scene.root.anchoredBelow()) return;
        collectLayer(scene.root, out, true);
    }

    private static void collectLayer(SceneLayer layer, List<SceneLayer> out, boolean anchoredOnly) {
        if (!layer.anchoredBelow()) return;
        if (layer.follow() != null && (!anchoredOnly || layer.follow().anchored())) out.add(layer);
        for (SceneChunk c : layer.children.chunks) {
            if (!c.anchoredBelow) continue;
            for (SceneLayer child : c.layers) collectLayer(child, out, anchoredOnly);
        }
    }

    /**
     * シーン内の箱のスクロールが動かすコンテナ（アンカーの追従するコンテナ。無ければ空）。中身を 1 つの節にまとめない（中の箱が中身と一緒に
     * 動かない）。通した流れの外の層を中に持つコンテナは層の印で見る（{@link SceneLayer#passesOof}）。
     */
    public static Set<HtmlNode> followedScrollers(DisplayScene scene) {
        if (scene == null || !scene.root.anchoredBelow()) return Set.of();
        List<SceneLayer> nodes = new ArrayList<>();
        collectLayer(scene.root, nodes, false);
        Set<HtmlNode> out = Collections.newSetFromMap(new IdentityHashMap<>());
        for (SceneLayer n : nodes) {
            if (n.follow().x() || n.follow().y()) Collections.addAll(out, n.follow().followed());
        }
        return out;
    }
}
