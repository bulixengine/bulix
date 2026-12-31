package io.github.bulixengine.core.l2_document.css.animation;

import io.github.bulixengine.core.l2_document.css.animation.MotionTable.KeyframeRun;
import io.github.bulixengine.core.l2_document.css.animation.MotionTable.Stop;

import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.at_rule_types.KeyframeBlock;
import io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssProperty;
import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 論理の側が動かす（再スタイルで値を重ねる）{@code @keyframes} の次の値を、目標のスタイルから決める純な関数（BX-370 で書き手
 * {@link StyleAnimator} から分けた。描画の側のチャネルの {@link ChannelCurves} と対）。
 */
final class KeyframeRuns {
    private KeyframeRuns() { }

    /**
     * 走っている {@code current}（無ければ null）を、目標のスタイル {@code target} に合わせた値（変わらなければ {@code current} そのもの、アニメーションが
     * 無い・論理の側が動かす段が無いなら null）。
     *
     * <p>同じ名前の間は続ける: 長さなどの指定と {@code @keyframes} の中身の変化は反映し、開始時刻は変えない（CSS Animations 1 §3）。論理の側が動かす段の
     * 無かったアニメーションに段ができたら、描画の側の曲線 {@code curve}（段の有無によらず名前と時刻を持つ。無ければ null）の時刻で続ける。
     * 何が壊れていたか（BX-370）: 以前は規則の実体で比べ、シートを読み直すと中身が同じでも初めへ戻った。</p>
     */
    static KeyframeRun next(KeyframeRun current, MotionCurve curve, ComputedStyle target, Map<String, Keyframes> keyframes, double now) {
        AnimationTiming timing = AnimationTiming.of(target.typed().visual, keyframes::containsKey);
        if (timing == null) return null;
        Keyframes source = timing.rule(target.typed().visual, keyframes); // 要素の値で解いた規則（描画の側と同じ 1 か所）
        double start = now, pausedAt = MotionCurve.RUNNING;
        if (current != null && current.timing().name().equals(timing.name())) {
            start = current.startMs();
            pausedAt = current.pausedAt();
        } else {
            current = null;
            if (curve != null && curve.animation() != null && curve.animation().name().equals(timing.name())) {
                start = curve.animStartTime();
                pausedAt = curve.animPausedAt();
            }
        }
        // 止めたら止めた時刻を覚え、動かしたら止めていた分だけ開始を後ろへずらす（CSS Animations 1 §3.10）
        if (timing.paused() && pausedAt == MotionCurve.RUNNING) pausedAt = now;
        else if (!timing.paused() && pausedAt != MotionCurve.RUNNING) {
            start += now - pausedAt;
            pausedAt = MotionCurve.RUNNING;
        }
        // 要素の値で解いた写しは算出のたびに作るので、中身で比べる（文書の規則は同じ実体）
        boolean sameSteps = current != null && current.source().equals(source);
        if (sameSteps && timing.equals(current.timing()) && start == current.startMs() && pausedAt == current.pausedAt()) return current;
        if (sameSteps) source = current.source();
        Map<String, List<Stop>> stops = sameSteps ? current.stops() : stopsOf(source);
        return stops.isEmpty() ? null : KeyframeRun.of(timing, start, pausedAt, stops, source);
    }

    /** {@code @keyframes} の段を、論理の側が動かすプロパティごとの割合の昇順の段にする（値は 1 度だけ型付きに読む）。 */
    private static Map<String, List<Stop>> stopsOf(Keyframes source) {
        Map<String, List<Stop>> stops = new LinkedHashMap<>();
        for (KeyframeBlock block : source.blocks()) {
            for (Map.Entry<String, String> declaration : block.declarations().entrySet()) {
                // ショートハンド（border-radius・margin・outline・inset など）はロングハンドへ展開して、1 つずつ補間する
                Map<String, String> longhands = new LinkedHashMap<>();
                expandInto(declaration.getKey(), declaration.getValue().trim(), longhands, 0);
                for (Map.Entry<String, String> longhand : longhands.entrySet()) {
                    String property = longhand.getKey();
                    // 文字色の段は currentcolor を解くためだけに持つ（値は出さない。BX-329 ④）
                    if (!StyleAnimator.isGenericAnimatable(property) && !DISCRETE_KEYFRAME_PROPERTIES.contains(property) && !property.equals(CssProperty.COLOR)) continue;
                    String text = longhand.getValue().trim();
                    stops.computeIfAbsent(property, k -> new ArrayList<>()).add(new Stop(block.percent(), text, MotionValue.of(property, text), block.easing()));
                }
            }
        }
        if (stops.isEmpty()) return Map.of(); // 描画の側のチャネルだけのキーフレーム（論理の側は持たない）
        for (Map.Entry<String, List<Stop>> e : stops.entrySet()) {
            List<Stop> sorted = e.getValue();
            sorted.sort(Comparator.comparingDouble(Stop::pct));
            // 同じ進行度の段は後の宣言が勝つ（描画の側の曲線と同じ）
            List<Stop> last = new ArrayList<>(sorted.size());
            for (Stop s : sorted) {
                if (!last.isEmpty() && last.getLast().pct() == s.pct()) last.removeLast();
                last.add(s);
            }
            e.setValue(List.copyOf(last));
        }
        return java.util.Collections.unmodifiableMap(stops);
    }

    /**
     * 補間はできないが、{@code @keyframes} に書かれたら 50% で切り替わる（離散的に動く）プロパティ。
     * {@code outline: 0 solid} → {@code outline: 6px solid} のように、ショートハンドが運ぶスタイルのキーワードも要る。
     */
    private static final Set<String> DISCRETE_KEYFRAME_PROPERTIES = Set.of(
            "outline-style", "border-top-style", "border-right-style", "border-bottom-style", "border-left-style", "visibility");

    /** ショートハンドを、ロングハンドまで再帰的に展開して {@code out} に入れる。ロングハンド・未知のプロパティはそのまま。 */
    static void expandInto(String property, String value, Map<String, String> out, int depth) {
        PropertyRegistry.Property declared = PropertyRegistry.get(property);
        if (declared == null || !declared.isShorthand() || declared.expander() == null || depth > 4) {
            out.put(property, value);
            return;
        }
        expandInto(declared, ParsedValue.parse(value), out, depth); // 字句を 1 回だけ読み、入れ子は読んだ値で分ける
    }

    private static void expandInto(PropertyRegistry.Property declared, ParsedValue value, Map<String, String> out, int depth) {
        for (Map.Entry<String, ParsedValue> part : declared.expander().apply(value).entrySet()) {
            if (part.getValue() == null) continue;
            PropertyRegistry.Property inner = PropertyRegistry.get(part.getKey());
            if (inner == null || !inner.isShorthand() || inner.expander() == null || depth + 1 > 4) out.put(part.getKey(), part.getValue().text());
            else expandInto(inner, part.getValue(), out, depth + 1);
        }
    }
}
