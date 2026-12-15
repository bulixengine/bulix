package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.box.StackingMotion;
import com.nishiyu.enderframelib.core.css.AnimationParser;
import com.nishiyu.enderframelib.core.css.AnimationTiming;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.PropertyRegistry;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.StyleMotionLog;
import com.nishiyu.enderframelib.core.css.TransformList;
import com.nishiyu.enderframelib.core.css.VisualStyle;
import com.nishiyu.enderframelib.core.css.model.KeyframeBlock;
import com.nishiyu.enderframelib.core.css.model.Keyframes;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.paint.model.Transforms;
import com.nishiyu.enderframelib.core.paint.scene.MotionCurve;
import com.nishiyu.enderframelib.core.paint.scene.MotionFrame;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

import java.util.Arrays;
import java.util.Map;
import java.util.Objects;

/**
 * 描画の側で補間するプロパティ（不透明度・変形・文字色・背景色）の遷移とキーフレームを始める<b>論理の側</b>のただ 1 つの表（M3d-6。計画書 §3.5a）。
 *
 * <p><b>始まりはスタイルの変化</b>（CSS Transitions 1 の「スタイルの変化の時点」）: スタイルの解決の段が、そのフレームに解き直した節の新旧の
 * {@code Style} を記録（{@link StyleMotionLog}）に残し、ここがそれを引き取って節ごとの不変の曲線（{@link MotionCurve}。算出値）を作る。費用は
 * 解き直した節のうち補間を宣言したものの数に比例し、シーンの大きさ・見えているかによらない。以前は描くときに項目ごとの 10 欄を前の目標と比べ、
 * 前後のシーンの層を位置で対にして始まりを推した（描画の側の表と、論理の側の層の木のたどりの 2 か所）。</p>
 *
 * <p>結果は property tree の動いている値（{@link MotionFrame}）として渡し、走査器（錨と部品）・当たり判定・CSSOM がそれぞれの時刻で引く。
 * 描画の側は補間の表を持たない。1 つのビューに 1 つ。スレッドセーフではない（論理の側の 1 本のスレッドから呼ぶ）。</p>
 *
 * <p><b>走っている補間の重ねの文脈</b>（M3g-7）: {@code transform}・{@code opacity} を動かす補間が current か in effect の節の集合
 * （{@link #stackingAt}。{@link StackingMotion}）も答える。ビューはシーンを組む前にこれを引き、変わった節を台帳で箱の木へ届ける。</p>
 */
public final class StyleMotion {
    /**
     * 1 つの節（か疑似要素）の今の曲線。節は文書から外れたかを見るために持つ。{@code keyframesStack} はキーフレームが変形か不透明度を宣言して
     * いるか（{@link MotionCurve#stacksAt}）。
     */
    private record Entry(HtmlNode node, MotionCurve curve, boolean keyframesStack) { }

    private static final float PROBE = 100f;

    private final Int2ObjectOpenHashMap<Entry> entries = new Int2ObjectOpenHashMap<>();
    private boolean dirty;
    private MotionFrame frame = MotionFrame.NONE;
    /** 今の値の曲線のうち、いちばん早く止まる時刻（過ぎたら作り直す）。 */
    private long nextEnd = Long.MAX_VALUE;
    /** 走っている補間の重ねの文脈が変わりうる次の時刻（{@link #stackingAt}）。 */
    private long nextStackingChange = Long.MIN_VALUE;
    /** 外れた節を片付け終えたシーンの根（シーンが別の実体になったら見直す）。 */
    private Object sweptRoot;
    private int[] keyScratch = new int[8];
    private MotionCurve[] curveScratch = new MotionCurve[8];
    /** 直近の走っている補間の重ねの文脈と、それを求めた後に曲線が替わったか・答えが変わりうる次の時刻（{@link #stackingAt}）。 */
    private StackingMotion stacking = StackingMotion.NONE;
    private boolean stackingDirty;
    private long stackingNext = Long.MIN_VALUE;
    private HtmlNode[] nodeScratch = new HtmlNode[8];
    /**
     * 節がまだ文書にあるか（持ち主の論理の側が答える。M9-3D・決定 DN: 描画のパッケージの型は節の中身を読まない。外れた節の曲線を捨てる）。
     */
    private final java.util.function.Predicate<HtmlNode> connected;

    /** {@code connected} は節がまだ文書にあるかを答える（{@link #connected}。論理の側の持ち主が渡す）。 */
    public StyleMotion(java.util.function.Predicate<HtmlNode> connected) {
        this.connected = Objects.requireNonNull(connected, "connected");
    }

