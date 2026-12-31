package io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion;

import io.github.bulixengine.core.l2_document.css.animation.MotionCurve;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.MotionFrame;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.SceneNodeSearch;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * カリングから外す層の列（BX-236・BX-283。計画書 §1.4 決定 Y・§3.5a）: property tree の動いている値（{@link MotionFrame}）に曲線を持つ節
 * （動いている・遅延の間・{@code forwards} で止まった）の層と、そこから根までの層・それを含むチャンク。今の姿勢が静的な包含矩形の外にありうるので、
 * 描くフレームのカリング・当たり判定の絞り込み・描き直す範囲の先のたどりはこれらを飛ばさない（宣言だけの補間では外さない）。
 *
 * <p>変形の木（{@link TransformTree}）を作るときに、組み合わせるシーンと曲線から 1 度だけ作る不変の値で、読み手（走査器・当たり判定・描き直す範囲）は
 * 同じ値を読む（以前は走査器が毎フレーム、当たり判定がシーンの実体を鍵にした表の外の記憶で、それぞれ求めた）。時刻に依らない: 層・チャンクごとに
 * 下にある曲線の終わる時刻の最大を持ち、「今動いているか」は読み手が自分の時刻で問う（{@link #activeAt}）。
 * 費用は曲線の数 × 道の長さに比例し、文書の大きさに比例しない（シーンは索引を持たないので、節の番号から根から番号を含む部分木へ下りて引く。
 * {@link SceneNodeSearch}）。</p>
 *
 * <p>曲線ごとの節の層の根からの道も出す（BX-313G）: 層割り（{@link Layerization}）は同じシーンと曲線の候補と祖先をこの道から読み、節を
 * 引き直さない（以前は層割りが候補と道で同じ節を 2 回下りた。voidwave の手順で節を引く訪問は本走査の訪問より多かった）。道は層割りを
 * 求められたときに 1 度だけ下りて作る（層を保たない描画器は層割りを読まないので、シーンを作り直すたびに道を詰めない）。道は平らな配列に
 * 詰める（{@link Paths}）。</p>
 */
public final class MovingLayers {
    public static final MovingLayers NONE = new MovingLayers(Map.of(), Map.of(), Double.NEGATIVE_INFINITY, null, null);

    /** 層 → 下（自分を含む）の曲線のうち、終わる時刻の最も遅いもの（時刻を箱に詰めず、曲線を指す）。 */
    private final Map<SceneLayer, MotionCurve> layers;
    /** チャンク → 中の層の下の曲線のうち、終わる時刻の最も遅いもの。 */
    private final Map<SceneChunk, MotionCurve> chunks;
    /** シーンにある節の曲線の終わる時刻の最大。 */
    private final double until;
    /** 作ったシーンの根と曲線（{@link #paths}。{@link #NONE} は null）。 */
    private final SceneLayer root;
    private final MotionFrame motion;
    /** 曲線の節の層の道（初めて読むときに作る。値は根と曲線だけで決まる）。 */
    private Paths paths;

    private MovingLayers(Map<SceneLayer, MotionCurve> layers, Map<SceneChunk, MotionCurve> chunks, double until, SceneLayer root,
                         MotionFrame motion) {
        this.layers = layers;
        this.chunks = chunks;
        this.until = until;
        this.root = root;
        this.motion = motion;
    }

    /** シーン {@code scene} の、{@code motion} に曲線を持つ節の層から根まで。どの節もシーンに無ければ {@link #NONE}。 */
    public static MovingLayers of(DisplayScene scene, MotionFrame motion) {
        if (scene == null || motion == null || motion.isEmpty()) return NONE;
        Builder b = new Builder();
        // 共有する祖先にも終わる時刻の最も遅い曲線を書くので、印の表で道を打ち切らない（曲線の数 × 道の長さ）。道の作業領域は使い回す
        SceneNodeSearch.Path walk = new SceneNodeSearch.Path(false, null, b);
        for (int i = 0, n = motion.size(); i < n; i++) {
            b.curve = motion.curveAt(i);
            b.found = false;
            walk.walk(scene.root, MotionFrame.handleOf(motion.keyAt(i)));
            if (b.found) b.until = Math.max(b.until, b.curve.until());
        }
        return b.layers.isEmpty() ? NONE : new MovingLayers(b.layers, b.chunks, b.until, scene.root, motion);
    }

    /** 1 回の構築の作業領域（道の受け手。曲線ごとに作るラムダと、終わる時刻の箱を作らない）。 */
    private static final class Builder implements SceneNodeSearch.PathVisitor {
        final Map<SceneLayer, MotionCurve> layers = new IdentityHashMap<>();
        final Map<SceneChunk, MotionCurve> chunks = new IdentityHashMap<>();
        MotionCurve curve;
        boolean found;
        double until = Double.NEGATIVE_INFINITY;

        @Override
        public void visit(SceneLayer l, SceneChunk in) {
            found = true;
            MotionCurve old = layers.get(l);
            if (old == null || old.until() < curve.until()) layers.put(l, curve);
            if (in != null) {
                old = chunks.get(in);
                if (old == null || old.until() < curve.until()) chunks.put(in, curve);
            }
        }
    }

    /**
     * 曲線ごとの節の層の根からの道（平らな配列）: 曲線 {@code i} の節の層は {@code matchFrom[i]} から {@code matchFrom[i+1]} の手前まで、
     * 節の層 {@code m} の道は {@code path} の {@code pathFrom[m]} から {@code pathFrom[m+1]} の手前まで（根から節の層の順。最後が節の層）。
     */
    private static final class Paths implements SceneNodeSearch.MatchVisitor {
        final int[] matchFrom;
        int[] pathFrom;
        SceneLayer[] path;
        int matches;

        Paths(SceneLayer root, MotionFrame motion, int layers) {
            int n = motion.size();
            matchFrom = new int[n + 1];
            pathFrom = new int[n + 1];
            path = new SceneLayer[Math.max(16, layers * 2)];
            SceneNodeSearch.Path walk = new SceneNodeSearch.Path(this);
            for (int i = 0; i < n; i++) {
                walk.walk(root, MotionFrame.handleOf(motion.keyAt(i)));
                matchFrom[i + 1] = matches;
            }
        }

        @Override
        public void match(SceneLayer[] at, SceneChunk[] in, int depth) {
            int from = pathFrom[matches];
            if (from + depth + 1 > path.length) path = Arrays.copyOf(path, Math.max(path.length * 2, from + depth + 1));
            System.arraycopy(at, 0, path, from, depth + 1);
            if (++matches + 1 > pathFrom.length) pathFrom = Arrays.copyOf(pathFrom, pathFrom.length * 2);
            pathFrom[matches] = from + depth + 1;
        }
    }

    /** 曲線の節の層の道（初めて読むときに 1 度だけ下りて作る）。 */
    private Paths paths() {
        Paths p = paths;
        if (p == null) paths = p = new Paths(root, motion, layers.size());
        return p;
    }

    /**
     * 曲線の節の層と道を読めるか: シーンの根 {@code sceneRoot} と曲線 {@code m} から作った値（{@link #NONE} はどのシーンでも節の層を持たない）。
     * 違う入力の値を渡したら例外（層割りは同じ変形の木の値を読む）。
     */
    void requireBuiltFor(SceneLayer sceneRoot, MotionFrame m) {
        if (this != NONE && (root != sceneRoot || motion != m)) throw new IllegalArgumentException("曲線の道は別のシーンか曲線の組から作った");
    }

    /** 曲線 {@code i}（{@link MotionFrame} の位置）の節の層の、最初の番号（{@link #matchesTo} の手前まで）。 */
    int matchesFrom(int i) {
        return this == NONE ? 0 : paths().matchFrom[i];
    }

    /** 曲線 {@code i} の節の層の、終わりの番号（含まない）。 */
    int matchesTo(int i) {
        return this == NONE ? 0 : paths().matchFrom[i + 1];
    }

    /** 節の層 {@code m}（描く順）。 */
    SceneLayer matchLayer(int m) {
        Paths p = paths();
        return p.path[p.pathFrom[m + 1] - 1];
    }

    /** 節の層 {@code m} の、根から自分までの道（新しい配列）。 */
    SceneLayer[] pathOf(int m) {
        Paths p = paths();
        return Arrays.copyOfRange(p.path, p.pathFrom[m], p.pathFrom[m + 1]);
    }

    public boolean isEmpty() {
        return layers.isEmpty();
    }

    /** 層 {@code l} が曲線を持つ節の層か、その祖先か（カリングで飛ばさない）。 */
    public boolean contains(SceneLayer l) {
        return !layers.isEmpty() && layers.containsKey(l);
    }

    /** チャンク {@code c} が曲線を持つ節の層か、その祖先を含むか（カリングで飛ばさない）。 */
    public boolean contains(SceneChunk c) {
        return !chunks.isEmpty() && chunks.containsKey(c);
    }

    /** シーンにある節の曲線のどれかが、時刻 {@code now} に動いているか。 */
    public boolean activeAt(double now) {
        return now < until;
    }
}
