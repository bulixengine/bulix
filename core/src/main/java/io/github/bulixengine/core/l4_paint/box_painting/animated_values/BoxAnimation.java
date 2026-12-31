package io.github.bulixengine.core.l4_paint.box_painting.animated_values;

import io.github.bulixengine.core.l2_document.css.computed_style.DeclaredMotion;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.TransitionTiming;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.VisualStyle;
import io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes;
import io.github.bulixengine.core.l2_document.css.at_rule_types.KeyframeBlock;
import io.github.bulixengine.core.l2_document.css.animation.AnimationTiming;
import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.css.keyword_types.EasingFunction;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.Transforms;
import io.github.bulixengine.core.l2_document.css.animation.TransformMix;
import io.github.bulixengine.core.l2_document.css.animation.KeyframeTransforms;
import io.github.bulixengine.core.l2_document.css.animation.TransitionStarts;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 箱の {@code transition}・{@code animation} を、描画項目が運ぶ値（{@link AnimationSpec} など）に解く。 */
public final class BoxAnimation {
    private final Map<String, Keyframes> keyframes;

    public BoxAnimation(Map<String, Keyframes> keyframes) {
        this.keyframes = keyframes;
    }

    /**
     * CSS の {@code animation} ショートハンド・各ロングハンドと {@code @keyframes} を
     * {@link AnimationSpec} に解決する。{@code baseW × baseH} は変形の参照の箱（割合の移動の基準。{@code transform-box}）。
     */
    public AnimationSpec parseAnimationDef(ComputedStyle style, float baseW, float baseH, int baseBgColor) {
        VisualStyle r = style.typed().visual;
        if (!DeclaredMotion.animations(r)) {
            return AnimationSpec.NONE;
        }
        // 結果はスタイルと（@keyframes・基準の大きさと色）だけで決まるので、スタイルの置き場に覚える。
        // 描画のたびに全箱の animation を字句解析し直していた（表示リスト作りの 3 割）
        Object memoKey = new AnimKey(keyframes, baseW, baseH, baseBgColor);
        return style.paintMemo(memoKey, k -> resolveAnimationDef(style, baseW, baseH, baseBgColor));
    }

    /**
     * {@link #parseAnimationDef} のメモのキー（メモはスタイルごと）。{@code @keyframes} の表は同一性で比べる（中身の比較は重い。表はシートを読み終えてから
     * 書き換わらないので、数は要らない）。文字色はスタイルから決まるので持たず、背景色は、キャンバスに譲った要素だけがスタイルと違う（透明）ので持つ（BX-399E）。
     */
    private static final class AnimKey {
        private final Object keyframes;
        private final float w, h;
        private final int bg;

        AnimKey(Object keyframes, float w, float h, int bg) {
            this.keyframes = keyframes;
            this.w = w;
            this.h = h;
            this.bg = bg;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof AnimKey k && k.keyframes == keyframes
                    && Float.compare(k.w, w) == 0 && Float.compare(k.h, h) == 0
                    && k.bg == bg;
        }

        @Override
        public int hashCode() {
            int hash = System.identityHashCode(keyframes);
            hash = 31 * hash + Float.hashCode(w);
            hash = 31 * hash + Float.hashCode(h);
            return 31 * hash + bg;
        }
    }

