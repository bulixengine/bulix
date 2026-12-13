package com.nishiyu.enderframelib.core.paint.scene;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 不変の階層的描画シーン（Engine v3 M3b-2。計画書 §3.4）。
 * {@link SceneEmitter} が {@code (LayoutFragment, 最新の BoxNode)} から直接構築する。
 *
 * <p>節から層を引く問い（{@link #layerByNodeId}・{@link #layersByNodeId}・{@link #contains}・{@link #forEachToRoot}・{@link #markPresent}）は、
 * 根から番号を含む部分木だけへ下りる（{@link SceneNodeSearch}。M3b-4.27b）。シーンは索引を持たない（以前はシーンの実体ごとに文書全体を
 * なめて節 → 層の表と道の表を作っていた）。1 つの節が複数の層になりうる（multicol の列ごとの断片・行に割れたインライン）ので、問いは
 * 1 対多で答える（M3b-4.24b。計画書 §1.6 決定 V）。</p>
 */
public final class DisplayScene {
    public final SceneLayer root;

    public DisplayScene(SceneLayer root) {
        this.root = Objects.requireNonNull(root, "root");
    }

    /** 節 {@code nodeId} の最初の層（描く順。無ければ null。DOM 要素のみ。生成節・疑似要素は除く）。 */
    public SceneLayer layerByNodeId(int nodeId) {
        return SceneNodeSearch.first(root, nodeId);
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
     * 動いている節・スクロール量の変わったコンテナから根までを引く（M3b-4.26）。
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

    public boolean hasAnchoredDescendants() {
        return root.anchoredBelow();
    }

    /**
     * {@code backdrop-filter} を持つ層があるか（層が子孫の分を持つ印 {@link SceneLayer#backdropBelow}。M3b-4c-2b-3a からシーンをたどらない）。
     * 層割り（{@code Layerization#readsBackdrop}）が読む。部分の描き直し（{@code SceneDamage}）は全面にせず、効果ごとの読む範囲を足す（M9-2I）。
     */
    public boolean hasBackdropFilter() {
        return root.backdropBelow();
    }
}
