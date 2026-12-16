package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.css.TransitionTiming;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.TransformList;
import com.nishiyu.enderframelib.core.css.VisualStyle;
import com.nishiyu.enderframelib.core.css.Keyframes;
import com.nishiyu.enderframelib.core.css.KeyframeBlock;
import com.nishiyu.enderframelib.core.css.AnimationParser;
import com.nishiyu.enderframelib.core.css.AnimationTiming;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.model.Transforms;
import com.nishiyu.enderframelib.core.paint.model.TransformMix;
import com.nishiyu.enderframelib.core.css.KeyframeTransforms;
import com.nishiyu.enderframelib.core.css.TransitionStarts;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 箱の {@code transform}・{@code transition}・{@code animation} を、描画項目が運ぶ値（{@link AnimationSpec} など）に解く。 */
final class BoxAnimation {
    private int rootW;
    private int rootH;
    private final Map<String, Keyframes> keyframes;

    void setViewport(int rootW, int rootH) {
        this.rootW = rootW;
        this.rootH = rootH;
    }

    BoxAnimation(int rootW, int rootH, Map<String, Keyframes> keyframes) {
        this.rootW = rootW;
        this.rootH = rootH;
        this.keyframes = keyframes;
    }

    private static final float[] IDENTITY_TRS = {0f, 0f, 1f, 1f, 0f, 0f};

    /** 箱の算出値の {@code translate} / {@code rotate} / {@code scale} / {@code transform} を宣言順に合成して {@code {tx, ty, sx, sy, rot}} にする。 */
    float[] transformOf(SceneLayer box) {
        Style st = box.style.typed();
        VisualStyle v = st.visual;
        TransformList tr = v.translate, rot = v.rotate, sc = v.scale, tf = v.transform;
        if (TransformList.isNone(tr) && TransformList.isNone(rot) && TransformList.isNone(sc) && TransformList.isNone(tf)) return IDENTITY_TRS;
        Transforms.Context ctx = new Transforms.Context(box.w, box.h, rootW, rootH, st.inherited.fontSize, st.inherited.rootFontSizePx);
        return Transforms.toTrs(Transforms.compose(tr, rot, sc, tf, ctx));
    }

    /**
     * CSS の {@code animation} ショートハンド・各ロングハンドと {@code @keyframes} を
     * {@link AnimationSpec} に解決する。
     */
    AnimationSpec parseAnimationDef(ComputedStyle style, float baseW, float baseH, int baseColor, int baseBgColor) {
        VisualStyle r = style.typed().visual;
        if (r.animation == null && r.animationName == null) {
            return AnimationSpec.NONE;
        }
        // 結果はスタイルと（@keyframes・基準の大きさと色）だけで決まるので、スタイルの置き場に覚える。
        // 描画のたびに全箱の animation を字句解析し直していた（表示リスト作りの 3 割）
        Object memoKey = new AnimKey(keyframes, keyframes.size(), baseW, baseH, rootW, rootH, baseColor, baseBgColor);
        return style.paintMemo(memoKey, k -> resolveAnimationDef(style, baseW, baseH, baseColor, baseBgColor));
    }

    /** {@link #parseAnimationDef} のメモのキー。{@code @keyframes} の表は同一性で比べる（中身の比較は重い）。 */
    private static final class AnimKey {
        private final Object keyframes;
        private final int keyframeCount;
        private final float w, h;
        /** ビューポート（変形のキーフレームの {@code vw}・{@code vh}。M9-4 ⑤）。 */
        private final int rootW, rootH;
        private final int color, bg;

        AnimKey(Object keyframes, int keyframeCount, float w, float h, int rootW, int rootH, int color, int bg) {
            this.keyframes = keyframes;
            this.keyframeCount = keyframeCount;
            this.w = w;
            this.h = h;
            this.rootW = rootW;
            this.rootH = rootH;
            this.color = color;
            this.bg = bg;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof AnimKey k && k.keyframes == keyframes && k.keyframeCount == keyframeCount
                    && Float.compare(k.w, w) == 0 && Float.compare(k.h, h) == 0 && k.rootW == rootW && k.rootH == rootH
                    && k.color == color && k.bg == bg;
        }

        @Override
        public int hashCode() {
            int hash = System.identityHashCode(keyframes);
            hash = 31 * hash + keyframeCount;
            hash = 31 * hash + Float.floatToIntBits(w);
            hash = 31 * hash + Float.floatToIntBits(h);
            hash = 31 * hash + rootW * 65_537 + rootH;
            hash = 31 * hash + color;
            return 31 * hash + bg;
        }
    }

