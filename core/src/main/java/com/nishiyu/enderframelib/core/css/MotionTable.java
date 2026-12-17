package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.model.EasingFunction;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 論理の側の補間（描画の側のチャネルを持たないプロパティの遷移とキーフレーム）の、ビューごとの<b>不変の表</b>（M9-4 ③ の 1）。
 *
 * <p>要素と疑似要素（{@link StyleMotionLog#ELEMENT}・{@code BEFORE}・{@code AFTER}）ごとに、遷移（プロパティ・両端の型付きの値
 * {@link MotionValue}・開始時刻・長さ・遅れ・時間関数）と走っているキーフレーム（時間の指定・開始と止めた時刻・プロパティごとの型付きの段）を
 * 持つ。書き手は {@link StyleAnimator} の 1 つだけで（論理のスレッド）、フレームの変更をまとめて新しい表にして公開する
 * （{@link StyleAnimator#commit}）。公開した表は後の変更で変わらないので、どのスレッドから読んでもよい（節は同一性の札としてだけ使い、
 * 節の中身は論理のスレッドの外で読まない）。以前は {@code StyleAnimator} が節ごとの可変の状態を {@code synchronized} の下で書き換えた。</p>
 *
 * <p>読み手は時刻を渡して値を引く（{@link #sample}）。表を作り直すのは補間を始める・替える・終える・止めるときと、論理の側が節を解き直して
 * 目標のスタイルが替わったときだけで、費用は動いている節の数に比例する（決定 Y）。</p>
 */
public final class MotionTable {
    /** 何も動いていない表。 */
    public static final MotionTable EMPTY = new MotionTable(newTables(), false);

    /**
     * 遷移 1 本（CSS Transitions 1 §3）: 時刻 {@code startMs} に始め、{@code delayMs}（負なら途中から）待ってから {@code durationMs} かけて
     * {@code from} から {@code to} へ動く。
     */
    public record Transition(String property, MotionValue from, MotionValue to, long startMs, int durationMs, int delayMs, EasingFunction easing) {
        /** 時刻 {@code now} に終えているか。 */
        public boolean finishedAt(long now) {
            return now >= startMs + delayMs + durationMs;
        }

        /** 時刻 {@code now} の値の字句（始まる前は始点、終えた後は終点。補間できない組は進行度 0.5 で切り替える）。 */
        public String valueAt(long now) {
            if (now < startMs + delayMs) return from.text();
            if (finishedAt(now)) return to.text();
            float raw = (float) (now - startMs - delayMs) / durationMs;
            double eased = easing.apply(raw);
            String mixed = MotionValue.mix(property, from, to, eased);
            return mixed != null ? mixed : (eased < 0.5 ? from.text() : to.text());
        }
    }

    /**
     * キーフレームの 1 段の値（割合 {@code pct}）。{@code value} は段を読んだときに型付きにした値で、{@code currentcolor} を含む段は要素の色で
     * 解くので null（標本のときに字句 {@code text} を要素の色で読む）。
     */
    public record Stop(float pct, String text, MotionValue value) {}

    /**
     * 走っている {@code @keyframes}（CSS Animations 1）。{@code startMs} は止めていた間の分だけ後ろへずらした開始時刻、{@code pausedAt} は止めた
     * 時刻（動いていれば {@link Long#MIN_VALUE}）、{@code stops} はプロパティごとの割合の昇順の段。{@code generic} は文字色のほかに論理の側が
     * 動かすプロパティがあるか（文字色の段だけなら {@code currentcolor} を解くためだけに持ち、時刻を進めても要素を解き直さない。M9-4 ④）。
     */
    public record KeyframeRun(AnimationTiming timing, long startMs, long pausedAt, Map<String, List<Stop>> stops, Keyframes source, boolean generic) {
        /** {@code stops}（写さない。呼び手は後で変えない）から作る。 */
        static KeyframeRun of(AnimationTiming timing, long startMs, long pausedAt, Map<String, List<Stop>> stops, Keyframes source) {
            return new KeyframeRun(timing, startMs, pausedAt, stops, source, stops.size() > (stops.containsKey(CssProperty.COLOR) ? 1 : 0));
        }

        /** {@code animation-play-state: paused} で止めているか。 */
        public boolean paused() {
            return pausedAt != Long.MIN_VALUE;
        }

        /** 時刻 {@code now} の経過（止めている間は止めた時刻の経過）。 */
        public long elapsed(long now) {
            return (paused() ? pausedAt : now) - startMs;
        }

        /** 時刻 {@code now} に値が時間とともに変わるか（止めている間は変わらない）。 */
        public boolean runningAt(long now) {
            return !paused() && timing.activeAt(now - startMs);
        }
    }

    /**
     * 1 つの節（か疑似要素）の補間。{@code target} は直近の再スタイルで算出した目標のスタイル（補間の値を重ねる前。次の遷移の「変化の前」の出所）。
     * {@code colorTransition} は文字色の遷移（文字色は描画の側のチャネルが動かすので値は出さず、{@code currentcolor} を解くための始点・終点・時間
     * だけ。M9-4 ④）、{@code colorSource} は {@code currentcolor} を使う値を動いている文字色で解いている要素なら、その色の持ち主の節。
     * {@code settledReported}・{@code colorSettledReported} は動き終えた・色が止まった後の 1 回の解き直しを求めたか、{@code connected} は
     * 記録したときに節が文書にあったか（文書から外れたら補間を捨てる）。
     */
    public record Element(ComputedStyle target, List<Transition> transitions, KeyframeRun animation, Transition colorTransition,
                          HtmlNode colorSource, boolean settledReported, boolean colorSettledReported, boolean connected) {

        /** 何も持たないか（遷移もキーフレームも文字色の記録も無い）。 */
        public boolean empty() {
            return transitions.isEmpty() && animation == null && colorTransition == null && colorSource == null;
        }

        /** 文字色の遷移・キーフレームを持つか。 */
        public boolean tracksColor() {
            return colorTransition != null || (animation != null && animation.stops.containsKey(CssProperty.COLOR));
        }

        /** プロパティ {@code property} の遷移（無ければ null）。 */
        public Transition transition(String property) {
            for (Transition t : transitions) if (t.property.equals(property)) return t;
            return null;
        }

        /** 時刻 {@code now} の文字色（キーフレームが遷移に勝つ）。動いていなければ null。 */
        Integer colorAt(long now) {
            KeyframeRun p = animation;
            if (p != null) {
                List<Stop> stops = p.stops.get(CssProperty.COLOR);
                float pct = stops == null ? Float.NaN : p.timing.progressPct(p.elapsed(now));
                if (!Float.isNaN(pct)) {
                    String v = valueAtPct(CssProperty.COLOR, stops, pct, p.timing.easing(), target);
                    if (v != null && ColorParser.isColor(v)) return ColorParser.parseColor(v);
                }
            }
            Transition t = colorTransition;
            if (t != null && !t.finishedAt(now)) {
                String v = t.valueAt(now);
                if (ColorParser.isColor(v)) return ColorParser.parseColor(v);
            }
            return null;
        }

        /** 時刻 {@code now} に文字色が時間とともに変わっているか（{@link #colorAt} が値を持っても、止めた・保っている間は偽）。 */
        boolean colorChanging(long now) {
            KeyframeRun p = animation;
            if (p != null && p.stops.containsKey(CssProperty.COLOR) && p.runningAt(now)) return true;
            return colorTransition != null && !colorTransition.finishedAt(now);
        }

        /**
         * 時刻 {@code now} に目標値へ重ねる値（プロパティ → 値の字句。何も出さなければ空）。キーフレームが値を出しているプロパティには遷移の値を
         * 重ねない（CSS Transitions 1 §3。描画の側の曲線と同じ順。M9-4 ②）。文字色は描画の側が動かすので出さない。
         */
        public Map<String, String> sample(long now) {
            if (transitions.isEmpty() && (animation == null || !animation.generic)) return Map.of();
            Map<String, String> out = new LinkedHashMap<>();
            KeyframeRun playing = animation;
            if (playing != null) {
                float pct = playing.timing.progressPct(playing.elapsed(now));
                if (!Float.isNaN(pct)) {
                    for (Map.Entry<String, List<Stop>> stops : playing.stops.entrySet()) {
                        if (stops.getKey().equals(CssProperty.COLOR)) continue; // 文字色は描画の側
                        String value = valueAtPct(stops.getKey(), stops.getValue(), pct, playing.timing.easing(), target);
                        if (value != null) out.put(stops.getKey(), value);
                    }
                }
            }
            for (Transition t : transitions) {
                if (t.finishedAt(now) || out.containsKey(t.property)) continue;
                out.put(t.property, t.valueAt(now));
            }
            return out;
        }
    }

    /** 動いている文字色（{@link #movingColor}）。{@code colorText} は {@code currentcolor} に代える字句、{@code source} は色の持ち主の節。 */
    public record MovingColor(int argb, String colorText, HtmlNode source) {}

    /** 表の 1 項（{@link #forEach}）を受ける。 */
    @FunctionalInterface
    public interface Visitor {
        void visit(HtmlNode node, int pseudo, Element motion);
    }

    /** 疑似要素の種類ごとの、節 → 補間（同一性で引く）。公開した後は変えない。 */
    private final Map<HtmlNode, Element>[] tables;
    private final boolean tracksColor;

    MotionTable(Map<HtmlNode, Element>[] tables, boolean tracksColor) {
        this.tables = tables;
        this.tracksColor = tracksColor;
    }

    /** 空の表の組（疑似要素の種類ごと。どれも JDK の共有の空の表 {@code Map.of()}。書き手は書く前に {@link #writable} で作る）。 */
    @SuppressWarnings("unchecked")
    static Map<HtmlNode, Element>[] newTables() {
        return new Map[] {Map.of(), Map.of(), Map.of()};
    }

    /** 書き手が新しい表を作るための組（中身のある種類だけを写す。空の種類は書くときに {@link #writable} で作る）。 */
    static Map<HtmlNode, Element>[] copyTables(MotionTable from) {
        Map<HtmlNode, Element>[] out = newTables();
        for (int k = 0; k < out.length; k++) if (!from.tables[k].isEmpty()) out[k] = new IdentityHashMap<>(from.tables[k]);
        return out;
    }

    /** 組 {@code tables} の種類 {@code k} を書ける表にして返す（共有の空の表なら新しく作る）。 */
    static Map<HtmlNode, Element> writable(Map<HtmlNode, Element>[] tables, int k) {
        if (!(tables[k] instanceof IdentityHashMap)) tables[k] = new IdentityHashMap<>(4);
        return tables[k];
    }

    /** 種類 {@code pseudo} の表（書き手が読む。変えない）。 */
    Map<HtmlNode, Element> table(int pseudo) {
        return tables[pseudo];
    }

    /** 節 {@code node} の疑似要素 {@code pseudo}（{@link StyleMotionLog} の種類）の補間（無ければ null）。 */
    public Element get(HtmlNode node, int pseudo) {
        return tables[pseudo].isEmpty() ? null : tables[pseudo].get(node);
    }

    /** 何も持たないか。 */
    public boolean isEmpty() {
        return tables[0].isEmpty() && tables[1].isEmpty() && tables[2].isEmpty();
    }

    /** 補間を持つ節と疑似要素の数。 */
    public int size() {
        return tables[0].size() + tables[1].size() + tables[2].size();
    }

    /** 文字色の遷移・キーフレームを持つ要素があるか。 */
    public boolean tracksColor() {
        return tracksColor;
    }

    /** 全ての項を種類の順に渡す。 */
    public void forEach(Visitor visitor) {
        for (int k = 0; k < tables.length; k++) for (Map.Entry<HtmlNode, Element> e : tables[k].entrySet()) visitor.visit(e.getKey(), k, e.getValue());
    }

    /**
     * 時刻とともに値が変わるもの（遷移が残っている・論理の側が動かすキーフレームが走っている・{@code currentcolor} を解いている文字色が
     * 変わっている）があるか（次のフレームを要求し続けるか）。
     */
    public boolean runningAt(long now) {
        for (Map<HtmlNode, Element> entries : tables) {
            if (entries.isEmpty()) continue; // 空の表は反復しない（共有の空の表の値の反復は包みを作る。静止フレームの確保 0）
            if (runningAt(entries, now)) return true;
        }
        return false;
    }

    private boolean runningAt(Map<HtmlNode, Element> entries, long now) {
        for (Element e : entries.values()) {
            if (!e.transitions.isEmpty()) return true;
            KeyframeRun playing = e.animation;
            if (playing != null && playing.generic && playing.runningAt(now)) return true;
            if (e.colorSource != null) {
                Element source = get(e.colorSource, StyleMotionLog.ELEMENT);
                if (source != null && source.colorChanging(now)) return true;
            }
        }
        return false;
    }

    /** 節 {@code node} の疑似要素 {@code pseudo} に時刻 {@code now} で重ねる値（{@link Element#sample}。何も動いていなければ空）。 */
    public Map<String, String> sample(HtmlNode node, int pseudo, long now) {
        Element e = get(node, pseudo);
        return e == null ? Map.of() : e.sample(now);
    }

    /**
     * 要素 {@code node} の子が変化の後のスタイル（after-change style）を継ぐ親のスタイル: {@code node} が継ぐプロパティを遷移で動かしていれば、
     * 遷移の値を重ねない {@code node} の目標のスタイル。そうでなければ null（キーフレームの値は after-change style に含むので、キーフレームが
     * 動かしている間も null。CSS Transitions 1 §3。M9-4 ④）。
     */
    public Style afterChangeParent(HtmlNode node) {
        if (node == null) return null;
        Element e = get(node, StyleMotionLog.ELEMENT);
        if (e == null || e.target == null || e.animation != null) return null;
        for (Transition t : e.transitions) {
            if (PropertyRegistry.isInherited(t.property)) return e.target.typed();
        }
        return null;
    }

    /**
     * 要素 {@code node}（算出値の文字色 {@code color}。補間を重ねない目標の色）の、時刻 {@code now} に動いている文字色（M9-4 ④）: 自分の文字色の
     * 遷移・キーフレームか、色を継いだ最も近い祖先のもの（目標の色が {@code color} と同じ祖先。描画の側の文字が継ぐ規則と同じ「同じ色なら継ぐ」）。
     * 動いていなければ null。
     */
    public MovingColor movingColor(HtmlNode node, int color, long now) {
        Map<HtmlNode, Element> entries = tables[StyleMotionLog.ELEMENT];
        if (entries.isEmpty()) return null;
        for (HtmlNode n = node; n != null; n = n.parent()) {
            Element e = entries.get(n);
            if (e == null || e.target == null) continue;
            if (e.target.typed().inheritedPaint.color != color) return null; // 色を継いでいない
            if (!e.tracksColor()) continue;
            Integer at = e.colorAt(now);
            return at == null ? null : new MovingColor(at, ColorParser.format(at), n);
        }
        return null;
    }

    /**
     * 割合 {@code pct} のキーフレームの値。0% / 100% の段が無ければ要素自身の（補間を重ねる前の）値がその端。キーフレームと要素の値の
     * {@code currentcolor} は要素の色で補間する（M7-6）。省いた影の色は要素の色（M9-4 ③）。
     */
    static String valueAtPct(String property, List<Stop> stops, float pct, EasingFunction easing, ComputedStyle target) {
        Stop previous = null;
        Stop next = null;
        for (Stop stop : stops) {
            if (stop.pct <= pct) previous = stop;
            if (stop.pct >= pct) {
                next = stop;
                break;
            }
        }
        String base = target != null ? valueOf(target, property) : PropertyRegistry.initialValue(property);
        String from = previous != null ? previous.text : base;
        String to = next != null ? next.text : base;
        MotionValue a = previous != null ? previous.value : null;
        MotionValue b = next != null ? next.value : null;
        if (target != null) { // 型付きにした段は currentcolor を含まない（含む段と要素の値だけを要素の色で読む）
            if (a == null) from = withCurrentColor(from, target);
            if (b == null) to = withCurrentColor(to, target);
        }
        if (from == null || to == null) return null;
        if (a == null) a = MotionValue.of(property, from);
        if (b == null) b = MotionValue.of(property, to);
        if (target != null && CompoundInterpolator.carriesColor(property) && !MotionValue.interpolable(property, a, b)) {
            String color = StyleProperties.currentColorText(target.typed());
            from = CompoundInterpolator.withColor(property, from, color);
            to = CompoundInterpolator.withColor(property, to, color);
            a = MotionValue.of(property, from);
            b = MotionValue.of(property, to);
        }
        float fromPct = previous != null ? previous.pct : 0f;
        float toPct = next != null ? next.pct : 100f;
        float span = toPct - fromPct;
        float raw = span > 0f ? Math.clamp((pct - fromPct) / span, 0f, 1f) : 0f;
        double eased = easing.apply(raw);
        String mixed = MotionValue.mix(property, a, b, eased);
        return mixed != null ? mixed : (eased < 0.5 ? from : to);
    }

    /** 算出スタイルの値。宣言が無ければ初期値。 */
    static String valueOf(ComputedStyle style, String property) {
        String value = style.get(property);
        return value != null ? value : PropertyRegistry.initialValue(property);
    }

    /** 値 {@code value} の素の {@code currentcolor} を要素 {@code style} の色で解いた字句（補間の端。{@code color} 自身は除く）。 */
    static String withCurrentColor(String value, ComputedStyle style) {
        if (value == null || !UnitText.containsIgnoreCase(value, "currentcolor")) return value;
        return UnitText.replaceCurrentColor(value, StyleProperties.currentColorText(style.typed()));
    }
}
