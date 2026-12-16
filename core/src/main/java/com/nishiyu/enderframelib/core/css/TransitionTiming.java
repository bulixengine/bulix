package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.model.EasingFunction;

/**
 * {@code transition} の 1 組（{@link AnimationParser#parseTransitions} が {@code transition-property} の数だけ作る）。{@code property} は小文字の
 * プロパティ名、{@code all}、{@code none}。緩急はスタイルの側が 1 度だけ読んだ型付きの値（M9-4 ③）。遷移の始動判定（{@link TransitionStarts}）が論理の側と描画の側の両方へ渡す（M9-4 ①）。
 */
public record TransitionTiming(String property, int durationMs, int delayMs, EasingFunction easing) {
    /**
     * 始めるか: 合わせた長さ（長さ＋遅れ。負の遅れは途中から始める）が正（CSS Transitions 1 §3。以前は長さか遅れのどちらかが正なら始め、
     * 遅れが長さより負に大きい遷移も始めた）。
     */
    public boolean runs() {
        return (long) Math.max(0, durationMs) + delayMs > 0;
    }
}
