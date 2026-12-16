package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.css.model.*;
import com.nishiyu.enderframelib.core.css.ColorParser;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.TransformList;
import com.nishiyu.enderframelib.core.css.VisualStyle;
import com.nishiyu.enderframelib.core.css.model.Keyframes;
import com.nishiyu.enderframelib.core.css.model.KeyframeBlock;
import com.nishiyu.enderframelib.core.css.CssProperty;
import com.nishiyu.enderframelib.core.css.PropertyRegistry;
import com.nishiyu.enderframelib.core.css.CssSyntax;
import com.nishiyu.enderframelib.core.css.model.EasingFunction;
import com.nishiyu.enderframelib.core.css.AnimationParser;
import com.nishiyu.enderframelib.core.css.AnimationTiming;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.model.Transforms;
import com.nishiyu.enderframelib.core.paint.model.TransformMix;
import com.nishiyu.enderframelib.core.css.KeyframeTransforms;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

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

    static final Set<String> EASING_KEYWORDS = Set.of(
            "ease", "linear", "ease-in", "ease-out", "ease-in-out"
    );

    private static final float[] IDENTITY_TRS = {0f, 0f, 1f, 1f, 0f, 0f};
    static final TransitionSpec NONE_TRANSITION = new TransitionSpec(0, 0, EasingFunction.DEFAULT_EASING, "all");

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

        for (KeyframeBlock block : keyframes.get(name).blocks()) {
            float pct = block.percent();
            Map<String, String> decls = block.declarations();
            // 描画の側のチャネルは宣言の表（.channel）から引く（M7-3b。以前は名前をここで個別に比べ、opacity の割合を読めなかった）
            int declared = 0;
            for (String property : decls.keySet()) declared |= PropertyRegistry.motionChannel(property);
            int definedChannels = 0;

            if ((declared & AnimationSpec.CH_TRANSFORM) != 0) definedChannels |= AnimationSpec.CH_TRANSFORM; // 値は transforms（プロパティごとの列）

            float op = 1f;
            if ((declared & AnimationSpec.CH_OPACITY) != 0) {
                float parsed = opacityOf(decls.get(CssProperty.OPACITY));
                if (!Float.isNaN(parsed)) {
                    op = parsed;
                    definedChannels |= AnimationSpec.CH_OPACITY;
                }
            }

            int col = baseColor;
            // transparent（0x00000000）もキーフレームの色として有効
            String colorDecl = (declared & AnimationSpec.CH_COLOR) != 0 ? PropertyRegistry.longhandValue(decls, CssProperty.COLOR) : null;
            if (colorDecl != null && ColorParser.isColor(colorDecl)) {
                col = ColorParser.parseColor(colorDecl);
                definedChannels |= AnimationSpec.CH_COLOR;
            }

            int bgCol = baseBgColor;
            // background のショートハンドは展開した background-color（画像だけなら初期値の transparent）
            String bgDecl = (declared & AnimationSpec.CH_BG_COLOR) != 0 ? PropertyRegistry.longhandValue(decls, CssProperty.BACKGROUND_COLOR) : null;
            if (bgDecl != null && ColorParser.isColor(bgDecl)) {
                bgCol = ColorParser.parseColor(bgDecl);
                definedChannels |= AnimationSpec.CH_BG_COLOR;
            }

            animatedChannels |= definedChannels;
            frames.add(new AnimationSpec.Keyframe(pct, op, col, bgCol, definedChannels));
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

    /** キーフレームの {@code opacity}（数か割合。0〜1 に収める）。読めなければ NaN。 */
    static float opacityOf(String value) {
        if (value == null) return Float.NaN;
        String t = value.trim();
        boolean percent = t.endsWith("%");
        try {
            float v = Float.parseFloat(percent ? t.substring(0, t.length() - 1).trim() : t);
            return Math.clamp(percent ? v / 100f : v, 0f, 1f);
        } catch (NumberFormatException e) {
            return Float.NaN;
        }
    }

    /**
     * CSS の {@code transition} ショートハンドとロングハンド（{@code transition-property},
     * {@code transition-duration}, {@code transition-delay}, {@code transition-timing-function}）を解決する。
     * CSS 既定のイージングは {@code ease}（{@code cubic-bezier(0.25, 0.1, 0.25, 1.0)}）。
     */
    private static final int TRANSITION_CACHE_LIMIT = 256;
    private static final java.util.concurrent.ConcurrentHashMap<String, TransitionSpec> SHORTHAND_TRANSITION_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    static TransitionSpec parseTransitionSpec(ComputedStyle style) {
        VisualStyle r = style.typed().visual;
        String tr = r.transition, tp = r.transitionProperty, tdur = r.transitionDuration, td = r.transitionDelay, ttf = r.transitionTimingFunction;
        if (tr == null && tp == null && tdur == null && td == null && ttf == null) return NONE_TRANSITION;
        return resolveTransitionSpec(tr, tp, tdur, td, ttf);
    }

    static TransitionSpec parseTransitionSpec(Map<String, String> style) {
        String tr = style.get(CssProperty.TRANSITION);
        String tp = style.get(CssProperty.TRANSITION_PROPERTY);
        String tdur = style.get(CssProperty.TRANSITION_DURATION);
        String td = style.get(CssProperty.TRANSITION_DELAY);
        String ttf = style.get(CssProperty.TRANSITION_TIMING_FUNCTION);
        if (tr == null && tp == null && tdur == null && td == null && ttf == null) return NONE_TRANSITION;
        return resolveTransitionSpec(tr, tp, tdur, td, ttf);
    }

    private static TransitionSpec resolveTransitionSpec(String tr, String tp, String tdur, String td, String ttf) {
        if (tp == null && tdur == null && td == null && ttf == null && tr != null && !tr.isBlank()) {
            TransitionSpec cached = SHORTHAND_TRANSITION_CACHE.get(tr);
            if (cached != null) return cached;
            TransitionSpec spec = parseTransitionSpecUncached(tr, null, null, null, null);
            if (SHORTHAND_TRANSITION_CACHE.size() < TRANSITION_CACHE_LIMIT) {
                SHORTHAND_TRANSITION_CACHE.putIfAbsent(tr, spec);
            }
            return spec;
        }
        return parseTransitionSpecUncached(tr, tp, tdur, td, ttf);
    }

    private static TransitionSpec parseTransitionSpecUncached(String tr, String tp, String tdur, String td, String ttf) {
        int durationMs = 0;
        int delayMs = 0;
        String easing = EasingFunction.DEFAULT_EASING;
        String property = "all";

        if (tr != null && !tr.isBlank()) {
            if ("none".equalsIgnoreCase(tr.trim())) {
                property = "none";
            } else {
                easing = EasingFunction.extractFromShorthand(tr);
                List<String> entries = CssSyntax.parseCommaList(tr);
                List<String> propNames = new ArrayList<>(entries.size());

                for (int idx = 0; idx < entries.size(); idx++) {
                    String entry = entries.get(idx).trim();
                    if (entry.isEmpty()) continue;
                    int entryTimeCount = 0;
                    // 関数（cubic-bezier() / steps()）は 1 つの値なので、イージングとして読み飛ばす
                    for (String word : CssSyntax.words(entry)) {
                        String lower = word.toLowerCase(Locale.ROOT);
                        if (lower.endsWith(")")) continue;
                        Integer parsedMs = AnimationParser.parseTimeMs(lower);
                        if (parsedMs != null) {
                            int ms = parsedMs;
                            if (idx == 0) {
                                if (entryTimeCount == 0) durationMs = ms;
                                else if (entryTimeCount == 1) delayMs = ms;
                            } else if (entryTimeCount == 0 && durationMs == 0) {
                                durationMs = ms;
                            }
                            entryTimeCount++;
                        } else if (!EASING_KEYWORDS.contains(lower)) {
                            propNames.add(lower);
                        }
                    }
                }
                if (!propNames.isEmpty()) {
                    property = String.join(",", propNames);
                }
            }
        }

        if (tp != null && !tp.isBlank()) {
            property = tp.trim().toLowerCase(Locale.ROOT);
        }

        if (tdur != null) {
            Integer ms = AnimationParser.firstTimeMs(tdur);
            if (ms != null) durationMs = ms;
        }

        if (td != null) {
            Integer ms = AnimationParser.firstTimeMs(td);
            if (ms != null) delayMs = ms;
        }

        if (ttf != null && !ttf.isBlank()) {
            easing = ttf.trim();
        }
        return new TransitionSpec(durationMs, delayMs, easing, property);
    }

    static void applyTransitionEvents(ItemProps events, TransitionSpec transSpec) {
        events.transition(transSpec.delayMs() > 0 ? transSpec.delayMs() : 0,
                EasingFunction.DEFAULT_EASING.equals(transSpec.easing()) ? null : transSpec.easing(),
                "all".equals(transSpec.property()) ? null : transSpec.property());
    }

    record TransitionSpec(int durationMs, int delayMs, String easing, String property) {}
}