    /**
     * 記録 {@code log} のスタイルの変化を引き取り、曲線を始める・替える・止める（引き取った後は記録を空にする）。{@code keyframes} は文書の
     * {@code @keyframes}、{@code rootW}・{@code rootH} はビューポート（変形の {@code vw}・{@code vh}）。補間は引き取った時刻 {@code timeMs}
     * （変化のあとの最初のフレームの時刻）に始まる。
     */
    public void take(StyleMotionLog log, Map<String, Keyframes> keyframes, int rootW, int rootH, long timeMs) {
        if (log.size() == 0) return;
        read(log, keyframes, rootW, rootH, timeMs);
        log.clear();
    }

    /**
     * {@link #take} の、記録を空にせず、読む版（1 回だけのフレームが、
     * 描く時刻に補間を始める）。
     */
    public void read(StyleMotionLog log, Map<String, Keyframes> keyframes, int rootW, int rootH, long timeMs) {
        read(log, 0, keyframes, rootW, rootH, timeMs);
    }

    /** {@link #read} の、記録の位置 {@code from} から後ろだけを読む版（借りた対話の状態の記録のうち、1 回だけのフレームの分）。 */
    public void read(StyleMotionLog log, int from, Map<String, Keyframes> keyframes, int rootW, int rootH, long timeMs) {
        Map<String, Keyframes> kf = keyframes != null ? keyframes : Map.of();
        for (int i = from, n = log.size(); i < n; i++) {
            HtmlNode node = log.nodeAt(i);
            int key = MotionFrame.keyOf(log.handleAt(i), log.pseudoAt(i)); // 記録したときの番号（M9-3D）
            if (key == 0) continue;
            apply(key, node, log.beforeAt(i), log.afterAt(i), timeMs, kf, rootW, rootH);
        }
    }

    /**
     * 記録 {@code log} の補間を同じ時刻に始めたときの、走っている補間の重ねの文脈（記録は読むだけ。M3g-7）。補間がまだ 1 本も無い表が、
     * 補間を始める前の組み立てで箱に写す集合（始まった時刻の集合は時刻に依らない）。記録が空なら空。
     */
    public static StackingMotion startingStacking(StyleMotionLog log, Map<String, Keyframes> keyframes, int rootW, int rootH) {
        if (log.size() == 0) return StackingMotion.NONE;
        StyleMotion m = new StyleMotion(n -> true); // 今記録した節だけを読む（文書の外の節は番号が 0 で鍵を持たない）
        m.read(log, keyframes, rootW, rootH, 0L);
        return m.stackingAt(0L);
    }

    private void apply(int key, HtmlNode node, Style before, Style after, long now, Map<String, Keyframes> keyframes, int rootW, int rootH) {
        Entry e = entries.get(key);
        MotionCurve cur = e != null ? e.curve : null;
        if (after == null) { // 箱を作らなくなった: 次に現れたら初めてとして始める
            if (e != null) {
                entries.remove(key);
                dirty = stackingDirty = true;
            }
            return;
        }
        VisualStyle v = after.visual;
        AnimationTiming timing = v.animation != null || v.animationName != null
                ? AnimationParser.parse(new ComputedStyle(after), keyframes::containsKey) : null;
        Object source = timing != null ? keyframes.get(timing.name()) : null;
        if (source == null) timing = null;
        boolean sameAnim = cur != null ? sameAnimation(cur, timing, source) : timing == null;
        if (sameAnim && before != null && sameChannels(before, after)) return; // 補間する値は変わっていない
        boolean continues = cur != null && timing != null && cur.animationSource() == source && cur.animation() != null
                && cur.animation().name().equals(timing.name());
        long animStart = continues ? cur.animStartTime() : now;
        // animation-play-state: 止めたら止めた時刻を覚え、動かしたら止めていた分だけ開始を後ろへずらす（CSS Animations 1 §3.10）
        long pausedAt = continues ? cur.animPausedAt() : MotionCurve.RUNNING;
        if (timing != null && timing.paused() && pausedAt == MotionCurve.RUNNING) pausedAt = now;
        else if (timing != null && !timing.paused() && pausedAt != MotionCurve.RUNNING) {
            animStart += now - pausedAt;
            pausedAt = MotionCurve.RUNNING;
        }
        MotionCurve.Values target = valuesOf(after, rootW, rootH);
        MotionCurve.Values current = cur != null ? cur.valuesAt(now) : before != null ? valuesOf(before, rootW, rootH) : null;
        BoxAnimation.TransitionSpec ts = v.transition != null || v.transitionDuration != null || v.transitionProperty != null
                || v.transitionDelay != null || v.transitionTimingFunction != null
                ? BoxAnimation.parseTransitionSpec(new ComputedStyle(after)) : BoxAnimation.NONE_TRANSITION;
        MotionCurve next = MotionCurve.of(current, target, now, ts.durationMs(), Math.max(0, ts.delayMs()),
                MotionCurve.transitionMask(ts.property()), ts.easing(), timing, source, animStart, pausedAt);
        if (next == null) {
            if (e == null) return;
            entries.remove(key);
        } else {
            entries.put(key, new Entry(node, next, next.animation() != null && declaresStacking(next.animationSource())));
        }
        dirty = stackingDirty = true;
    }