    private AnimationSpec resolveAnimationDef(ComputedStyle style, float baseW, float baseH, int baseColor, int baseBgColor) {
        AnimationTiming timing = AnimationParser.parse(style, keyframes::containsKey);
        if (timing == null) return AnimationSpec.NONE;
        String name = timing.name();

        List<AnimationSpec.Keyframe> frames = new ArrayList<>();
        int animatedChannels = 0;

        // 段の値は規則を読むときに型付きで読んである（KeyframeBlock#of。M9-4 ③）。描画は宣言されていないチャネルを要素の値で埋めるだけ
        for (KeyframeBlock block : keyframes.get(name).blocks()) {
            int defined = block.defined();
            animatedChannels |= defined;
            frames.add(new AnimationSpec.Keyframe(block.percent(), (defined & AnimationSpec.CH_OPACITY) != 0 ? block.opacity() : 1f,
                    (defined & AnimationSpec.CH_COLOR) != 0 ? block.color() : baseColor,
                    (defined & AnimationSpec.CH_BG_COLOR) != 0 ? block.bgColor() : baseBgColor, defined));
        }

        if (frames.isEmpty() || animatedChannels == 0) return AnimationSpec.NONE;
        // 0%（from）か 100%（to）が書かれていなければ、要素自身の元の値がその端（CSS Animations 1 §4.2）。
        // {@code @keyframes spin { to { transform: rotate(360deg) } }} は、元の姿勢から 360° まで回る
        boolean hasStart = false, hasEnd = false;
        for (AnimationSpec.Keyframe f : frames) {
            hasStart |= f.pct() <= 0f;
            hasEnd |= f.pct() >= 100f;
        }
        if (!hasStart || !hasEnd) {
            float baseOpacity = Style.num(style.typed().visual.opacity, 1f);
            if (!hasStart) frames.add(new AnimationSpec.Keyframe(0f, baseOpacity, baseColor, baseBgColor, animatedChannels));
            if (!hasEnd) frames.add(new AnimationSpec.Keyframe(100f, baseOpacity, baseColor, baseBgColor, animatedChannels));
        }
        AnimationSpec.TransformTrack transforms = (animatedChannels & AnimationSpec.CH_TRANSFORM) != 0
                ? transformTrack(KeyframeTransforms.of(keyframes.get(name), style.typed(), rootW, rootH), baseW, baseH) : null;
        return new AnimationSpec(timing.durationMs(), timing.delayMs(), timing.iterationCount(), timing.direction(),
                timing.fillMode(), timing.easing(), animatedChannels, frames, transforms);
    }

    /**
     * 変形のキーフレームの列 {@code k}（無ければ null）を、大きさ {@code w × h} の箱と列の文脈（要素の字の大きさ・ビューポート）で解いた列
     * （M9-4 ⑤。以前はビューポートを 0・字の大きさを 16px に固定して移動・回転・拡大の数へ潰した）。
     */
    private static AnimationSpec.TransformTrack transformTrack(KeyframeTransforms k, float w, float h) {
        if (k == null) return null;
        Transforms.Context ctx = new Transforms.Context(w, h, k.rootW, k.rootH, k.fontSize, k.rootFontSize);
        float[][] pcts = new float[4][];
        double[][][] values = new double[4][][];
        for (int p = 0; p < 4; p++) {
            int n = k.size(p);
            pcts[p] = new float[n];
            values[p] = new double[n][];
            for (int i = 0; i < n; i++) {
                pcts[p][i] = k.pct(p, i);
                values[p][i] = TransformMix.resolve(k.value(p, i), ctx);
            }
        }
        return new AnimationSpec.TransformTrack(pcts, values);
    }

    /**
     * 箱 {@code style} の遷移の長さ（M9-4 ①③）: 組の列は論理の側と同じ読み手（{@link TransitionStarts#of}）から作り、始まる組のうち最も遅く終わる
     * 組の長さ。補間そのもの（チャネルごとの時間・緩急・対象のプロパティ）は曲線（{@code MotionCurve}）が組から持ち、項目のこの値は部品が遷移を
     * 受けるか・描き続ける長さ（{@code SceneLayer#ownMotionMs}）だけに使う。以前は遅れ・緩急・プロパティの名前の文字列も項目に載せ、試験の道具
     * だけが読んだ（M9-4 ③ で項目の欄と一緒に外した）。
     */
    static int transitionMs(ComputedStyle style) {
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
