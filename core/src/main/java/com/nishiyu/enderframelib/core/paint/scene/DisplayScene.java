package com.nishiyu.enderframelib.core.paint.scene;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 不変の階層的描画シーン（Engine v3 M3b-2。計画書 §3.4）。
 * {@link SceneEmitter} が {@code (LayoutFragment, 最新の BoxNode)} から直接構築する。
 *
 * <p>節 → 層の索引（{@link #layerByNodeId}・{@link #layersByNodeId}・{@link #nodeLayers}）は動的オフセット・当たり判定・スクロール用で、最初に
 * 参照されたときに遅延構築する。1 つの節が複数の層になりうる（multicol の列ごとの断片・行に割れたインライン）ので、索引は 1 対多で答える
 * （M3b-4.24b。計画書 §1.6 決定 V）。</p>
 */
public final class DisplayScene {
    public final SceneLayer root;
    /** 節の番号 → 最初の層（描く順で最初）。 */
    private Int2ObjectOpenHashMap<SceneLayer> firstByNode;
    /** 節の番号 → 2 つ目以降の層（描く順。2 つ以上の層になる節だけ）。 */
    private Int2ObjectOpenHashMap<SceneLayer[]> moreByNode;
    /** DOM 要素の節を持つ層の全部（描く順）。 */
    private List<SceneLayer> nodeLayers;
    /** 層から根までの道の索引（{@link #paths}。問われたときに作る）。 */
    private volatile ScenePaths paths;

    public DisplayScene(SceneLayer root) {
        this.root = Objects.requireNonNull(root, "root");
    }

    /** 節 {@code nodeId} の最初の層（無ければ null。DOM 要素のみ。生成節・疑似要素は除く）。 */
    public SceneLayer layerByNodeId(int nodeId) {
        if (nodeId <= 0) return null;
        build();
        return firstByNode.get(nodeId);
    }

    /** 節 {@code nodeId} の層の全部（描く順。無ければ空）。 */
    public List<SceneLayer> layersByNodeId(int nodeId) {
        SceneLayer first = layerByNodeId(nodeId);
        if (first == null) return List.of();
        SceneLayer[] more = moreByNode.get(nodeId);
        if (more == null) return List.of(first);
        List<SceneLayer> out = new ArrayList<>(more.length + 1);
        out.add(first);
        Collections.addAll(out, more);
        return Collections.unmodifiableList(out);
    }

    /** DOM 要素の節を持つ層の全部（描く順。1 つの節の層が複数あれば全部）。 */
    public List<SceneLayer> nodeLayers() {
        build();
        return nodeLayers;
    }

    /**
     * 層から根までの道の索引（M3b-4.26。動いている節・スクロール量の変わったコンテナから根までの層を引く）。最初に問われたときに作る
     * （シーンの大きさに比例。並行に問われたら両方が作り、どちらかを使う）。
     */
    public ScenePaths paths() {
        ScenePaths p = paths;
        if (p == null) {
            p = new ScenePaths(root);
            paths = p;
        }
        return p;
    }

    public boolean hasAnchoredDescendants() {
        return root.anchoredBelow();
    }

    /**
     * {@code backdrop-filter} を持つ層があるか（層が子孫の分を持つ印 {@link SceneLayer#backdropBelow}。M3b-4c-2b-3a からシーンをたどらない）。
     * 後ろの絵を読む層は、後ろのどこが変わっても描き直す範囲が層の外へ広がるので、部分の描き直し（{@code SceneDamage}）は全面にする。
     */
    public boolean hasBackdropFilter() {
        return root.backdropBelow();
    }

    private void build() {
        if (firstByNode != null) return;
        Int2ObjectOpenHashMap<SceneLayer> first = new Int2ObjectOpenHashMap<>();
        Int2ObjectOpenHashMap<SceneLayer[]> more = new Int2ObjectOpenHashMap<>();
        List<SceneLayer> all = new ArrayList<>();
        index(root, first, more, all);
        moreByNode = more;
        nodeLayers = Collections.unmodifiableList(all);
        firstByNode = first;
    }

    private static void index(SceneLayer layer, Int2ObjectOpenHashMap<SceneLayer> first, Int2ObjectOpenHashMap<SceneLayer[]> more,
                              List<SceneLayer> all) {
        if (layer.nodeId > 0) {
            all.add(layer);
            if (first.putIfAbsent(layer.nodeId, layer) != null) {
                SceneLayer[] m = more.get(layer.nodeId);
                m = m == null ? new SceneLayer[]{layer} : append(m, layer);
                more.put(layer.nodeId, m);
            }
        }
        for (SceneChunk c : layer.children.chunks) {
            for (SceneLayer child : c.layers) index(child, first, more, all);
        }
    }

    private static SceneLayer[] append(SceneLayer[] a, SceneLayer l) {
        SceneLayer[] b = Arrays.copyOf(a, a.length + 1);
        b[a.length] = l;
        return b;
    }
}