    /** キーフレーム {@code source}（{@code @keyframes} の実体）が変形か不透明度を宣言しているか（走っている間は重ねの文脈。M3g-7）。 */
    private static boolean declaresStacking(Object source) {
        if (!(source instanceof Keyframes kf)) return false;
        for (KeyframeBlock block : kf.blocks()) {
            for (String p : block.declarations().keySet()) {
                if ((PropertyRegistry.motionChannel(p) & (AnimationSpec.CH_OPACITY | AnimationSpec.CH_TRANSFORM)) != 0) return true;
            }
        }
        return false;
    }

    /**
     * 時刻 {@code now} の走っている補間の重ねの文脈（M3g-7。{@link StackingMotion}）: {@code transform}・{@code opacity} を動かす補間が current
     * か in effect の節（{@link MotionCurve#stacksAt}）。曲線が替わらず答えの変わりうる時刻の前なら前の値をそのまま返し、作り直しても同じ集合なら
     * 前の実体を返す（費用は曲線の数に比例し、変わったときだけ）。
     */
    public StackingMotion stackingAt(long now) {
        if (!stackingDirty && now >= stackingNext && now < nextStackingChange) return stacking;
        int n = 0;
        long next = Long.MAX_VALUE;
        if (keyScratch.length < entries.size()) keyScratch = new int[Math.max(entries.size(), keyScratch.length * 2)];
        if (nodeScratch.length < keyScratch.length) nodeScratch = new HtmlNode[keyScratch.length];
        for (var it = Int2ObjectMaps.fastIterator(entries); it.hasNext(); ) {
            var en = it.next();
            Entry e = en.getValue();
            long c = e.curve.stackingChangeAfter(now);
            if (c < next) next = c;
            if (connected.test(e.node) && e.curve.stacksAt(now, e.keyframesStack)) keyScratch[n++] = en.getIntKey();
        }
        // 鍵の昇順に並べ、節を鍵から引き直す（並べ替えで組がずれないように）
        Arrays.sort(keyScratch, 0, n);
        for (int i = 0; i < n; i++) nodeScratch[i] = entries.get(keyScratch[i]).node;
        stacking = StackingMotion.of(keyScratch, nodeScratch, n, stacking);
        Arrays.fill(nodeScratch, 0, n, null);
        stackingDirty = false;
        stackingNext = now;
        nextStackingChange = next;
        return stacking;
    }

    private static boolean sameAnimation(MotionCurve cur, AnimationTiming timing, Object source) {
        AnimationTiming a = cur.animation();
        if (a == null || timing == null) return a == null && timing == null;
        return cur.animationSource() == source && a.equals(timing);
    }

    /** 補間するプロパティの算出値が同じか（変形は算出値の書き方で比べる）。 */
    private static boolean sameChannels(Style a, Style b) {
        VisualStyle x = a.visual, y = b.visual;
        return a.inheritedPaint.color == b.inheritedPaint.color
                && (x == y || (Float.compare(x.opacity, y.opacity) == 0 && a.backgroundColor() == b.backgroundColor()
                && Objects.equals(x.transform, y.transform) && Objects.equals(x.translate, y.translate)
                && Objects.equals(x.rotate, y.rotate) && Objects.equals(x.scale, y.scale)))
                && (a.inherited == b.inherited || !hasTransform(y)
                || (Float.compare(a.inherited.fontSize, b.inherited.fontSize) == 0
                && Float.compare(a.inherited.rootFontSizePx, b.inherited.rootFontSizePx) == 0));
    }

    private static boolean hasTransform(VisualStyle v) {
        return !(TransformList.isNone(v.translate) && TransformList.isNone(v.rotate) && TransformList.isNone(v.scale)
                && TransformList.isNone(v.transform));
    }

    private static final float[] ZERO3 = {0f, 0f, 0f};

