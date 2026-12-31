package io.github.bulixengine.core.l2_document.css.animation;

import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.css.keyword_types.EasingFunction;
import io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes;
import io.github.bulixengine.core.l2_document.css.at_rule_types.MotionList;
import io.github.bulixengine.core.l2_document.css.computed_style.VisualStyle;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.TransitionTiming;
import java.util.List;

/**
 * {@code animation} の時間まわりの指定（名前・長さ・遅延・回数・方向・fill・イージング）と、
 * 経過時間から {@code @keyframes} の進行度への変換。スタイルの型付きの値（{@link MotionList}）から {@link #of} で組む。
 *
 * @param name   適用する {@code @keyframes} の名前
 * @param easing 緩急（スタイルの側が 1 度だけ読んだ型付きの値。BX-329 ③）
 * @param paused {@code animation-play-state: paused}（止めている間は経過が進まない。止めた時刻と再開の時刻は時計を持つ側が覚える）
 */
public record AnimationTiming(String name, int durationMs, int delayMs, float iterationCount,
                              AnimationSpec.Direction direction, AnimationSpec.FillMode fillMode, EasingFunction easing, boolean paused) {

    /** 動いている（{@code animation-play-state: running}）組。 */
    public AnimationTiming(String name, int durationMs, int delayMs, float iterationCount,
                           AnimationSpec.Direction direction, AnimationSpec.FillMode fillMode, EasingFunction easing) {
        this(name, durationMs, delayMs, iterationCount, direction, fillMode, easing, false);
    }

    /**
     * スタイルの {@code animation-*} から、動かす 1 つの組: {@code @keyframes} の在る名前（{@code known}）のうち最後のもの（後の組が前の組を
     * 上書きする。CSS Animations 1 §3）。名前が無い・{@code none}・どれも在らないなら null。
     * LIMITATION(制約): 1 つの要素が同時に動かすアニメーションは 1 つ
     */
    public static AnimationTiming of(VisualStyle v, java.util.function.Predicate<String> known) {
        MotionList names = v.animationName;
        for (int i = names == null ? -1 : names.size() - 1; i >= 0; i--) {
            String name = MotionList.name(names, i);
            if (name == null || !known.test(name)) continue;
            int duration = MotionList.milliseconds(v.animationDuration, i);
            float count = MotionList.count(v.animationIterationCount, i);
            if (duration == 0 && Float.isInfinite(count)) count = 1f; // 長さ 0 の回は、無限に重ねても 0 秒で終わる（Web Animations 1 §4.6.2）
            return new AnimationTiming(name, Math.max(1, duration), MotionList.milliseconds(v.animationDelay, i), count, MotionList.direction(v.animationDirection, i),
                    MotionList.fill(v.animationFillMode, i), MotionList.easing(v.animationTimingFunction, i),
                    MotionList.paused(v.animationPlayState, i));
        }
        return null;
    }

    /**
     * 動かす規則: スタイル {@code v} の名前に付いた、要素の値で解いた写し（{@code NamedRules}）。付いていなければ文書の規則
     * {@code document} がそのまま算出値。
     */
    public Keyframes rule(VisualStyle v, java.util.Map<String, Keyframes> document) {
        Keyframes computed = MotionList.rule(v.animationName, name);
        return computed != null ? computed : document.get(name);
    }

    /** {@code transition-property} に書かれたショートハンド {@code shorthand} が、ロングハンド {@code property} を含むか（再帰）。 */
    private static boolean covers(String shorthand, String property) {
        io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry.Property declared = io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry.get(shorthand);
        if (declared == null || !declared.isShorthand()) return false;
        for (String longhand : declared.longhands()) {
            if (longhand.equals(property) || covers(longhand, property)) return true;
        }
        return false;
    }

    /** {@code property} に効く組。同じプロパティを指す組が複数あれば最後のものが勝つ（CSS Transitions §2）。 */
    public static TransitionTiming transitionFor(List<TransitionTiming> transitions, String property) {
        for (int i = transitions.size() - 1; i >= 0; i--) {
            TransitionTiming t = transitions.get(i);
            if (t.property().equals(property) || t.property().equals("all") || covers(t.property(), property)) return t;
        }
        return null;
    }

    /**
     * 経過時間（開始から）に対する {@code @keyframes} の進行度（0〜100）。
     * 遅延中で backwards が無い、または終了後で forwards が無いときは、適用外として {@code Float#NaN}。
     */
    public float progressPct(double elapsedMs) {
        return progressPct(durationMs, delayMs, iterationCount, direction, fillMode, elapsedMs);
    }

    public static float progressPct(int durationMs, int delayMs, float iterationCount, AnimationSpec.Direction direction,
                                    AnimationSpec.FillMode fillMode, double elapsedMs) {
        double activeElapsed = elapsedMs - delayMs;
        int dur = Math.max(1, durationMs);

        if (activeElapsed < 0) {
            if (fillMode == AnimationSpec.FillMode.BACKWARDS || fillMode == AnimationSpec.FillMode.BOTH) {
                boolean reverseFirst = direction == AnimationSpec.Direction.REVERSE
                        || direction == AnimationSpec.Direction.ALTERNATE_REVERSE;
                return reverseFirst ? 100f : 0f;
            }
            return Float.NaN;
        }

        boolean infinite = Float.isInfinite(iterationCount);
        double totalActive = infinite ? Double.POSITIVE_INFINITY : (double) dur * iterationCount;
        if (!infinite && activeElapsed >= totalActive) {
            if (fillMode == AnimationSpec.FillMode.FORWARDS || fillMode == AnimationSpec.FillMode.BOTH) {
                long finalIterIndex;
                float finalProgress;
                if (Math.floor(iterationCount) == iterationCount && iterationCount >= 1.0f) {
                    finalIterIndex = (long) iterationCount - 1L;
                    finalProgress = 1.0f;
                } else {
                    finalIterIndex = (long) Math.floor(iterationCount);
                    finalProgress = iterationCount - finalIterIndex;
                }
                boolean reverse = isIterationReversed(direction, finalIterIndex);
                return (reverse ? (1.0f - finalProgress) : finalProgress) * 100f;
            }
            return Float.NaN;
        }

        long iterIndex = (long) (activeElapsed / dur);
        float iterProgress = (float) (activeElapsed % dur) / dur;
        boolean reverse = isIterationReversed(direction, iterIndex);
        return (reverse ? (1.0f - iterProgress) : iterProgress) * 100f;
    }

    /** アニメーションが（遅延を含めて）まだ動くか。 */
    public boolean activeAt(double elapsedMs) {
        if (Float.isInfinite(iterationCount)) return true;
        return elapsedMs < delayMs + (double) durationMs * iterationCount;
    }

    private static boolean isIterationReversed(AnimationSpec.Direction dir, long iterIndex) {
        return switch (dir) {
            case NORMAL -> false;
            case REVERSE -> true;
            case ALTERNATE -> (iterIndex % 2L) == 1L;
            case ALTERNATE_REVERSE -> (iterIndex % 2L) == 0L;
        };
    }
}
