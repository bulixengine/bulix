package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.VisualStyle;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.model.BlendMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * 層割り（M3g-1。計画書 §1.20 決定 CI〜CL・§2.3・§3.5d）: 中身を画素で保ち、動いたフレームは重ね直すだけにする層（保つ層）の並び。
 * 描画器（CPU・GPU）は保つ層ごとと、保つ層の間の描画順の区間（段）ごとに画素を持つ。
 *
 * <p><b>合成の理由</b>（Chrome の層の昇格と同じ）: 節の補間（{@link MotionFrame} の曲線）が {@code transform} か {@code opacity} を動かしていて、
 * その時刻に動いていること。補間が終われば層を出て、一から描く（Chrome の降格と同じ。止まった絵は保った画素を写した絵ではなく正確な絵）。
 * 次の層は保たない（値で決める。描画器は「使い回せるか」を調べない）: 節の層が 1 つでない・自分が {@code backdrop-filter} を持つ・自分から
 * 親の保つ層（無ければ根）までの間の層がグループの効果（不透明度・フィルター・混合・マスク・{@code backdrop-filter}・{@code clip-path}）を持つ
 * （保つ層の画素は親の段の上へ重ねるので、間の効果が層を包めない）・保つ層が {@link #MAX_LAYERS} を越える（浅い層・鍵の小さい層から採る）。</p>
 *
 * <p><b>値と鍵</b>: シーンと曲線と時刻から決まる純な関数の値で、変形の木（{@link TransformTree}）を作るときに 1 度だけ作る。時刻が進んでも
 * 動いている曲線の組が変わらなければ同じ実体を返す（{@link #at}）。描画器の画素の置き場の鍵は形（{@link #shape}。保つ層の節の鍵・親・倍率の
 * 値等価）と写す倍率だけ。シーンが作り直されても形が同じなら画素を使い続け、中身の描き直しは描き直す範囲で決める（別の照合を持たない）。</p>
 *
 * <p><b>倍率</b>（{@link #scale}）: 補間の最大の拡大率（変形を動かさなければ静的な変形の拡大率）。描画器はこれに祖先の倍率と画素の比を掛けて
 * 画素にする（Chrome と同じく、拡大の途中で画素が粗くならない）。</p>
 */
public final class Layerization {
    /** 保つ層の数の上限（越えた層は保たず、親の段に描く）。画素のバイトの上限は描画器が持つ（M3g-3）。 */
    public static final int MAX_LAYERS = 32;

    /** 保つ層の無い層割り。 */
    public static final Layerization NONE = new Layerization(null, null, Long.MIN_VALUE, new int[0], new SceneLayer[0], new int[0], new float[0],
            new MotionCurve[0]);

    /**
     * 形（画素の置き場の鍵）: 保つ層の節の鍵（鍵の昇順）・親の保つ層の位置（-1 は根）・倍率。値で比べる（シーンの実体を含まない）。
     */
    public record Shape(int[] keys, int[] parents, float[] scales) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Shape s && Arrays.equals(keys, s.keys) && Arrays.equals(parents, s.parents) && Arrays.equals(scales, s.scales);
        }

        @Override
        public int hashCode() {
            return 31 * (31 * Arrays.hashCode(keys) + Arrays.hashCode(parents)) + Arrays.hashCode(scales);
        }

        @Override
        public String toString() {
            return "Shape" + Arrays.toString(keys) + Arrays.toString(parents) + Arrays.toString(scales);
        }
    }

    private final DisplayScene scene;
    private final MotionFrame motion;
    /** 作った時刻（{@link #at} が、どの曲線が動いていたかを引き直す）。 */
    private final long timeMs;
    private final int[] keys;
    private final SceneLayer[] layers;
    private final int[] parents;
    private final float[] scales;
    /** 合成の理由を持ちうる曲線の全部（今は動いていないものも。{@link #at} が動いている組の変化を見る）。 */
    private final MotionCurve[] candidates;
    private final Shape shape;
    private final IdentityHashMap<SceneLayer, Integer> index = new IdentityHashMap<>();

    private Layerization(DisplayScene scene, MotionFrame motion, long timeMs, int[] keys, SceneLayer[] layers, int[] parents, float[] scales,
                         MotionCurve[] candidates) {
        this.scene = scene;
        this.motion = motion;
        this.timeMs = timeMs;
        this.keys = keys;
        this.layers = layers;
        this.parents = parents;
        this.scales = scales;
        this.candidates = candidates;
        this.shape = new Shape(keys, parents, scales);
        for (int i = 0; i < layers.length; i++) index.put(layers[i], i);
    }

    /** シーン {@code scene} と動いている値 {@code motion} の、時刻 {@code timeMs} の層割り。保つ層が無ければ {@link #NONE}。 */
    public static Layerization of(DisplayScene scene, MotionFrame motion, long timeMs) {
        if (scene == null || motion == null || motion.isEmpty()) return NONE;
        List<Candidate> all = candidates(scene, motion);
        if (all.isEmpty()) return NONE;
        return build(scene, motion, timeMs, all);
    }

    /**
     * 時刻 {@code now} の層割り。動いている曲線の組が作った時刻と同じなら、この実体（毎フレームの費用は合成の理由を持ちうる曲線の数に比例する）。
     */
    public Layerization at(long now) {
        if (scene == null || now == timeMs) return this;
        boolean same = true;
        for (MotionCurve c : candidates) {
            if (c.activeAt(now) != c.activeAt(timeMs)) {
                same = false;
                break;
            }
        }
        if (same) return this;
        List<Candidate> all = candidates(scene, motion);
        return all.isEmpty() ? NONE : build(scene, motion, now, all);
    }

    /** 合成の理由を持ちうる節（{@code transform}・{@code opacity} を動かす曲線を持ち、層が 1 つ）。時刻に依らない。 */
    private static List<Candidate> candidates(DisplayScene scene, MotionFrame motion) {
        List<Candidate> out = new ArrayList<>();
        List<SceneLayer> found = new ArrayList<>();
        for (int i = 0, n = motion.size(); i < n; i++) {
            int key = motion.keyAt(i);
            MotionCurve curve = motion.curveAt(i);
            found.clear();
            SceneNodeSearch.all(scene.root, MotionFrame.handleOf(key), found);
            SceneLayer layer = null;
            int count = 0;
            for (SceneLayer l : found) {
                if (MotionFrame.keyOf(l.node) != key) continue; // 持ち主の節の層と疑似要素の層を分ける
                layer = l;
                count++;
            }
            if (count != 1) continue; // 節の層が 1 つでない（断片に分かれた）なら保たない
            AnimationSpec spec = layer.anchorAnimation();
            if ((curve.channels(spec) & (AnimationSpec.CH_TRANSFORM | AnimationSpec.CH_OPACITY)) == 0) continue;
            out.add(new Candidate(key, layer, curve, spec));
        }
        return out;
    }

    private record Candidate(int key, SceneLayer layer, MotionCurve curve, AnimationSpec spec) {}

    /** 動いている候補から、浅い層・鍵の小さい層の順に保つ層を決める。 */
    private static Layerization build(DisplayScene scene, MotionFrame motion, long now, List<Candidate> all) {
        MotionCurve[] cand = new MotionCurve[all.size()];
        for (int i = 0; i < cand.length; i++) cand[i] = all.get(i).curve;
        // 候補ごとの根からの道（根 → 層）。道の受け手は内から外へ渡すので逆にして持つ
        IdentityHashMap<SceneLayer, SceneLayer[]> paths = new IdentityHashMap<>();
        List<Candidate> active = new ArrayList<>();
        for (Candidate c : all) {
            if (!c.curve.activeAt(now) || hasBackdrop(c.layer)) continue;
            List<SceneLayer> up = new ArrayList<>();
            SceneNodeSearch.forEachToRoot(scene.root, c.layer.nodeId, false, null, (l, in) -> up.add(l));
            int at = up.indexOf(c.layer), end = at; // 同じ番号の層が他にもあれば道が続くので、根で切る
            if (at < 0) continue;
            while (end < up.size() && up.get(end) != scene.root) end++;
            if (end == up.size()) continue;
            SceneLayer[] path = new SceneLayer[end - at + 1];
            for (int k = 0; k < path.length; k++) path[k] = up.get(end - k); // 根から自分まで
            paths.put(c.layer, path);
            active.add(c);
        }
        active.sort((a, b) -> {
            int d = Integer.compare(paths.get(a.layer).length, paths.get(b.layer).length);
            return d != 0 ? d : Integer.compare(a.key, b.key);
        });
        IdentityHashMap<SceneLayer, Candidate> kept = new IdentityHashMap<>();
        IdentityHashMap<SceneLayer, Candidate> movers = new IdentityHashMap<>();
        for (Candidate c : all) movers.put(c.layer, c);
        for (Candidate c : active) {
            if (kept.size() >= MAX_LAYERS) break;
            SceneLayer[] path = paths.get(c.layer);
            boolean clean = true;
            for (int k = path.length - 2; k >= 0; k--) { // 親の保つ層（無ければ根）までの間
                SceneLayer a = path[k];
                if (kept.containsKey(a)) break;
                if (groupEffects(a) || movers.containsKey(a)) { // 保たない動く祖先（不透明度を動かしうる）も層を包めない
                    clean = false;
                    break;
                }
            }
            if (clean) kept.put(c.layer, c);
        }
        if (kept.isEmpty()) return new Layerization(scene, motion, now, new int[0], new SceneLayer[0], new int[0], new float[0], cand);
        List<Candidate> order = new ArrayList<>(kept.values());
        order.sort((a, b) -> Integer.compare(a.key, b.key));
        int n = order.size();
        int[] keys = new int[n], parents = new int[n];
        SceneLayer[] layers = new SceneLayer[n];
        float[] scales = new float[n];
        IdentityHashMap<SceneLayer, Integer> pos = new IdentityHashMap<>();
        for (int i = 0; i < n; i++) pos.put(order.get(i).layer, i);
        for (int i = 0; i < n; i++) {
            Candidate c = order.get(i);
            keys[i] = c.key;
            layers[i] = c.layer;
            scales[i] = scaleOf(c);
            parents[i] = -1;
            SceneLayer[] path = paths.get(c.layer);
            for (int k = path.length - 2; k >= 0; k--) {
                Integer p = pos.get(path[k]);
                if (p != null) {
                    parents[i] = p;
                    break;
                }
            }
        }
        return new Layerization(scene, motion, now, keys, layers, parents, scales, cand);
    }

    /** 層を画素にする拡大率: 変形を動かす曲線なら補間の最大、動かさなければ静的な変形の拡大率（無ければ 1）。 */
    private static float scaleOf(Candidate c) {
        Transform2D t = c.layer.transform;
        float still = t != null ? Math.max(Math.abs(t.sx()), Math.abs(t.sy())) : 1f;
        boolean moves = (c.curve.channels(c.spec) & AnimationSpec.CH_TRANSFORM) != 0;
        float s = moves ? c.curve.maxScale(c.spec) : still;
        return s > 0f ? s : 1f;
    }

    private static boolean hasBackdrop(SceneLayer l) {
        return l.effects != null && l.effects.hasBackdrop();
    }

    /**
     * 層がグループの効果（保つ層を包めないもの）を持つか。自分で塗らない層は {@link SceneLayer#effects} を持たないので、算出スタイルから読む
     * （{@link SceneLayerProps} がスタッキングを決めるのと同じ値）。
     */
    private static boolean groupEffects(SceneLayer l) {
        if (l.clip != null) return true;
        LayerEffects e = l.effects;
        if (e != null && (e.opacity() < 1f || e.animatesOpacity() || !e.filters().isEmpty() || e.blendMode() != BlendMode.NORMAL
                || e.masked() || e.hasBackdrop())) return true;
        if (l.style == null) return false;
        VisualStyle v = l.style.typed().visual;
        return Style.num(v.opacity, 1f) < 1f || !SceneLayerProps.isNone(v.filter) || !SceneLayerProps.isNone(v.clipPath)
                || !SceneLayerProps.isNone(v.backdropFilter) || BlendMode.fromCss(v.mixBlendMode) != BlendMode.NORMAL
                || SceneLayerProps.styleHasMask(l.style);
    }

    /** 形（画素の置き場の鍵）。 */
    public Shape shape() {
        return shape;
    }

    /** 保つ層の数。 */
    public int size() {
        return keys.length;
    }

    public boolean isEmpty() {
        return keys.length == 0;
    }

    /** {@code i} 番目（節の鍵の昇順）の保つ層の節の鍵（{@link MotionFrame#keyOf}）。 */
    public int key(int i) {
        return keys[i];
    }

    /** {@code i} 番目の保つ層（作ったシーンの層）。 */
    public SceneLayer layer(int i) {
        return layers[i];
    }

    /** {@code i} 番目の保つ層の親の保つ層の位置（根の段に重ねるなら -1）。 */
    public int parent(int i) {
        return parents[i];
    }

    /** {@code i} 番目の保つ層を画素にする拡大率（祖先の倍率と画素の比は描画器が掛ける）。 */
    public float scale(int i) {
        return scales[i];
    }

    /** 層 {@code l}（作ったシーンの層）が保つ層なら位置、そうでなければ -1。 */
    public int indexOf(SceneLayer l) {
        Integer i = index.get(l);
        return i != null ? i : -1;
    }

    @Override
    public String toString() {
        return "Layerization" + shape;
    }
}