    private AnimationSpec resolveAnimationDef(ComputedStyle style, float baseW, float baseH, int baseBgColor) {
        AnimationTiming timing = AnimationTiming.of(style.typed().visual, keyframes::containsKey);
        if (timing == null) return AnimationSpec.NONE;
        Keyframes rule = timing.rule(style.typed().visual, keyframes);

        List<AnimationSpec.Keyframe> frames = new ArrayList<>();
        int animatedChannels = 0, starts = 0, ends = 0; // 宣言したチャネルと、0%・100% に宣言のあるチャネル

        // 段の値は規則を読むときに型付きで読んである（KeyframeBlock#of。BX-329 ③）。段が宣言しないチャネルはその段の値を持たない
        // （definedChannels に無い。曲線が区間の端に使わない。BX-323B。以前は不透明度 1・要素の色を値として間に入れた）
        for (KeyframeBlock block : rule.blocks()) {
            int defined = block.defined();
            if (defined == 0) continue;
            animatedChannels |= defined;
            if (block.percent() <= 0f) starts |= defined;
            if (block.percent() >= 100f) ends |= defined;
            frames.add(new AnimationSpec.Keyframe(block.percent(), block.opacity(), block.color(), block.bgColor(), defined, block.easing()));
        }

        if (animatedChannels == 0) return AnimationSpec.NONE;
        // 0%（from）か 100%（to）に宣言が無いチャネルは、要素自身の元の値がその端（CSS Animations 1 §4.2。チャネルごと）。
        // {@code @keyframes spin { to { transform: rotate(360deg) } }} は、元の姿勢から 360° まで回る
        int noStart = animatedChannels & ~starts, noEnd = animatedChannels & ~ends;
        if ((noStart | noEnd) != 0) {
            float baseOpacity = Style.num(style.typed().visual.opacity, 1f);
            int baseColor = style.typed().inheritedPaint.color;
            if (noStart != 0) frames.add(new AnimationSpec.Keyframe(0f, baseOpacity, baseColor, baseBgColor, noStart, null));
            if (noEnd != 0) frames.add(new AnimationSpec.Keyframe(100f, baseOpacity, baseColor, baseBgColor, noEnd, null));
        }
        AnimationSpec.TransformTrack transforms = (animatedChannels & AnimationSpec.CH_TRANSFORM) != 0
                ? transformTrack(KeyframeTransforms.of(rule, style.typed()), baseW, baseH) : null;
        return new AnimationSpec(timing.durationMs(), timing.delayMs(), timing.iterationCount(), timing.direction(),
                timing.fillMode(), timing.easing(), animatedChannels, frames, transforms);
    }

    /**
     * 変形のキーフレームの列 {@code k}（無ければ null）を、大きさ {@code w × h} の箱で解いた列
     * （BX-329 ⑤。以前は移動・回転・拡大の数へ潰した）。
     */
    private static AnimationSpec.TransformTrack transformTrack(KeyframeTransforms k, float w, float h) {
        if (k == null) return null;
        Transforms.Context ctx = new Transforms.Context(w, h);
        float[][] pcts = new float[4][];
        double[][][] values = new double[4][][];
        EasingFunction[][] easings = new EasingFunction[4][];
        for (int p = 0; p < 4; p++) {
            int n = k.size(p);
            pcts[p] = new float[n];
            values[p] = new double[n][];
            easings[p] = new EasingFunction[n];
            for (int i = 0; i < n; i++) {
                pcts[p][i] = k.pct(p, i);
                values[p][i] = TransformMix.resolve(k.value(p, i), ctx);
                easings[p][i] = k.easing(p, i);
            }
        }
        return new AnimationSpec.TransformTrack(pcts, values, easings);
    }

    /**
     * 箱 {@code style} の遷移の長さ（BX-329 ①③）: 組の列は論理の側と同じ読み手（{@link TransitionStarts#of}）から作り、始まる組のうち最も遅く終わる
     * 組の長さ。補間そのもの（チャネルごとの時間・緩急・対象のプロパティ）は曲線（{@code MotionCurve}）が組から持ち、項目のこの値は部品が遷移を
     * 受けるか・描き続ける長さ（{@code SceneLayer#ownMotionMs}）だけに使う。以前は遅れ・緩急・プロパティの名前の文字列も項目に載せ、試験の道具
     * だけが読んだ（BX-329 ③ で項目の欄と一緒に外した）。
     */
    public static int transitionMs(ComputedStyle style) {
        java.util.List<TransitionTiming> specs = TransitionStarts.of(style.typed());
        TransitionTiming longest = null;
        for (int i = 0, n = specs.size(); i < n; i++) {
            TransitionTiming t = specs.get(i);
            if (t.runs() && (longest == null || end(t) > end(longest))) longest = t;
        }
        return longest == null ? 0 : longest.durationMs();
    }

    private static long end(TransitionTiming t) {
        return (long) Math.max(0, t.durationMs()) + Math.max(0, t.delayMs());
    }
}
