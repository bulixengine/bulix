package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.model.EasingFunction;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 算出スタイルの {@code animation} / {@code transition} の指定を読んで {@link AnimationTiming} にする。
 *
 * <p>以前はこの読み取りが {@code DisplayListBuilder} の中にあり、{@code opacity} / {@code transform} / 色の 4 チャネルを
 * 描画項目に載せる経路でしか使えなかった。ここへ出したので、{@link StyleAnimator} が他のプロパティのトランジションと
 * アニメーションにも同じ読み取りを使う。</p>
 */
public final class AnimationParser {

    private AnimationParser() {}

    private static final Set<String> EASING_KEYWORDS = Set.of(
            "ease", "linear", "ease-in", "ease-out", "ease-in-out", "step-start", "step-end");
    private static final Set<String> DIRECTIONS = Set.of("normal", "reverse", "alternate", "alternate-reverse");
    private static final Set<String> FILL_MODES = Set.of("forwards", "backwards", "both");
    private static final Set<String> PLAY_STATES = Set.of("running", "paused");

    /**
     * 算出スタイルの {@code animation} ショートハンドと各ロングハンドを読む。
     *
     * @param knownKeyframes {@code @keyframes} の名前として存在するか
     * @return 適用するアニメーション。名前が無い・{@code none}・該当する {@code @keyframes} が無いときは null
     */
    public static AnimationTiming parse(ComputedStyle style, Predicate<String> knownKeyframes) {
        VisualStyle r = style.typed().visual;
        String shorthand = r.animation;
        String name = "";
        int duration = 1000;
        int delay = 0;
        float iterations = 1.0f;
        String direction = "normal";
        String fill = "none";
        String easing = null;
        boolean paused = false;

        if (shorthand != null && !"none".equalsIgnoreCase(shorthand.trim())) {
            int times = 0;
            for (String word : words(shorthand)) {
                String lower = word.toLowerCase(Locale.ROOT);
                int ms = timeMs(lower);
                if (ms != NOT_A_TIME) {
                    if (times == 0) duration = ms;
                    else if (times == 1) delay = ms;
                    times++;
                } else if (lower.equals("infinite")) {
                    iterations = Float.POSITIVE_INFINITY;
                } else if (DIRECTIONS.contains(lower)) {
                    direction = lower;
                } else if (FILL_MODES.contains(lower)) {
                    fill = lower;
                } else if (PLAY_STATES.contains(lower)) {
                    paused = lower.equals("paused");
                } else if (isEasing(lower)) {
                    easing = lower;
                } else if (knownKeyframes.test(word)) {
                    name = word;
                } else {
                    try {
                        iterations = Float.parseFloat(lower);
                    } catch (NumberFormatException ignored) {
                        if (name.isEmpty()) name = word;
                    }
                }
            }
        }

        String nameProp = r.animationName;
        if (nameProp != null && !nameProp.isBlank()) name = nameProp.trim();
        if (name.isEmpty() || "none".equalsIgnoreCase(name) || !knownKeyframes.test(name)) return null;

        int ms = timeMs(r.animationDuration);
        if (ms != NOT_A_TIME) duration = ms;
        ms = timeMs(r.animationDelay);
        if (ms != NOT_A_TIME) delay = ms;

        String iterProp = r.animationIterationCount;
        if (iterProp != null && !iterProp.isBlank()) {
            String trimmed = iterProp.trim().toLowerCase(Locale.ROOT);
            if (trimmed.equals("infinite")) {
                iterations = Float.POSITIVE_INFINITY;
            } else {
                try {
                    iterations = Float.parseFloat(trimmed);
                } catch (NumberFormatException ignored) {
                    // 読めない値は無視（ショートハンドの値を残す）
                }
            }
        }
        String dirProp = r.animationDirection;
        if (dirProp != null && !dirProp.isBlank()) direction = dirProp.trim().toLowerCase(Locale.ROOT);
        String fillProp = r.animationFillMode;
        if (fillProp != null && !fillProp.isBlank()) fill = fillProp.trim().toLowerCase(Locale.ROOT);
        String timing = r.animationTimingFunction;
        if (timing != null && !timing.isBlank()) easing = timing.trim();
        String playProp = r.animationPlayState;
        if (playProp != null && !playProp.isBlank()) paused = playProp.trim().equalsIgnoreCase("paused");

        return AnimationTiming.of(name, duration, delay, iterations, direction, fill, EasingFunction.of(easing), paused);
    }

