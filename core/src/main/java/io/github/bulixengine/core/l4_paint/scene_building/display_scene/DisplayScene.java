package io.github.bulixengine.core.l4_paint.scene_building.display_scene;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 不変の階層的描画シーン（Engine v3 BX-196。計画書 §3.4）。
 * {@code SceneEmitter} が {@code (LayoutFragment, 最新の BoxNode)} から直接構築する。
 *
 * <p>節から層を引く問い（{@link #layerByNodeId}・{@link #layersByNodeId}・{@link #contains}・{@link #forEachToRoot}・{@link #markPresent}）は、
 * 根から番号を含む部分木だけへ下りる（{@link SceneNodeSearch}。BX-237B）。シーンは索引を持たない（以前はシーンの実体ごとに文書全体を
 * なめて節 → 層の表と道の表を作っていた）。1 つの節が複数の層になりうる（multicol の列ごとの断片・行に割れたインライン）ので、問いは
 * 1 対多で答える（BX-206B。計画書 §1.6 決定 V）。</p>
 */
public final class DisplayScene {
    public final SceneLayer root;
    /**
     * ビューポート（根の層）のスクロールバーを描いて当てるか（BX-356。ホストの設定 {@code EngineView#setViewportScrollbars}）。消しても
     * ホイール・キー・スクロールの API ではスクロールする（ブラウザのスクロールバーを隠す起動の設定と同じ）。
     */
    public final boolean viewportScrollbars;
    /** キャンバスの背景（文書の根のシーンでないか、背景が無ければ null）。 */
    public final CanvasBackground canvas;

    public DisplayScene(SceneLayer root) {
        this(root, true);
    }

    public DisplayScene(SceneLayer root, boolean viewportScrollbars) {
        this.root = Objects.requireNonNull(root, "root");
        this.viewportScrollbars = viewportScrollbars;
        this.canvas = CanvasBackground.of(root);
    }

    /** 節 {@code nodeId} の最初の層（描く順。無ければ null。DOM 要素のみ。生成節・疑似要素は除く）。 */
    public SceneLayer layerByNodeId(int nodeId) {
        return SceneNodeSearch.first(root, nodeId);
    }

    /**
     * スクロール量の写しの 1 項（節 {@code node}・写した番号 {@code number}）の層（無ければ null）。文書の根（番号 0）の層は節の同一性で引く
     * （ビューポートのスクロールの箱。BX-356）。番号を再利用した別の要素の層は取り違えない（BX-323D）。
     */
    public SceneLayer scrollerOf(int number, io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode node) {
        if (node == null) return null;
        if (root.node() == node) return root;
        SceneLayer l = number > 0 ? layerByNodeId(number) : null;
        return l != null && l.node() == node ? l : null;
    }

    /** 節 {@code nodeId} の層の全部（描く順。無ければ空）。 */
    public List<SceneLayer> layersByNodeId(int nodeId) {
        List<SceneLayer> out = new ArrayList<>(1);
        SceneNodeSearch.all(root, nodeId, out);
        return out.isEmpty() ? List.of() : Collections.unmodifiableList(out);
    }

    /** 節 {@code nodeId} の層がシーンにあるか。 */
    public boolean contains(int nodeId) {
        return SceneNodeSearch.first(root, nodeId) != null;
    }

    /**
     * DOM 要素の節を持つ層の全部（描く順。1 つの節の層が複数あれば全部）。シーン全体をたどって毎回作るので、全部を読む読み手
     * （除く節・メディアの一覧）だけが使う。
     */
    public List<SceneLayer> nodeLayers() {
        List<SceneLayer> out = new ArrayList<>();
        SceneNodeSearch.forEachNodeLayer(root, out::add);
        return out;
    }

    /**
     * 節 {@code nodeId} の層（{@code scrollContainersOnly} ならスクロールコンテナの層だけ）から根までの層を、層ごとに 1 度 {@code v} へ渡す
     * （内から外へ。{@code in} は層を含む親のチャンクで根なら null。共有する祖先は {@code seen} で 1 度だけ。null なら印を付けない）。
     * 動いている節・スクロール量の変わったコンテナから根までを引く（BX-236）。
     */
    public void forEachToRoot(int nodeId, boolean scrollContainersOnly, Set<SceneLayer> seen, SceneNodeSearch.PathVisitor v) {
        SceneNodeSearch.forEachToRoot(root, nodeId, scrollContainersOnly, seen, v);
    }

    /**
     * 昇順で重なりの無い節の番号 {@code ids}（先頭の {@code n} 個）のうち、シーンに層があるものの {@code present}（{@code ids} と同じ位置）を
     * 真にする（1 度たどる）。
     */
    public void markPresent(int[] ids, int n, boolean[] present) {
        SceneNodeSearch.markPresent(root, ids, n, present);
    }
}
