package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l2_document.css.model.AnimationSpec;

import java.util.List;

/**
 * 遷移の始動判定の 1 か所（CSS Transitions 1 §3。BX-329 ①）: スタイルの変化で値の変わったプロパティに、変化の後のスタイルの {@code transition}
 * の組が掛かるか。補間の書き手 {@link StyleAnimator} の 2 つの部 — 描画の側のチャネルを持たないプロパティを再スタイルで動かす項と、不透明度・
 * 変形・文字色・背景色の曲線（{@link ChannelCurves}。BX-329 ⑦ までは描画の側の {@code StyleMotion}）— がともにこれを呼び、組の読み方（カンマ列を
 * プロパティごとの組にする {@link #of}）・{@code transition-property} の照合・「合わせた長さ」の規則を共有する。
 *
 * <p>以前は描画の側だけが別の読み手（{@code BoxAnimation#parseTransitionSpec}）を持ち、カンマ列の最初の組の長さ・遅れ・緩急を全てのチャネルに使い
 * （{@code transition: opacity 1s, transform 3s} の変形も 1 秒）、負の遅れを 0 に丸め、値の文字列から組を引く表（プロセスに 1 つの static の
 * 表）を持った。</p>
 */
public final class TransitionStarts {
    private TransitionStarts() {}

    /**
     * スタイル {@code s} の {@code transition} の組の列（宣言が無ければ空）。不変の列をスタイルに 1 度だけ置き（{@code Style ==} が鍵の
     * 1 層の記憶。計画書 §2.3 の L1 の {@code paintMemo} と同じ鍵）、論理の側と描画の側の再スタイル・描く項目の組み立てが同じ値を読む。
     */
    public static List<TransitionTiming> of(Style s) {
        if (s == null || !declares(s.visual)) return List.of();
        List<TransitionTiming> t = s.transitions;
        if (t == null) s.transitions = t = listed(s.visual);
        return t;
    }

    /** {@code transition-property} の項目ごとの組（ほかの列は {@code transition-property} の個数になるまで繰り返す。CSS Transitions 1 §2）。 */
    private static List<TransitionTiming> listed(VisualStyle v) {
        MotionList names = v.transitionProperty;
        TransitionTiming[] out = new TransitionTiming[names == null ? 1 : names.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = new TransitionTiming(MotionList.property(names, i), Math.max(0, MotionList.milliseconds(v.transitionDuration, i)),
                    MotionList.milliseconds(v.transitionDelay, i), MotionList.easing(v.transitionTimingFunction, i));
        }
        return List.of(out);
    }

    /** 合わせた長さを持ち得る {@code transition-*} を宣言しているか（長さか遅れの列がある）。 */
    public static boolean declares(VisualStyle v) {
        return v.transitionDuration != null || v.transitionDelay != null;
    }

    /** 宣言した組のどれかが遷移を始め得るか（{@code none}・長さと遅れの和が 0 以下の組だけなら偽）。 */
    static boolean mayRun(VisualStyle v) {
        if (!declares(v)) return false;
        MotionList names = v.transitionProperty;
        for (int i = 0, n = names == null ? 1 : names.size(); i < n; i++) {
            if (Math.max(0, MotionList.milliseconds(v.transitionDuration, i)) + (long) MotionList.milliseconds(v.transitionDelay, i) > 0
                    && !"none".equals(MotionList.property(names, i))) return true;
        }
        return false;
    }

    /**
     * プロパティ {@code property}（小文字のロングハンド）の値が変わったときに始める組（{@code transition-property} が挙げ、合わせた長さが正。
     * 同じプロパティを指す組が複数あれば最後のもの）。無ければ null: 遷移を始めず、そのプロパティの走っている遷移は止める。
     */
    public static TransitionTiming starting(List<TransitionTiming> specs, String property) {
        if (specs.isEmpty()) return null;
        TransitionTiming t = AnimationTiming.transitionFor(specs, property);
        return t != null && t.runs() ? t : null;
    }

    /**
     * 描画の側のチャネル {@code channel}（{@code AnimationSpec.CH_*} の 1 つ）の値が {@code before} から {@code after} へ変わったときに始める組
     * （{@link #starting}）。組を引く名前はチャネルの値を決めるプロパティで、変形は 4 つのプロパティ（{@code translate}・{@code rotate}・
     * {@code scale}・{@code transform}）のうち値の変わった最初のもの（どれも同じ書き方なら、字の大きさ・ビューポートが変えた
     * {@code transform}）。変形の 4 つに別の組を書いても、1 つのチャネルは 1 つの組で動く。
     */
    public static TransitionTiming startingFor(List<TransitionTiming> specs, int channel, Style before, Style after) {
        if (specs.isEmpty()) return null;
        return starting(specs, switch (channel) {
            case AnimationSpec.CH_OPACITY -> CssProperty.OPACITY;
            case AnimationSpec.CH_COLOR -> CssProperty.COLOR;
            case AnimationSpec.CH_BG_COLOR -> CssProperty.BACKGROUND_COLOR;
            case AnimationSpec.CH_TRANSFORM -> transformProperty(before, after);
            default -> throw new IllegalArgumentException("channel " + channel);
        });
    }

    private static String transformProperty(Style before, Style after) {
        if (before == null || after == null) return CssProperty.TRANSFORM;
        VisualStyle x = before.visual, y = after.visual;
        if (!java.util.Objects.equals(x.translate, y.translate)) return CssProperty.TRANSLATE;
        if (!java.util.Objects.equals(x.rotate, y.rotate)) return CssProperty.ROTATE;
        if (!java.util.Objects.equals(x.scale, y.scale)) return CssProperty.SCALE;
        return CssProperty.TRANSFORM;
    }
}