    /**
     * {@code transition} ショートハンドと各ロングハンドを、プロパティごとの組の列にする。
     * ロングハンドの列は {@code transition-property} の個数になるまで繰り返す（CSS Transitions §2）。
     */
    public static List<TransitionTiming> parseTransitions(ComputedStyle style) {
        List<String> properties = new ArrayList<>();
        List<Integer> durations = new ArrayList<>();
        List<Integer> delays = new ArrayList<>();
        List<EasingFunction> easings = new ArrayList<>();

        VisualStyle r = style.typed().visual;
        String shorthand = r.transition;
        if (shorthand != null && !shorthand.isBlank()) {
            if (shorthand.trim().equalsIgnoreCase("none")) {
                properties.add("none");
                durations.add(0);
                delays.add(0);
                easings.add(EasingFunction.EASE);
            } else {
                // 字句の木（CssSyntax の値の記憶）を直接たどり、組ごと・語ごとの文字列を作らない（M9-4 ①。再スタイルのたびに読む）
                List<CssSyntax.ComponentValue> cv = CssSyntax.parseComponentValues(shorthand);
                int from = 0;
                for (int i = 0; i <= cv.size(); i++) {
                    if (i < cv.size() && !CssSyntax.isToken(cv.get(i), CssSyntax.Type.COMMA)) continue;
                    shorthandEntry(cv, from, i, properties, durations, delays, easings);
                    from = i + 1;
                }
            }
        }

        String propertyList = r.transitionProperty;
        if (propertyList != null && !propertyList.isBlank()) {
            properties.clear();
            for (String p : CssSyntax.parseCommaList(propertyList)) properties.add(p.toLowerCase(Locale.ROOT));
        }
        String durationList = r.transitionDuration;
        if (durationList != null && !durationList.isBlank()) {
            durations.clear();
            for (String t : CssSyntax.parseCommaList(durationList)) durations.add(Math.max(0, orZero(timeMs(t))));
        }
        String delayList = r.transitionDelay;
        if (delayList != null && !delayList.isBlank()) {
            delays.clear();
            for (String t : CssSyntax.parseCommaList(delayList)) delays.add(orZero(timeMs(t)));
        }
        String easingList = r.transitionTimingFunction;
        if (easingList != null && !easingList.isBlank()) {
            easings.clear();
            for (String t : CssSyntax.parseCommaList(easingList)) easings.add(EasingFunction.of(t.toLowerCase(Locale.ROOT)));
        }

        List<TransitionTiming> out = new ArrayList<>(properties.size());
        for (int i = 0; i < properties.size(); i++) {
            out.add(new TransitionTiming(properties.get(i),
                    durations.isEmpty() ? 0 : durations.get(i % durations.size()),
                    delays.isEmpty() ? 0 : delays.get(i % delays.size()),
                    easings.isEmpty() ? EasingFunction.EASE : easings.get(i % easings.size())));
        }
        return out;
    }

    private static final int NOT_A_TIME = Integer.MIN_VALUE;

    private static int orZero(int ms) {
        return ms == NOT_A_TIME ? 0 : ms;
    }

    /** {@code 0.3s} / {@code 300ms} をミリ秒に。時間でなければ {@link #NOT_A_TIME}。 */
    private static int timeMs(String text) {
        if (text == null) return NOT_A_TIME;
        String s = text.trim();
        // 単位は CssUnits の表で引く（M8-8 ④。以前は s・ms の写しの表）
        com.nishiyu.enderframelib.core.kernel.style.CssUnits.Unit u = com.nishiyu.enderframelib.core.kernel.style.CssUnits.unitOf(s);
        if (u == null || u.category != com.nishiyu.enderframelib.core.kernel.style.CssUnits.Category.TIME) return NOT_A_TIME;
        String number = s.substring(0, com.nishiyu.enderframelib.core.kernel.style.CssUnits.unitStart(s));
        if (number.isEmpty()) return NOT_A_TIME;
        try {
            return (int) Math.round(u.toCanonical(Double.parseDouble(number)) * 1000.0);
        } catch (NumberFormatException e) {
            return NOT_A_TIME;
        }
    }

    /**
     * {@code transition} のカンマで区切った 1 組（{@code cv} の {@code [from, to)}）を読んで 4 つの列へ足す（空の組は足さない）。時間の
     * 1 つ目は長さ、2 つ目は遅れ、緩急の語・関数は緩急、ほかの語はプロパティ（小文字）。
     */
    private static void shorthandEntry(List<CssSyntax.ComponentValue> cv, int from, int to, List<String> properties,
                                       List<Integer> durations, List<Integer> delays, List<EasingFunction> easings) {
        String property = "all";
        int duration = 0;
        int delay = 0;
        String easing = null;
        int times = 0;
        boolean any = false;
        for (int i = from; i < to; i++) {
            CssSyntax.ComponentValue v = cv.get(i);
            if (v instanceof CssSyntax.Preserved p && p.token().type() == CssSyntax.Type.WHITESPACE) continue;
            any = true;
            if (v instanceof CssSyntax.Preserved p && p.token().type() == CssSyntax.Type.DIMENSION) {
                double sec = com.nishiyu.enderframelib.core.kernel.style.CssUnits.seconds(p.token().number(), p.token().unit());
                if (!Double.isNaN(sec)) {
                    int ms = (int) Math.round(sec * 1000.0);
                    if (times == 0) duration = ms;
                    else if (times == 1) delay = ms;
                    times++;
                    continue;
                }
            }
            String lower = (v instanceof CssSyntax.Preserved p ? p.token().raw() : CssSyntax.serialize(v)).toLowerCase(Locale.ROOT);
            if (isEasing(lower)) easing = lower;
            else property = lower;
        }
        if (!any) return;
        properties.add(property);
        durations.add(duration);
        delays.add(delay);
        easings.add(EasingFunction.of(easing));
    }

    private static boolean isEasing(String lower) {
        return EASING_KEYWORDS.contains(lower) || lower.startsWith("cubic-bezier(") || lower.startsWith("steps(");
    }

    /** 最上位の空白で区切った語（関数の中の空白では切らない）。 */
    private static List<String> words(String value) {
        return CssSyntax.words(value);
    }
}
