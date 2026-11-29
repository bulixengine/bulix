package com.nishiyu.enderframelib.core.paint.scene;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

import java.util.Arrays;

/**
 * シーンの層から根までの道の索引（M3b-4.26。計画書 §1.4 決定 Y）: 節の番号 → その節の層と、層ごとの親の層・親の子の並びの中のチャンク。
 * 動いている節（補間の途中）と、スクロール量の変わったコンテナから根までの層を、シーンをなめずに引く（以前は描き直す範囲の計算が
 * スクロールのフレームのたびに 2 つのシーンを全部たどっていた）。
 *
 * <p>シーンは不変なので、{@link DisplayScene#paths} が最初に問われたときに 1 度だけ作る（作るのはシーンの大きさに比例。シーンの実体ごとに
 * 1 回）。層は前順に並べ、親と所属のチャンクは位置の配列で持つ（層ごとのオブジェクトを作らない）。</p>
 */
public final class ScenePaths {
    /** 道の層を受け取る。{@code in} は {@code layer} を含む親のチャンク（根なら null）。 */
    @FunctionalInterface
    public interface Visitor {
        void visit(SceneLayer layer, SceneChunk in);
    }

    private SceneLayer[] layers = new SceneLayer[64];
    private int[] parent = new int[64];
    private int[] chunk = new int[64];
    private int size;
    /** 節の番号 → 最初の層の位置。 */
    private final Int2IntOpenHashMap first = new Int2IntOpenHashMap();
    /** 節の番号 → 2 つ目以降の層の位置（2 つ以上の層になる節だけ）。 */
    private final Int2ObjectOpenHashMap<int[]> more = new Int2ObjectOpenHashMap<>();

    ScenePaths(SceneLayer root) {
        first.defaultReturnValue(-1);
        add(root, -1, -1);
    }

    private void add(SceneLayer layer, int parentAt, int chunkAt) {
        if (size == layers.length) {
            int n = size * 2;
            layers = Arrays.copyOf(layers, n);
            parent = Arrays.copyOf(parent, n);
            chunk = Arrays.copyOf(chunk, n);
        }
        int at = size++;
        layers[at] = layer;
        parent[at] = parentAt;
        chunk[at] = chunkAt;
        if (layer.nodeId > 0) {
            int was = first.putIfAbsent(layer.nodeId, at);
            if (was >= 0) {
                int[] m = more.get(layer.nodeId);
                if (m == null) {
                    m = new int[]{at};
                } else {
                    m = Arrays.copyOf(m, m.length + 1);
                    m[m.length - 1] = at;
                }
                more.put(layer.nodeId, m);
            }
        }
        SceneChunk[] chunks = layer.children.chunks;
        for (int k = 0; k < chunks.length; k++) {
            for (SceneLayer c : chunks[k].layers) add(c, at, k);
        }
    }

    /** 節 {@code nodeId} の層がシーンにあるか。 */
    public boolean contains(int nodeId) {
        return nodeId > 0 && first.get(nodeId) >= 0;
    }

    /**
     * 節 {@code nodeId} の層（{@code scrollContainersOnly} ならスクロールコンテナの層だけ）から根までの層を、層ごとに 1 度 {@code v} へ渡す
     * （内から外へ。共有する祖先は {@code seen} で 1 度だけ。{@code seen} は呼び出し側が持つ印の表で、null なら印を付けない）。
     */
    public void forEachToRoot(int nodeId, boolean scrollContainersOnly, java.util.Set<SceneLayer> seen, Visitor v) {
        if (nodeId <= 0) return;
        int at = first.get(nodeId);
        if (at < 0) return;
        walkUp(at, scrollContainersOnly, seen, v);
        int[] m = more.get(nodeId);
        if (m != null) for (int i : m) walkUp(i, scrollContainersOnly, seen, v);
    }

    private void walkUp(int at, boolean scrollContainersOnly, java.util.Set<SceneLayer> seen, Visitor v) {
        if (scrollContainersOnly && !layers[at].isScrollContainer()) return;
        for (int i = at; i >= 0; i = parent[i]) {
            SceneLayer l = layers[i];
            if (seen != null && !seen.add(l)) return; // ここから上は前の道で渡した
            int p = parent[i];
            v.visit(l, p >= 0 ? layers[p].children.chunks[chunk[i]] : null);
        }
    }
}
