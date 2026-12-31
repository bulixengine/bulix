package io.github.bulixengine.core.l4_paint.scene_building.display_scene;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 節の番号からシーンの層を引く問い（BX-237B。計画書 §1.4 決定 Y）: 根から、番号を含む部分木（チャンクが持ち、層が子のチャンクと自分の番号から求める番号の範囲
 * {@link SceneLayer#nodeLo}・{@link SceneLayer#nodeHi}）だけへ下りる。
 *
 * <p>以前はシーンの実体ごとに文書全体をなめて索引（節 → 層の表と、層から根までの道の表 {@code ScenePaths}）を作っていたので、シーンを組み直す
 * フレームのたびに費用が文書の大きさに比例した。番号の範囲は包含矩形と同じく層を作るときに子から作る値で、問いの費用は道の深さ × 道の上の
 * 範囲が番号を含むチャンク・層の数（文書を読み込んだ順に番号が振られるので、兄弟の範囲はふつう重ならない）。範囲は番号を含む部分木を
 * 必ず含むので、番号が使い回されて範囲が広がっても答えは変わらない（下りる数が増えるだけ）。記憶も索引も持たない。</p>
 */
public final class SceneNodeSearch {
    /** 道の層を受け取る。{@code in} は {@code layer} を含む親のチャンク（根なら null）。 */
    @FunctionalInterface
    public interface PathVisitor {
        void visit(SceneLayer layer, SceneChunk in);
    }

    /**
     * 節の層に着いた道を、根から層までの並びで受け取る（BX-313G。{@code MovingLayers} が道を 1 度だけ求めて持つ）。{@code layers[0..depth]} が
     * 根から節の層まで、{@code in[k]} は {@code layers[k]} を含む親のチャンク（根は null）。配列は作業領域で、呼び出しの外へ持ち出さない。
     */
    @FunctionalInterface
    public interface MatchVisitor {
        void match(SceneLayer[] layers, SceneChunk[] in, int depth);
    }

    private SceneNodeSearch() {}

    private static boolean covers(int id, int lo, int hi) {
        return id >= lo && id <= hi;
    }

    /** 根 {@code root} の下で節 {@code id} の最初の層（描く順。無ければ null）。 */
    public static SceneLayer first(SceneLayer root, int id) {
        return id > 0 && covers(id, root.nodeLo(), root.nodeHi()) ? firstIn(root, id) : null;
    }

    private static SceneLayer firstIn(SceneLayer l, int id) {
        if (l.nodeId() == id) return l;
        for (SceneChunk c : l.children.chunks) {
            if (!covers(id, c.nodeLo, c.nodeHi)) continue;
            for (SceneLayer k : c.layers) {
                if (!covers(id, k.nodeLo(), k.nodeHi())) continue;
                SceneLayer r = firstIn(k, id);
                if (r != null) return r;
            }
        }
        return null;
    }

    /** 根 {@code root} の下の節 {@code id} の層の全部を、描く順に {@code out} へ足す。 */
    public static void all(SceneLayer root, int id, List<SceneLayer> out) {
        if (id > 0 && covers(id, root.nodeLo(), root.nodeHi())) allIn(root, id, out);
    }

    private static void allIn(SceneLayer l, int id, List<SceneLayer> out) {
        if (l.nodeId() == id) out.add(l);
        for (SceneChunk c : l.children.chunks) {
            if (!covers(id, c.nodeLo, c.nodeHi)) continue;
            for (SceneLayer k : c.layers) {
                if (covers(id, k.nodeLo(), k.nodeHi())) allIn(k, id, out);
            }
        }
    }

    /** 根 {@code root} の下で、節の番号を持つ層の全部を描く順に {@code v} へ渡す（文書全体をたどる。全部を読む読み手だけが使う）。 */
    public static void forEachNodeLayer(SceneLayer root, Consumer<SceneLayer> v) {
        if (root.nodeLo() > root.nodeHi()) return;
        if (root.nodeId() > 0) v.accept(root);
        for (SceneChunk c : root.children.chunks) {
            if (c.nodeLo > c.nodeHi) continue;
            for (SceneLayer k : c.layers) forEachNodeLayer(k, v);
        }
    }

    /**
     * 根 {@code root} の下の節 {@code id} の層（{@code scrollContainersOnly} ならスクロールコンテナの層だけ）から根までの層を、層ごとに 1 度
     * {@code v} へ渡す（内から外へ。共有する祖先は {@code seen} で 1 度だけ。{@code seen} は呼び出し側が持つ印の表で、null なら印を付けない）。
     */
    public static void forEachToRoot(SceneLayer root, int id, boolean scrollContainersOnly, Set<SceneLayer> seen, PathVisitor v) {
        new Path(scrollContainersOnly, seen, v).walk(root, id);
    }

    /** 根から下りる道（層と、その層を含む親のチャンク）。多くの節を引く呼び手は 1 つを使い回す（{@link #walk}。作業領域で、値は持ち越さない）。 */
    public static final class Path {
        private int id;
        private final boolean scrollOnly;
        private final Set<SceneLayer> seen;
        private final PathVisitor v;
        private final MatchVisitor match;
        private SceneLayer[] layers = new SceneLayer[32];
        private SceneChunk[] in = new SceneChunk[32];

        public Path(boolean scrollOnly, Set<SceneLayer> seen, PathVisitor v) {
            this.scrollOnly = scrollOnly;
            this.seen = seen;
            this.v = v;
            this.match = null;
        }

        /** 節の層ごとに根からの道の全部を {@code match} へ渡す道（印の表を持たない）。 */
        public Path(MatchVisitor match) {
            this.scrollOnly = false;
            this.seen = null;
            this.v = null;
            this.match = match;
        }

        /** 根 {@code root} の下の節 {@code id} の層から根までを渡す（{@link SceneNodeSearch#forEachToRoot} と同じ）。 */
        public void walk(SceneLayer root, int id) {
            if (id <= 0 || !covers(id, root.nodeLo(), root.nodeHi())) return;
            this.id = id;
            down(root, null, 0);
            Arrays.fill(layers, null); // 層を持ち続けない
            Arrays.fill(in, null);
        }

        void down(SceneLayer l, SceneChunk chunk, int depth) {
            if (depth == layers.length) {
                layers = Arrays.copyOf(layers, depth * 2);
                in = Arrays.copyOf(in, depth * 2);
            }
            layers[depth] = l;
            in[depth] = chunk;
            if (l.nodeId() == id && (!scrollOnly || l.isScrollContainer())) {
                if (match != null) match.match(layers, in, depth);
                else up(depth);
            }
            for (SceneChunk c : l.children.chunks) {
                if (!covers(id, c.nodeLo, c.nodeHi)) continue;
                for (SceneLayer k : c.layers) {
                    if (covers(id, k.nodeLo(), k.nodeHi())) down(k, c, depth + 1);
                }
            }
        }

        private void up(int depth) {
            for (int i = depth; i >= 0; i--) {
                SceneLayer l = layers[i];
                if (seen != null && !seen.add(l)) return; // ここから上は前の道で渡した
                v.visit(l, in[i]);
            }
        }
    }

    /**
     * 昇順の節の番号 {@code ids}（先頭の {@code n} 個。重なりなし）のうち、根 {@code root} の下に層があるものの {@code present} を真にする
     * （位置は {@code ids} と同じ）。1 度たどるだけで、下りるのは番号のどれかを含む部分木だけ。
     */
    static void markPresent(SceneLayer root, int[] ids, int n, boolean[] present) {
        int from = lowerBound(ids, 0, n, root.nodeLo());
        int to = upperBound(ids, from, n, root.nodeHi());
        if (from < to) presentIn(root, ids, from, to, present);
    }

    private static void presentIn(SceneLayer l, int[] ids, int from, int to, boolean[] present) {
        if (l.nodeId() > 0) {
            int i = Arrays.binarySearch(ids, from, to, l.nodeId());
            if (i >= 0) present[i] = true;
        }
        for (SceneChunk c : l.children.chunks) {
            int f = lowerBound(ids, from, to, c.nodeLo), t = upperBound(ids, f, to, c.nodeHi);
            if (f >= t) continue;
            for (SceneLayer k : c.layers) {
                int kf = lowerBound(ids, f, t, k.nodeLo()), kt = upperBound(ids, kf, t, k.nodeHi());
                if (kf < kt) presentIn(k, ids, kf, kt, present);
            }
        }
    }

    /** {@code ids[from..to)} で {@code v} 以上の最初の位置。 */
    private static int lowerBound(int[] ids, int from, int to, int v) {
        int lo = from, hi = to;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (ids[mid] < v) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /** {@code ids[from..to)} で {@code v} より大きい最初の位置。 */
    private static int upperBound(int[] ids, int from, int to, int v) {
        int lo = from, hi = to;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (ids[mid] <= v) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }
}