    /** スタイル {@code s} の補間する算出値。平行移動は箱の幅と高さの 1 次式（箱の大きさ 3 通りで解いて係数を求める）。 */
    static MotionCurve.Values valuesOf(Style s, int rootW, int rootH) {
        VisualStyle v = s.visual;
        float opacity = Style.num(v.opacity, 1f);
        int color = s.inheritedPaint.color, bg = s.backgroundColor();
        if (!hasTransform(v)) return new MotionCurve.Values(opacity, ZERO3, ZERO3, 1f, 1f, 0f, 0f, color, bg);
        float[] o = trs(v, s, 0f, 0f, rootW, rootH), w = trs(v, s, PROBE, 0f, rootW, rootH), h = trs(v, s, 0f, PROBE, rootW, rootH);
        return new MotionCurve.Values(opacity, new float[]{o[0], (w[0] - o[0]) / PROBE, (h[0] - o[0]) / PROBE},
                new float[]{o[1], (w[1] - o[1]) / PROBE, (h[1] - o[1]) / PROBE}, o[2], o[3], o[4], o.length > 5 ? o[5] : 0f, color, bg);
    }

    private static float[] trs(VisualStyle v, Style s, float boxW, float boxH, int rootW, int rootH) {
        Transforms.Context ctx = new Transforms.Context(boxW, boxH, rootW, rootH, s.inherited.fontSize, s.inherited.rootFontSizePx);
        return Transforms.toTrs(Transforms.compose(v.translate, v.rotate, v.scale, v.transform, ctx));
    }

    /**
     * シーンの根 {@code sceneRoot}（外れた節を片付けるきっかけ。無ければ null）の時刻 {@code now} の動いている値。曲線が替わった・止まった・シーンが
     * 別の実体になったときだけ作り直し、中身が同じなら前の値をそのまま返す。
     */
    public MotionFrame advance(Object sceneRoot, long now) {
        if (dirty || now >= nextEnd || (sceneRoot != sweptRoot && !entries.isEmpty())) rebuild(now);
        sweptRoot = sceneRoot;
        return frame;
    }

    /** 直近の動いている値。 */
    public MotionFrame frame() {
        return frame;
    }

    /** 時刻 {@code now} に動いている曲線があるか（ホストが次のフレームを描くかを決める）。 */
    public boolean activeAt(long now) {
        if (entries.isEmpty()) return false;
        for (Entry e : entries.values()) if (e.curve.activeAt(now)) return true;
        return false;
    }

    /** 曲線の数（診断・テスト用。終わってもキーフレームの宣言が残る節を含む）。 */
    public int size() {
        return entries.size();
    }

    /** 全部捨てる（文書を捨てたとき）。 */
    public void clear() {
        entries.clear();
        frame = MotionFrame.NONE;
        dirty = false;
        stacking = StackingMotion.NONE;
        stackingDirty = false;
        stackingNext = nextStackingChange = Long.MIN_VALUE;
        nextEnd = Long.MAX_VALUE;
        sweptRoot = null;
    }

    /** 文書から外れた節と、終わって何も持たない曲線を捨て、動いている・止まった値を持つ曲線から今の値を作り直す。 */
    private void rebuild(long now) {
        int n = 0;
        if (keyScratch.length < entries.size()) keyScratch = new int[Math.max(entries.size(), keyScratch.length * 2)];
        for (var it = Int2ObjectMaps.fastIterator(entries); it.hasNext(); ) {
            var en = it.next();
            MotionCurve c = en.getValue().curve;
            boolean active = c.activeAt(now);
            if (!connected.test(en.getValue().node) || (!active && c.animation() == null)) {
                it.remove();
                stackingDirty = true;
                continue;
            }
            if (active || c.holdsAfterEnd()) keyScratch[n++] = en.getIntKey();
        }
        Arrays.sort(keyScratch, 0, n);
        if (curveScratch.length < n) curveScratch = new MotionCurve[keyScratch.length];
        boolean same = n == frame.size();
        for (int i = 0; i < n; i++) {
            curveScratch[i] = entries.get(keyScratch[i]).curve;
            same = same && frame.curve(keyScratch[i]) == curveScratch[i];
        }
        if (!same) frame = MotionFrame.of(keyScratch, curveScratch, n);
        Arrays.fill(curveScratch, 0, n, null);
        dirty = false;
        nextEnd = Long.MAX_VALUE;
        for (Entry e : entries.values()) { // 表にあって今の値に無い曲線（遅延の前は無い）も含めて、次に止まる時刻
            long u = e.curve.until();
            if (u > now && u < nextEnd) nextEnd = u;
        }
    }
}
