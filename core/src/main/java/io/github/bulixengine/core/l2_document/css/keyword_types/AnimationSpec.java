package io.github.bulixengine.core.l2_document.css.keyword_types;

import java.util.List;
import java.util.Locale;

/**
 * CSS {@code animation} と {@code @keyframes} から解決済みのアニメーション定義。
 *
 * <p>{@code animation-duration}, {@code animation-delay}, {@code animation-iteration-count},
 * {@code animation-direction}, {@code animation-fill-mode}, {@code animation-timing-function}
 * および {@code @keyframes} で実際に宣言されたプロパティのチャネルマスクを保持する。
 */
public record AnimationSpec(
        int durationMs,
        int delayMs,
        float iterationCount,
        Direction direction,
        FillMode fillMode,
        EasingFunction easing,
        int animatedChannels,
        List<Keyframe> frames,
        TransformTrack transforms
) {
    /** 平行移動・拡大・回転（transform）のチャネルビット。 */
    public static final int CH_TRANSFORM = 1 << 0;
    /** 不透明度（opacity）のチャネルビット。 */
    public static final int CH_OPACITY   = 1 << 1;
    /** 文字色（color）のチャネルビット。 */
    public static final int CH_COLOR     = 1 << 2;
    /** 背景色（background-color）のチャネルビット。 */
    public static final int CH_BG_COLOR  = 1 << 3;

    /** アニメーションの再生方向（{@code animation-direction}）。 */
    public enum Direction {
        NORMAL,
        REVERSE,
        ALTERNATE,
        ALTERNATE_REVERSE;

        public static Direction fromCss(String value) {
            if (value == null || value.isBlank()) return NORMAL;
            return switch (value.trim().toLowerCase(Locale.ROOT)) {
                case "reverse" -> REVERSE;
                case "alternate" -> ALTERNATE;
                case "alternate-reverse" -> ALTERNATE_REVERSE;
                default -> NORMAL;
            };
        }
    }

    /** アニメーション前後の値保持モード（{@code animation-fill-mode}）。 */
    public enum FillMode {
        NONE,
        FORWARDS,
        BACKWARDS,
        BOTH;

        public static FillMode fromCss(String value) {
            if (value == null || value.isBlank()) return NONE;
            return switch (value.trim().toLowerCase(Locale.ROOT)) {
                case "forwards" -> FORWARDS;
                case "backwards" -> BACKWARDS;
                case "both" -> BOTH;
                default -> NONE;
            };
        }
    }

    /** アニメーション無し。 */
    public static final AnimationSpec NONE = new AnimationSpec(
            1, 0, 1.0f, Direction.NORMAL, FillMode.NONE, EasingFunction.EASE, 0, List.of(), null);

    public AnimationSpec {
        durationMs = Math.max(1, durationMs);
        if (iterationCount < 0f) iterationCount = 1.0f;
        if (direction == null) direction = Direction.NORMAL;
        if (fillMode == null) fillMode = FillMode.NONE;
        if (easing == null) easing = EasingFunction.EASE;
        if (frames == null || frames.isEmpty()) {
            frames = List.of();
        } else { // 進行度の順に並べて持つ（曲線が引くたびに並べ直さない。BX-282）
            boolean sorted = true;
            for (int i = 1; i < frames.size() && sorted; i++) sorted = frames.get(i - 1).pct() <= frames.get(i).pct();
            if (sorted) {
                frames = List.copyOf(frames);
            } else {
                java.util.ArrayList<Keyframe> f = new java.util.ArrayList<>(frames);
                f.sort(java.util.Comparator.comparingDouble(Keyframe::pct));
                frames = List.copyOf(f);
            }
        }
    }

    /** 変形のキーフレームの無い定義。 */
    public AnimationSpec(int durationMs, int delayMs, float iterationCount, Direction direction, FillMode fillMode, EasingFunction easing,
                         int animatedChannels, List<Keyframe> frames) {
        this(durationMs, delayMs, iterationCount, direction, fillMode, easing, animatedChannels, frames, null);
    }

    public boolean infinite() {
        return Float.isInfinite(iterationCount);
    }

    public boolean isEmpty() {
        return (frames.isEmpty() && transforms == null) || animatedChannels == 0 || iterationCount <= 0f;
    }

    public boolean animates(int channelBit) {
        return (animatedChannels & channelBit) != 0;
    }

    /**
     * チャネルマスクを絞ったコピーを返す（例: 背景要素には背景色のみを渡すなど）。
     */
    public AnimationSpec withChannels(int channelMask) {
        int filtered = this.animatedChannels & channelMask;
        if (filtered == 0 || isEmpty()) return NONE;
        if (filtered == this.animatedChannels) return this;
        return new AnimationSpec(durationMs, delayMs, iterationCount, direction, fillMode, easing, filtered, frames,
                (filtered & CH_TRANSFORM) != 0 ? transforms : null);
    }

    /**
     * 1 つのキーフレームの不透明度と色（変形は {@link #transforms}。BX-329 ⑤）。区間はチャネルごとで、宣言した段（{@code definedChannels}）だけが
     * 端になる（CSS Animations 1 §4.2）。どのチャネルも 0% と 100% に宣言した段を持つ（無ければ作る側が要素の値の段を足す）。
     *
     * @param pct             進行度（0〜100）
     * @param op              不透明度
     * @param color           文字色（ARGB）
     * @param bgColor         背景色（ARGB）
     * @param definedChannels このキーフレームで宣言されたチャネルのビットマスク（宣言していないチャネルの値は意味を持たない）
     * @param easing          この段から同じチャネルの次の段までの緩急（null は要素の緩急。BX-323B）
     */
    public record Keyframe(float pct, float op, int color, int bgColor, int definedChannels, EasingFunction easing) {
    }

    /**
     * 変形の 4 つのプロパティ（{@code translate}・{@code rotate}・{@code scale}・{@code transform}。合成の順）の、プロパティごとのキーフレームの
     * 列（BX-329 ⑤）。値は箱の大きさ・要素の字の大きさ・ビューポートで解いた関数の列（描画の {@code TransformMix} の解いた列。px とラジアン）で、
     * 描画の側が関数ごとに補間する。プロパティごとに、宣言したキーフレームだけが並び（0% と 100% の宣言が無ければ要素自身の値）、どれも宣言
     * しないプロパティは要素自身の値 1 つ。
     *
     * @param pcts   プロパティごとの進行度（0〜100。昇順）
     * @param values プロパティごと・キーフレームごとの解いた関数の列
     * @param easings プロパティごと・キーフレームごとの、次の段までの緩急（null は要素の緩急。BX-323B）
     */
    public record TransformTrack(float[][] pcts, double[][][] values, EasingFunction[][] easings) {
        public TransformTrack {
            if (pcts.length != 4 || values.length != 4 || easings.length != 4) throw new IllegalArgumentException("4 つのプロパティ");
        }

        /** 中身が同じなら等しい（項目の比較が、解き直しただけの同じ値を変化と見ない）。 */
        @Override
        public boolean equals(Object o) {
            return o instanceof TransformTrack t && java.util.Arrays.deepEquals(pcts, t.pcts) && java.util.Arrays.deepEquals(values, t.values)
                    && java.util.Arrays.deepEquals(easings, t.easings);
        }

        @Override
        public int hashCode() {
            return 31 * java.util.Arrays.deepHashCode(pcts) + java.util.Arrays.deepHashCode(values);
        }
    }

}
