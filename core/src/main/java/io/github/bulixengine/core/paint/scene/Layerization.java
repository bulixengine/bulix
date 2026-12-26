package io.github.bulixengine.core.paint.scene;

import io.github.bulixengine.core.css.MotionCurve;
import io.github.bulixengine.core.css.ClipPath;
import io.github.bulixengine.core.css.FilterList;
import io.github.bulixengine.core.css.Style;
import io.github.bulixengine.core.css.VisualStyle;
import io.github.bulixengine.core.css.model.AnimationSpec;
import io.github.bulixengine.core.paint.model.BlendMode;
import io.github.bulixengine.core.paint.model.FilterOp;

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
 * 次の層は保たない（値で決める。描画器は「使い回せるか」を調べない）: 節の層が 1 つでない・自分か子孫が {@code backdrop-filter}・自分が {@code clip-path}・
 * マスクを持つ・根から自分までの祖先が補間で動く（祖先の動きが層を包めない）・祖先が保つ層（入れ子は保たない。中の動く
 * 層は外の保つ層の局所で描き直す）・子孫が最上位の層へ出るか包含矩形が描く位置を表さない（sticky・アンカー追従）・包含矩形が {@link #MAX_SIDE} を越える・保つ層が {@link #MAX_LAYERS} を越える（浅い層・鍵の小さい層から
 * 採る）。描画器は画素のバイトの上限で採る順の初めの層だけに絞る（{@link #first}）。根の重ねの文脈で混ぜる要素（{@code mix-blend-mode}）に保たない
 * 要素があれば、どの層も保たない（段の中では下の層と前の段の絵と混ざらない）。{@code backdrop-filter} のあるシーンも保つ（M3g-9。以前は保たな
 * かった。根へ直に重ねる背景のフィルターは、描画器が下の段と層を重ねた絵を読む）。</p>
 *
 * <p><b>スクロールの中身の層</b>（M9-2F。{@link ScrollLayering}）: スクロール量が 0 でないコンテナの中身も 1 層にする（{@link #withScrollers}。
 * 鍵はコンテナの鍵の符号を返したもの〈{@link ScrollLayering#contentKey}〉、倍率は 1、いつも保つ値打ちがある）。中のスクロールコンテナが動いた
 * 層は描画側が描き直す範囲にする（{@code LayerDamage}。以前は子孫にスクロールコンテナのある層を保たなかった）。補間の層とスクロールの中身の
 * 層は入れ子にしない（浅い方を採る。同じ深さならスクロールの中身）。ただしビューポートの中身（M8-23 ④）は他に保つ層が無いときだけ採る
 * （中の補間とスクロールの層を奪わない。他の層があれば文書のスクロールは見える帯を描き直す）。</p>
 *
 * <p><b>グループの効果の内側の層</b>（M3g-8。{@link #nested}）: 祖先がグループの効果（不透明度・フィルター・混合・マスク・{@code clip-path}・
 * 混ぜる子孫を囲う文脈）を持つ層も保つ。描画器は層の画素を段の区切りにせず、祖先のグループの層へ描く順の所で写す（Chrome の render surface:
 * 祖先の効果は層の画素の束にかかる）。以前は祖先の効果が層を包めないとして保たなかった。</p>
 *
 * <p><b>値と鍵</b>: シーンと曲線と時刻から決まる純な関数の値で、変形の木（{@link TransformTree}）を作るときに 1 度だけ作る。時刻が進んでも
 * 動いている曲線の組が変わらなければ同じ実体を返す（{@link #at}）。描画器の画素の置き場の鍵は形（{@link #shape}。保つ層の節の鍵・倍率の
 * 値等価）と写す倍率だけ。シーンが作り直されても形が同じなら画素を使い続け、中身の描き直しは描き直す範囲で決める（別の照合を持たない）。</p>
 *
 * <p><b>倍率</b>（{@link #scale}）: 補間の最大の拡大率（変形を動かさなければ静的な変形の拡大率）。描画器はこれに祖先の倍率と画素の比を掛けて
 * 画素にする（Chrome と同じく、拡大の途中で画素が粗くならない）。</p>
 */
public final class Layerization {
    /** 保つ層の数の上限（越えた層は保たず、親の段に描く）。画素のバイトの上限は描画器が持つ（M3g-3）。 */
    public static final int MAX_LAYERS = 32;
    /** 保つ層の包含矩形の 1 辺の上限（CSS px。越えた層は保たない。画素のバイトの上限は描画器が持つ）。 */
    public static final float MAX_SIDE = 4096f;

    /** 保つ層の無い層割り。 */
    public static final Layerization NONE = new Layerization(null, null, MovingLayers.NONE, Double.NEGATIVE_INFINITY, new int[0], new SceneLayer[0], new float[0],
            new int[0], new MotionCurve[0], LayerWorth.NONE, new boolean[0], new boolean[0], LayerPaths.NONE);

    /** 形（画素の置き場の鍵）: 保つ層の節の鍵（鍵の昇順）と倍率。値で比べる（シーンの実体を含まない）。 */
    public record Shape(int[] keys, float[] scales) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Shape s && Arrays.equals(keys, s.keys) && Arrays.equals(scales, s.scales);
        }

        @Override
        public int hashCode() {
            return 31 * Arrays.hashCode(keys) + Arrays.hashCode(scales);
        }

        @Override
        public String toString() {
            return "Shape" + Arrays.toString(keys) + Arrays.toString(scales);
        }
    }

    private final DisplayScene scene;
    private final MotionFrame motion;
    /** 曲線の節の層と根からの道（変形の木が 1 度だけ求めた値。{@link MovingLayers}。M9-2G）。 */
    private final MovingLayers moving;
    /** 作った時刻（{@link #at} が、どの曲線が動いていたかを引き直す）。 */
    private final double timeMs;
    private final int[] keys;
    private final SceneLayer[] layers;
    private final float[] scales;
    /** 位置を採る順（浅い層・鍵の小さい層から。{@link #first}）。 */
    private final int[] priority;
    /** 合成の理由を持ちうる曲線の全部（今は動いていないものも。{@link #at} が動いている組の変化を見る）。 */
    private final MotionCurve[] candidates;
    /** 保つ層ごとの費用の入力（{@link #promoted} が描画器の重みで値打ちを決める。M9-2G）。 */
    private final LayerWorth costs;
    /** 祖先がグループの効果を持つ層か（{@link #nested}。M3g-8）。 */
    private final boolean[] nested;
    /** スクロールの中身の層か（{@link #isScroll}。M9-2F）。 */
    private final boolean[] scroll;
    /** 曲線を持たない保つ層の錨への道（{@link #paths}。M9-2K）。 */
    private final LayerPaths paths;
    /** 値打ちのある層だけの層割りと、それを決めた重み（{@link #promoted}。初めて聞かれた重みで 1 度だけ決める）。 */
    private Layerization promoted;
    private LayerCost.Weights promotedFor;
    /** 全ての層を描く順の所で写す層割り（{@link #pasted}。初めて聞かれたときに 1 度だけ作る）。 */
    private Layerization pasted;
    /** 全ての層を描く順の所で写すか（{@link #pasted}。{@link #nested} は全て真）。 */
    private boolean pastesAll;
    private final Shape shape;
    /** 保つ層ごとの自分の変形の前の包含矩形（{@link SceneLayer#contentBounds}。{@link #bounds}）。 */
    private final float[][] bounds;
    private final IdentityHashMap<SceneLayer, Integer> index = new IdentityHashMap<>();

    private Layerization(DisplayScene scene, MotionFrame motion, MovingLayers moving, double timeMs, int[] keys, SceneLayer[] layers, float[] scales,
                         int[] priority, MotionCurve[] candidates, LayerWorth costs, boolean[] nested, boolean[] scroll, LayerPaths paths) {
        this.paths = paths;
        this.scene = scene;
        this.motion = motion;
        this.moving = moving;
        this.timeMs = timeMs;
        this.keys = keys;
        this.layers = layers;
        this.scales = scales;
        this.priority = priority;
        this.candidates = candidates;
        this.costs = costs;
        this.nested = nested;
        this.scroll = scroll;
        this.shape = new Shape(keys, scales);
        this.bounds = new float[layers.length][];
        for (int i = 0; i < layers.length; i++) {
            if (scroll[i]) { // 中身の層の画素は窓（コンテナの枠の大きさ）で決まる: 見積もりはコンテナの枠
                bounds[i] = new float[]{0f, 0f, layers[i].w, layers[i].h};
                continue;
            }
            index.put(layers[i], i);
            bounds[i] = layers[i].contentBounds();
        }
    }

    /**
     * シーン {@code scene} と動いている値 {@code motion} の、時刻 {@code timeMs} の層割り。保つ層が無ければ {@link #NONE}。曲線の節の層と
     * 道は同じシーンと曲線から作った {@code moving}（{@link TransformTree#unculled}）を読み、節を引き直さない（M9-2G）。
     */
    public static Layerization of(DisplayScene scene, MotionFrame motion, MovingLayers moving, double timeMs) {
        if (scene == null || scene.root == null) return NONE;
        MotionFrame m = motion != null ? motion : MotionFrame.NONE;
        if (m.isEmpty() && !scene.root.children.hintsLayer) return NONE;
        moving.requireBuiltFor(scene.root, m);
        List<Candidate> all = candidates(scene, m, moving);
        if (all.isEmpty()) return NONE;
        return build(scene, m, moving, timeMs, all);
    }

    /**
     * 時刻 {@code now} の層割り。動いている曲線の組が作った時刻と同じなら、この実体（毎フレームの費用は合成の理由を持ちうる曲線の数に比例する）。
     */
    public Layerization at(double now) {
        if (scene == null || now == timeMs) return this;
        boolean same = true;
        for (MotionCurve c : candidates) { // 印だけの候補（曲線が無い）はいつも動いている扱いで、組は変わらない
            if (c.activeAt(now) != c.activeAt(timeMs)) {
                same = false;
                break;
            }
        }
        if (same) return this;
        List<Candidate> all = candidates(scene, motion, moving);
        return all.isEmpty() ? NONE : build(scene, motion, moving, now, all);
    }

    /**
     * 合成の理由を持ちうる節（{@code transform}・{@code opacity} を動かす曲線を持つか、{@code will-change} でそれらを挙げ〔M3g-11〕、層が 1 つ）。
     * 時刻に依らない。
     */
    private static List<Candidate> candidates(DisplayScene scene, MotionFrame motion, MovingLayers moving) {
        List<Candidate> out = new ArrayList<>();
        if (scene.root.children.hintsLayer) hinted(scene.root.children, motion, out);
        for (int i = 0, n = motion.size(); i < n; i++) {
            int key = motion.keyAt(i);
            MotionCurve curve = motion.curveAt(i);
            int match = -1, count = 0;
            for (int m = moving.matchesFrom(i), to = moving.matchesTo(i); m < to; m++) { // 節の層（描く順）
                if (MotionFrame.keyOf(moving.matchLayer(m)) != key) continue; // 持ち主の節の層と疑似要素の層を分ける
                match = m;
                count++;
            }
            if (count != 1) continue; // 節の層が 1 つでない（断片に分かれた）なら保たない
            SceneLayer layer = moving.matchLayer(match);
            AnimationSpec spec = layer.anchorAnimation();
            if ((curve.channels(spec) & (AnimationSpec.CH_TRANSFORM | AnimationSpec.CH_OPACITY)) == 0) continue;
            out.add(new Candidate(key, layer, curve, spec, false, match));
        }
        return out;
    }

    /**
     * {@code will-change} で層にする印を持つ層（M3g-11。Chrome と同じく補間が無くても合成の理由）。印の伝わる並び（{@link SceneChildren#hintsLayer}）
     * だけを下りる（費用は印を持つ層までの道）。節の層が 1 つでない（断片に分かれた）節と、補間の曲線を持つ節（曲線の候補が持つ）は除く。
     */
    private static void hinted(SceneChildren children, MotionFrame motion, List<Candidate> out) {
        java.util.HashMap<Integer, SceneLayer> once = new java.util.HashMap<>();
        java.util.HashSet<Integer> split = new java.util.HashSet<>();
        java.util.ArrayDeque<SceneChildren> todo = new java.util.ArrayDeque<>();
        todo.add(children);
        while (!todo.isEmpty()) {
            for (SceneChunk c : todo.poll().chunks) {
                if (!c.hintsLayer) continue;
                for (SceneLayer l : c.layers) {
                    if (!l.hintsLayer()) continue;
                    if (l.ownLayerHint() && MotionFrame.keyOf(l) != 0) {
                        int key = MotionFrame.keyOf(l);
                        if (once.putIfAbsent(key, l) != null) split.add(key);
                    }
                    if (l.children.hintsLayer) todo.add(l.children);
                }
            }
        }
        for (var e : once.entrySet()) {
            int key = e.getKey();
            if (split.contains(key) || (!motion.isEmpty() && motion.curve(key) != null)) continue;
            out.add(new Candidate(key, e.getValue(), null, null, false, -1));
        }
    }

    /**
     * 候補。{@code curve} が null なら {@code will-change} の印だけの候補（M3g-11。いつも動いている扱い・静的な変形の倍率）か、スクロールの
     * 中身の候補（{@code scroll}。{@code layer} はコンテナ。M9-2F）。
     */
    private record Candidate(int key, SceneLayer layer, MotionCurve curve, AnimationSpec spec, boolean scroll, int match) {
        boolean activeAt(double now) {
            return curve == null || curve.activeAt(now);
        }
    }

    /**
     * 層割り {@code base}（シーン {@code scene}・動いている値 {@code motion} の時刻 {@code now} のもの）に、スクロールの中身の層の候補
     * {@code containers}（{@link ScrollLayering#scrolled}）を足した層割り（M9-2F）。候補が無ければ {@code base}。値だけで決まる（同じ
     * {@code base} と同じコンテナの列なら形は値で等しい）。費用は候補の数とシーンの深さに比例し、描画器は入力が変わったときだけ求める。
     * 曲線の節の層と道は {@code moving}（同じシーンと曲線の {@link TransformTree#unculled}）を読む。
     */
    public static Layerization withScrollers(Layerization base, DisplayScene scene, MotionFrame motion, MovingLayers moving, double now,
                                             List<SceneLayer> containers) {
        if (containers.isEmpty() || scene == null || scene.root == null) return base;
        MotionFrame m = motion != null ? motion : MotionFrame.NONE;
        moving.requireBuiltFor(scene.root, m);
        List<Candidate> all = m.isEmpty() && !scene.root.children.hintsLayer ? new ArrayList<>() : candidates(scene, m, moving);
        for (SceneLayer c : containers) all.add(new Candidate(ScrollLayering.contentKey(MotionFrame.keyOf(c)), c, null, null, true, -1));
        return build(scene, m, moving, now, all);
    }

    /** 動いている候補から、浅い層・鍵の小さい層の順に保つ層を決める。 */
    private static Layerization build(DisplayScene scene, MotionFrame motion, MovingLayers moving, double now, List<Candidate> all) {
        int curves = 0;
        for (Candidate c : all) if (c.curve != null) curves++;
        MotionCurve[] cand = new MotionCurve[curves];
        for (int i = 0, j = 0; i < all.size(); i++) if (all.get(i).curve != null) cand[j++] = all.get(i).curve;
        // 候補ごとの根からの道（根 → 層）。曲線の候補は変形の木が求めた道を読み（M9-2G）、印・スクロールの中身の候補（曲線の無い節）は
        // ここで引く。道の受け手は内から外へ渡すので逆にして持つ
        IdentityHashMap<Candidate, SceneLayer[]> paths = new IdentityHashMap<>();
        IdentityHashMap<Candidate, LayerPaths.Path> reach = new IdentityHashMap<>();
        List<Candidate> active = new ArrayList<>();
        for (Candidate c : all) {
            if (!c.activeAt(now) || !(c.scroll ? ScrollLayering.eligible(c.layer) : retainable(c.layer))) continue;
            if (c.match >= 0) {
                paths.put(c, moving.pathOf(c.match));
                active.add(c);
                continue;
            }
            LayerPaths.Path p = LayerPaths.pathTo(scene.root, c.layer); // 走査が錨へ届く道としても持つ（LayerPaths。M9-2K）
            if (p == null) continue;
            paths.put(c, p.layers());
            reach.put(c, p);
            active.add(c);
        }
        // 浅い層から（スクロールの中身はコンテナの子の深さ。同じ深さなら鍵の小さい順で、中身の層〈負の鍵〉が先）。ビューポートの中身は最後
        // （中の層を全て包むので、他に保つ層があれば採らない。M8-23 ④）
        active.sort((a, b) -> {
            int v = Boolean.compare(a.key == ScrollLayering.VIEWPORT_CONTENT_KEY, b.key == ScrollLayering.VIEWPORT_CONTENT_KEY);
            if (v != 0) return v;
            int d = Integer.compare(paths.get(a).length + (a.scroll ? 1 : 0), paths.get(b).length + (b.scroll ? 1 : 0));
            return d != 0 ? d : Integer.compare(a.key, b.key);
        });
        IdentityHashMap<SceneLayer, Candidate> kept = new IdentityHashMap<>(); // 層の部分木を持つ層（中身の層はコンテナ）
        IdentityHashMap<SceneLayer, Candidate> blendKept = new IdentityHashMap<>(); // 自分の効果ごと保つ層（補間の層だけ）
        List<Candidate> taken = new ArrayList<>(); // 採った順（浅い層・鍵の小さい層から）
        IdentityHashMap<SceneLayer, Candidate> movers = new IdentityHashMap<>();
        for (Candidate c : all) if (!c.scroll) movers.put(c.layer, c);
        java.util.Set<Candidate> inGroup = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (Candidate c : active) {
            if (taken.size() >= MAX_LAYERS) break;
            if (c.key == ScrollLayering.VIEWPORT_CONTENT_KEY && !taken.isEmpty()) break; // 保つ層を入れ子にしない
            SceneLayer[] path = paths.get(c);
            boolean clean = true, grouped = false;
            // 根までの祖先（保つ層の入れ子は保たない）。中身の層はコンテナ自身も祖先（コンテナの効果は中身の層の外で掛かる）
            for (int k = path.length - (c.scroll ? 1 : 2); k >= 0; k--) {
                SceneLayer a = path[k];
                // 動く祖先（不透明度を動かしうる）は層を包めない。根の混ぜる子孫は下で見る（根は画面そのもの）
                if (kept.containsKey(a) || movers.containsKey(a) || a.def.role() == io.github.bulixengine.core.dom.element.ElementRole.SCENE_PANEL) { // 3D の板の中は板の画素へ描く（P6c）
                    clean = false;
                    break;
                }
                // グループの効果の祖先は、層の画素をグループの層へ描く順の所で写す（M3g-8。Chrome の render surface）
                grouped |= groupEffects(a, k > 0);
            }
            if (clean) {
                kept.put(c.layer, c);
                if (!c.scroll) blendKept.put(c.layer, c);
                taken.add(c);
                if (grouped) inGroup.add(c);
            }
        }
        // 根の重ねの文脈で混ぜる要素（mix-blend-mode）は、全部が保つ層なら重ねるときに下の絵の全部と混ぜる。保たない要素が段の中で混ぜると、
        // 前の段と層の絵が下に無いので見た目が変わる。その場合は保たない（値で決める）
        if (!taken.isEmpty() && !rootBlendsAreKept(scene.root.children, blendKept)) taken.clear();
        if (taken.isEmpty()) {
            return new Layerization(scene, motion, moving, now, new int[0], new SceneLayer[0], new float[0], new int[0], cand, LayerWorth.NONE, new boolean[0],
                    new boolean[0], LayerPaths.NONE);
        }
        List<Candidate> order = new ArrayList<>(taken);
        order.sort((a, b) -> Integer.compare(a.key, b.key));
        int n = order.size();
        int[] keys = new int[n];
        SceneLayer[] layers = new SceneLayer[n];
        float[] scales = new float[n];
        boolean[] nested = new boolean[n], scroll = new boolean[n];
        LayerPaths.Path[] reachOf = new LayerPaths.Path[n];
        for (int i = 0; i < n; i++) {
            Candidate c = order.get(i);
            reachOf[i] = reach.get(c);
            keys[i] = c.key;
            layers[i] = c.layer;
            scales[i] = scaleOf(c);
            nested[i] = inGroup.contains(c);
            scroll[i] = c.scroll;
        }
        int[] priority = new int[n];
        for (int k = 0; k < n; k++) priority[k] = order.indexOf(taken.get(k));
        // 費用の入力は描画器に依らず 1 度だけ読む。値打ちは描画器の重みで決める（M9-2G）
        return new Layerization(scene, motion, moving, now, keys, layers, scales, priority, cand,
                LayerWorth.of(scene, layers, scales, scroll, movers.keySet()), nested, scroll, new LayerPaths(reachOf));
    }

    /**
     * 重み {@code w}（描画器ごと。{@link LayerCost.Weights}）で保つ値打ちのある層だけの層割り（M3g-5 ④。決定 CN）: 層を保たずに描く費用が重ねる
     * 費用の {@link LayerCost#PROMOTE} 倍を越える層だけ（スクロールの中身の層はいつも値打ちがある）。安価な層は保たず、親の段に描く（動いたフレームは
     * 段の範囲を描き直す）。値だけで決まる（初めて聞かれた重みで 1 度だけ決め、同じ重みなら同じ実体。全部が値打ちを持てばこの実体）。
     */
    public Layerization promoted(LayerCost.Weights w) {
        if (keys.length == 0) return this;
        if (w == promotedFor) return promoted;
        boolean[] keep = costs.worth(w, !pastesAll);
        boolean all = true;
        for (boolean b : keep) all &= b;
        promoted = all ? this : subset(keep);
        promotedFor = w;
        return promoted;
    }

    /**
     * この層割りのうち、同じ層割りから選んだ {@code chosen}（{@link #pasted} の {@link #promoted} など）が保つ層だけ（鍵で照らす。比較の基準: 別の
     * 置き場と同じ層を保つ。M9-2G）。
     */
    public Layerization keeping(Layerization chosen) {
        boolean[] keep = new boolean[keys.length];
        boolean all = true;
        for (int i = 0; i < keys.length; i++) {
            for (int k : chosen.keys) if (k == keys[i]) { keep[i] = true; break; }
            all &= keep[i];
        }
        return all ? this : subset(keep);
    }

    /** {@code i} 番目の保つ層が重み {@code w} で保つ値打ちのある層か（{@link #promoted}）。 */
    boolean worth(LayerCost.Weights w, int i) {
        return costs.worth(w, !pastesAll)[i];
    }

    /**
     * 採る順の初めの {@code n} 層だけを保つ層割り（描画器の画素のバイトの上限。決定 CK ④）。越えた層は保たず、親の段に描く。{@code n} が
     * 層の数以上ならこの実体。値だけで決まる（同じ層割りと {@code n} なら形は値で等しい）。
     */
    public Layerization first(int n) {
        if (n >= keys.length) return this;
        if (n <= 0) return NONE;
        boolean[] keep = new boolean[keys.length];
        for (int k = 0; k < n; k++) keep[priority[k]] = true;
        return subset(keep);
    }

    /** {@code keep} が真の層だけの層割り（採る順は保つ）。 */
    private Layerization subset(boolean[] keep) {
        int n = 0;
        for (boolean b : keep) if (b) n++;
        if (n == 0) return NONE;
        int[] k2 = new int[n], p2 = new int[n], remap = new int[keys.length];
        SceneLayer[] l2 = new SceneLayer[n];
        float[] s2 = new float[n];
        boolean[] n2 = new boolean[n], c2 = new boolean[n];
        for (int i = 0, j = 0; i < keys.length; i++) {
            if (!keep[i]) continue;
            remap[i] = j;
            k2[j] = keys[i];
            l2[j] = layers[i];
            n2[j] = nested[i];
            c2[j] = scroll[i];
            s2[j++] = scales[i];
        }
        for (int k = 0, j = 0; k < priority.length; k++) if (keep[priority[k]]) p2[j++] = remap[priority[k]];
        Layerization out = new Layerization(scene, motion, moving, timeMs, k2, l2, s2, p2, candidates, costs.subset(keep), n2, c2, paths.subset(keep));
        out.pastesAll = pastesAll;
        return out;
    }

    /**
     * 全ての層をグループの効果の内側の層（{@link #nested}）として扱う層割り（M3g-10。GPU の描画器）: 描画器は段を持たず、層の画素を描く順の所で
     * 描く先（主の描画先かグループの層）へ写す。層自身の変形・不透明度の変化は根の段の描き直す範囲になる（主の描画先が前の絵を持ち、その範囲を
     * 描く順に描き直す）。そこで保つ値打ち（{@link #promoted}）は下の描き直しを数えず、中身を描く費用が写す費用の {@link LayerCost#PROMOTE} 倍を
     * 越える層だけ。形（{@link #shape}）は同じ。値だけで決まる。
     */
    public Layerization pasted() {
        Layerization p = pasted;
        if (p != null) return p;
        if (pastesAll || keys.length == 0) return pasted = this;
        // 値打ちは下の描き直しを数えない（層が動けば下は根の段の範囲として描き直すので、保っても保たなくても同じ）: 中身を描く費用と写す費用だけ
        // （{@link #promoted} が pastesAll を見る）
        p = new Layerization(scene, motion, moving, timeMs, keys, layers, scales, priority, candidates, costs, nested, scroll, paths);
        p.pastesAll = true;
        p.pasted = p;
        return pasted = p;
    }

    /** 採る順で {@code rank} 番目の保つ層の位置（{@link #first} が残す順）。 */
    public int byPriority(int rank) {
        return priority[rank];
    }

    /** ぼかしの層を縮めて持ち始める、画素の座標の標準偏差（M3g-5 ③。決定 CM）。 */
    public static final double LOD_SIGMA = 12.0;
    /** 縮めた後も保つ画素の座標の標準偏差の下限と、縮める比の上限。 */
    public static final double LOD_MIN_SIGMA = 6.0;
    public static final int LOD_MAX = 8;

    /**
     * ぼかした層を縮めて持つ比（M3g-5 ③。決定 CM。1・2・4・8）: 層自身のフィルターの最後がぼかしで、倍率 {@code k}（画素 / CSS px）での標準偏差
     * が {@link #LOD_SIGMA} 以上なら、縮めた後の標準偏差が {@link #LOD_MIN_SIGMA} を下回らない最大の 2 の冪（{@link #LOD_MAX} まで）。ぼかしの後の
     * 絵は細かい形を持たないので、縮めた画素を双一次で戻しても見た目が変わらない（ぼかし自身も σ ≥ 12 は縮めた格子で解く。{@code Blur}）。
     * 最後がぼかしでなければ（ぼかしの後に {@code contrast} などで縁を立てる）縮めない。値だけで決まる。
     */
    public static int blurDivisor(SceneLayer l, double k) {
        LayerEffects e = l.effects;
        if (e == null || e.filters().isEmpty()) return 1;
        FilterOp last = e.filters().getLast();
        if (last.kind() != FilterOp.Kind.BLUR) return 1;
        double sigma = last.amount() * k;
        if (!(sigma >= LOD_SIGMA)) return 1;
        int n = 1;
        while (n < LOD_MAX && sigma / (2 * n) >= LOD_MIN_SIGMA) n *= 2;
        return n;
    }

    /** 層を画素にする拡大率: 変形を動かす曲線なら補間の最大、動かさなければ静的な変形の拡大率（無ければ 1）。 */
    private static float scaleOf(Candidate c) {
        if (c.scroll) return 1f;
        Transform2D t = c.layer.transform;
        float still = t != null ? Math.max(Math.abs(t.sx()), Math.abs(t.sy())) : 1f;
        boolean moves = c.curve != null && (c.curve.channels(c.spec) & AnimationSpec.CH_TRANSFORM) != 0;
        float s = moves ? c.curve.maxScale(c.spec) : still;
        return s > 0f ? s : 1f;
    }

    /**
     * 層そのものを保てるか: 自分も子孫も背景を読まない・切り抜き（{@code clip-path}・マスク）を持たない・子孫が最上位の層へ出ない（描く順が部分木で
     * 続く）・包含矩形が描く位置を表す（sticky・アンカー追従が無い）・包含矩形が {@link #MAX_SIDE} に収まる。
     */
    private static boolean retainable(SceneLayer l) {
        LayerEffects e = l.effects;
        // 自分か子孫が背景を読む層は保たない（層の画素の中では、層の外の下の絵を読めない。M3g-9）
        if (l.clip != null || l.backdropBelow() || (e != null && (e.hasBackdrop() || e.masked()))) return false;
        if (l.style != null) {
            VisualStyle v = l.style.typed().visual;
            if (!FilterList.isNone(v.backdropFilter) || !ClipPath.isNone(v.clipPath) || SceneLayerProps.styleHasMask(l.style)) {
                return false;
            }
        }
        if ((l.children.propagatedLayers & SceneLayer.LAYER_HOIST) != 0 || l.children.hasDynamicBounds || l.sticky != null || l.follow != null) {
            return false;
        }
        return l.boundsMaxX - l.boundsMinX <= MAX_SIDE && l.boundsMaxY - l.boundsMinY <= MAX_SIDE;
    }

    /**
     * 層がグループの効果（保つ層を包めないもの）を持つか。混ぜる子孫を囲う文脈（{@code isolate}）も含む（根は除く: {@code isolates} が偽。根の
     * 混ぜる子孫は {@link #rootBlendsAreKept}）。自分で塗らない層は {@link SceneLayer#effects} を持たないので、算出スタイルから読む
     * （{@link SceneLayerProps} がスタッキングを決めるのと同じ値）。
     */
    private static boolean groupEffects(SceneLayer l, boolean isolates) {
        if (l.clip != null && !l.cutsRect()) return true; // 古い clip の矩形は層を作らない（祖先の overflow と同じ）
        LayerEffects e = l.effects;
        if (e != null && (e.opacity() < 1f || !e.filters().isEmpty() || e.blendMode() != BlendMode.NORMAL
                || e.masked() || e.hasBackdrop() || (isolates && e.isolate()))) return true;
        if (l.style == null) return false;
        VisualStyle v = l.style.typed().visual;
        return Style.num(v.opacity, 1f) < 1f || !FilterList.isNone(v.filter) || !ClipPath.isNone(v.clipPath)
                || !FilterList.isNone(v.backdropFilter) || BlendMode.of(v.mixBlendMode) != BlendMode.NORMAL
                || SceneLayerProps.styleHasMask(l.style);
    }

    /**
     * 根の重ねの文脈で混ぜる要素が全部、保つ層か（混ぜる印 {@code propagatesBlend} を持つ並びだけを下りる。費用は混ぜる要素までの道の長さ）。
     * 混ぜる要素は自分が重ねの文脈なので、その下へは下りない。
     */
    private static boolean rootBlendsAreKept(SceneChildren c, IdentityHashMap<SceneLayer, Candidate> kept) {
        if (!c.propagatesBlend) return true;
        for (SceneChunk k : c.chunks) {
            if (!k.propagatesBlend) continue;
            for (SceneLayer x : k.layers) {
                if (!x.propagatesBlend()) continue;
                if (blendOf(x) != BlendMode.NORMAL) {
                    if (!kept.containsKey(x)) return false;
                } else if (!rootBlendsAreKept(x.children, kept)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static BlendMode blendOf(SceneLayer l) {
        if (l.effects != null) return l.effects.blendMode();
        return l.style != null ? BlendMode.of(l.style.typed().visual.mixBlendMode) : BlendMode.NORMAL;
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
    /**
     * {@code i} 番目の保つ層の画素にする範囲 {@code {minX, minY, maxX, maxY}}（層からの CSS px。自分の変形の前。M3g-11）。変形は重ねるときに
     * 掛けるので、変形だけを変えたスタイルの変化（{@code will-change} の層）でも画素の大きさが変わらない。読み手は書き換えない。
     */
    public float[] bounds(int i) {
        return bounds[i];
    }

    public SceneLayer layer(int i) {
        return layers[i];
    }

    /** 曲線を持たない保つ層の錨への根からの道（走査は描く範囲の外でも飛ばさない。曲線の節の層の道は変形の木が持つ。M9-2K）。 */
    public LayerPaths paths() { return paths; }

    /**
     * {@code i} 番目の保つ層の祖先がグループの効果（不透明度・フィルター・混合・マスク・{@code clip-path}・混ぜる子孫を囲う文脈）を持つか（M3g-8。
     * Chrome の render surface）: 持てば、描画器は層の画素を段の区切りにせず、祖先のグループの層へ描く順の所で写す（祖先の効果はグループを閉じる
     * ときに層の画素の束にかかる）。持たなければ根の段の上へ重ねる。
     */
    public boolean nested(int i) {
        return pastesAll || nested[i];
    }

    /** 層 {@code i} の祖先がグループの効果を持つか（{@link #nested} と違い {@link #pasted} でも変わらない。祖先の不透明度をグループの層が掛ける）。 */
    public boolean inGroup(int i) {
        return nested[i];
    }

    /**
     * {@code i} 番目の保つ層がスクロールの中身の層か（M9-2F。{@link #layer} はコンテナ。層の錨はコンテナの中身の節で、画素は中身の座標の窓。
     * {@link ScrollLayering}）。
     */
    public boolean isScroll(int i) {
        return scroll[i];
    }

    /** {@code i} 番目の保つ層を画素にする拡大率（祖先の倍率と画素の比は描画器が掛ける）。 */
    public float scale(int i) {
        return scales[i];
    }

    /** 節の鍵 {@code key}（{@link MotionFrame#keyOf}）の層が保つ層なら位置、そうでなければ -1（鍵の昇順の二分探索）。 */
    public int indexOfKey(int key) {
        int i = Arrays.binarySearch(keys, key);
        return i >= 0 ? i : -1;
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
