package io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.ScrollOffsets;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.SceneAnchorFollow;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollLayering;

import java.util.IdentityHashMap;
import java.util.Set;

/**
 * 描き直す範囲（{@link SceneDamage}）の、1 回の比較の間のスクロールの変化の表（BX-313K で {@code SceneDamage} から分けた部品）: スクロール量の
 * 変わったコンテナの節と、前後のシーンでそこから根までの道の層。比較の終わりに空にする（{@link #clear}）。スレッドセーフではない。
 */
final class ScrollChanges {
    /** スクロール量の変わったコンテナの節と、写しが持つその番号（{@link ScrollOffsets#number}。BX-323D: 節の番号を読まない）。 */
    private final IdentityHashMap<HtmlNode, Integer> scrolled = new IdentityHashMap<>();
    /** スクロール量の変わったコンテナと、その祖先の層（前後のシーンの両方。使い回した層でも下りる道）。 */
    private final IdentityHashMap<SceneLayer, Boolean> onPath = new IdentityHashMap<>();
    private final Set<SceneLayer> onPathSet = java.util.Collections.newSetFromMap(onPath);
    /** ビューポート（文書の根の箱）のスクロールを集めたか（根は番号で引けないので道は根だけ。BX-356 ④）。 */
    private boolean viewport;

    void clear() {
        scrolled.clear();
        onPath.clear();
        viewport = false;
    }

    boolean isEmpty() {
        return scrolled.isEmpty();
    }

    /** 節 {@code node} のスクロール量が変わったか。 */
    boolean scrolled(HtmlNode node) {
        return node != null && scrolled.containsKey(node);
    }

    /** 層 {@code l} がスクロール量の変わったコンテナへの道にあるか。 */
    boolean onPath(SceneLayer l) {
        return !onPath.isEmpty() && onPath.containsKey(l);
    }

    /** チャンク {@code c} が道の層を含むか。 */
    boolean onPathIn(SceneChunk c) {
        if (onPath.isEmpty()) return false;
        for (SceneLayer l : c.layers) if (onPath.containsKey(l)) return true;
        return false;
    }

    /**
     * スクロール量の変わった節を集める（前のシーン {@code prevScene}・量 {@code prevScroll} から今の {@code scene}・{@code curScroll} まで）。
     * 中身を層にできない（前か今のシーンで {@link ScrollLayering#eligible} が偽の）ビューポート（文書の根の箱）のスクロールと、アンカーが追従する
     * 文書のスクロールは全面（false。ほかの節も集め終える）。中身を層にできるビューポートは内側の箱と同じ（BX-356 ④）。スクロールコンテナでない
     * 節の値は描画に効かないので数えない。
     */
    boolean collect(DisplayScene scene, DisplayScene prevScene, ScrollOffsets curScroll, ScrollOffsets prevScroll) {
        if (curScroll == prevScroll) return true; // 同じ写し: 量の変わった節は無い（スクロールしないフレームは表を見ない）
        boolean document = false;
        for (int pass = 0; pass < 2; pass++) {
            ScrollOffsets from = pass == 0 ? curScroll : prevScroll, other = pass == 0 ? prevScroll : curScroll;
            for (int i = 0, n = from.size(); i < n; i++) {
                HtmlNode node = from.node(i); // 写しは 0 でない量だけを持つので、相手に無い節は変わった節
                if (scrolled.containsKey(node) || (from.getScrollX(node) == other.getScrollX(node) && from.getScrollY(node) == other.getScrollY(node))) continue;
                int number = from.number(i);
                SceneLayer now = layerOf(scene, number, node), was = layerOf(prevScene, number, node);
                boolean container = (now != null && now.isScrollContainer()) || (was != null && was.isScrollContainer());
                if (!container) continue;
                ElementRole role = (now != null ? now : was).def().role();
                // ビューポート（文書の根の箱）は中身を層にできれば内側の箱と同じ、できなければ全面（BX-356 ④）。html・body は伝えた後の
                // 使用値で他の箱と同じ（伝えなかった body のスクロールは要素のスクロール）
                if (role == ElementRole.DOCUMENT) {
                    if (!ScrollLayering.eligible(now) || !ScrollLayering.eligible(was)) document = true;
                    else {
                        viewport = true;
                        scrolled.put(node, number);
                    }
                } else {
                    scrolled.put(node, number);
                }
            }
        }
        return !document && (scrolled.isEmpty() || !(SceneAnchorFollow.anchored(scene) || SceneAnchorFollow.anchored(prevScene)));
    }

    /**
     * 今のシーン {@code s} の、スクロール量の変わったコンテナの層とその祖先の層を {@code out} へ覚える（{@link ScrolledLayers}。BX-313F）。費用は
     * コンテナの数 × 道の長さ。
     */
    void markLayers(DisplayScene s, ScrolledLayers out) {
        if (viewport) out.mark(s.root, false);
        for (int number : scrolled.values()) {
            boolean[] first = {true};
            s.forEachToRoot(number, true, null, (l, in) -> {
                out.mark(l, !first[0]);
                first[0] = false;
            });
        }
    }

    /**
     * シーン {@code s} の、スクロール量の変わったコンテナの層から根までの層に印を付ける（BX-236。根から番号を含む部分木へ下りて引き
     * 〔BX-237B〕、費用はコンテナの数 × 道の長さ。以前はスクロールのフレームのたびに前後のシーンを全部たどっていた）。
     */
    void markPaths(DisplayScene s) {
        if (viewport) onPathSet.add(s.root);
        for (int number : scrolled.values()) s.forEachToRoot(number, true, onPathSet, (l, in) -> { });
    }

    /**
     * シーン {@code s} の番号 {@code number} の層（節が {@code node} でなければ null: 番号を再利用した別の要素の層を取り違えない。BX-323D）。
     */
    private static SceneLayer layerOf(DisplayScene s, int number, HtmlNode node) {
        return s.scrollerOf(number, node);
    }
}
