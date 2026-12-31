package io.github.bulixengine.core.l2_document.css;


import io.github.bulixengine.core.l2_document.css.model.AnimationSpec;
import io.github.bulixengine.core.l2_document.css.model.EasingFunction;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * キーフレームのブロック 1 つ。{@code percent} は 0〜100。{@code from} は 0、{@code to} は 100。{@code declarations} は宣言順を保つ（論理の側の
 * 補間 {@code StyleAnimator} が読む字句）。
 *
 * <p>描画の側のチャネル（不透明度・変形・文字色・背景色）の値は、規則を読むときに 1 度だけ型付きで読んで持つ（BX-329 ③。{@link #of}）。描画は
 * これを読み、字句を読み直さない（以前は描画の {@code BoxAnimation} が描く文書を組むたびに不透明度の数・色・{@code background} の展開を字句から
 * 読み、変形は {@code KeyframeTransforms} が要素ごとに関数の列を読み直した）。</p>
 *
 * @param percent        進行度（0〜100）
 * @param easing         段の {@code animation-timing-function}（この段から、同じプロパティを宣言した次の段までの緩急。CSS Animations 1 §4.3）。
 *                       書かなければ null で、要素の緩急を使う
 * @param declarations   宣言（小文字のプロパティ名 → 値の字句。宣言順）
 * @param declared       宣言したプロパティの描画の側のチャネル（{@code AnimationSpec.CH_*} の和。読めない値も含む。重ねの文脈の判定が読む）
 * @param defined        値を読めた描画の側のチャネル（{@code AnimationSpec.CH_*} の和。変形は宣言だけで立つ）
 * @param opacity        不透明度（0〜1。{@code defined} に {@code CH_OPACITY} が無ければ意味を持たない）
 * @param color          文字色（ARGB。{@code CH_COLOR} が無ければ意味を持たない）
 * @param bgColor        背景色（ARGB。{@code background} のショートハンドを展開した値。{@code CH_BG_COLOR} が無ければ意味を持たない）
 * @param transforms     変形の 4 つのプロパティ（{@link KeyframeTransforms#TRANSLATE} ほかの位置）の関数の列（null は {@code none}・宣言なし）。
 *                       共有の配列で、書き換えない
 * @param transformsDeclared 宣言した変形のプロパティ（ビット {@code 1 << 位置}）
 * @param marks          名指した要素の値で解くものの印（{@link NamedRules#UNITS} ほか。0 ならこの段がそのまま算出値）。変形の長さの単位と、全ての宣言の
 *                       {@code var()}・{@code currentcolor}。変形のほかの長さは、論理の側が重ねて算出し直すので数えない
 */
public record KeyframeBlock(float percent, EasingFunction easing, Map<String, String> declarations, int declared, int defined, float opacity, int color,
                            int bgColor, TransformList[] transforms, int transformsDeclared, int marks) {

    private static final String[] TRANSFORM_NAMES = {CssProperty.TRANSLATE, CssProperty.ROTATE, CssProperty.SCALE, CssProperty.TRANSFORM};

    /**
     * 宣言 {@code declarations}（確かめた値の字句）の段を、進行度 {@code percent}・緩急 {@code easing}（null は要素の緩急）で作る。描画の側の
     * チャネルの値をここで 1 度だけ読む。
     */
    public static KeyframeBlock of(float percent, EasingFunction easing, Map<String, String> declarations) {
        int declared = 0, marks = 0;
        for (Map.Entry<String, String> d : declarations.entrySet()) {
            declared |= PropertyRegistry.motionChannel(d.getKey());
            marks |= NamedRules.referencesOf(d.getValue());
        }
        int defined = 0;
        float opacity = 1f;
        int color = 0, bgColor = 0;
        TransformList[] transforms = new TransformList[4];
        int transformsDeclared = 0;
        if ((declared & AnimationSpec.CH_TRANSFORM) != 0) {
            defined |= AnimationSpec.CH_TRANSFORM;
            for (int p = 0; p < 4; p++) {
                String text = declarations.get(TRANSFORM_NAMES[p]);
                if (text == null) continue;
                transforms[p] = parseTransform(p, text.trim());
                transformsDeclared |= 1 << p;
                marks |= NamedRules.unitsOf(text);
            }
        }
        if ((declared & AnimationSpec.CH_OPACITY) != 0) {
            float parsed = opacityOf(declarations.get(CssProperty.OPACITY));
            if (!Float.isNaN(parsed)) {
                opacity = parsed;
                defined |= AnimationSpec.CH_OPACITY;
            }
        }
        // transparent（0x00000000）もキーフレームの色として有効
        String colorDecl = (declared & AnimationSpec.CH_COLOR) != 0 ? PropertyRegistry.longhandValue(declarations, CssProperty.COLOR) : null;
        if (colorDecl != null && ColorParser.isColor(colorDecl)) {
            color = ColorParser.parseColor(colorDecl);
            defined |= AnimationSpec.CH_COLOR;
        }
        // background のショートハンドは展開した background-color（画像だけなら初期値の transparent）
        String bgDecl = (declared & AnimationSpec.CH_BG_COLOR) != 0 ? PropertyRegistry.longhandValue(declarations, CssProperty.BACKGROUND_COLOR) : null;
        if (bgDecl != null && ColorParser.isColor(bgDecl)) {
            bgColor = ColorParser.parseColor(bgDecl);
            defined |= AnimationSpec.CH_BG_COLOR;
        }
        return new KeyframeBlock(percent, easing, declarations, declared, defined, opacity, color, bgColor, transforms, transformsDeclared, marks);
    }

    /** 同じ宣言の段を進行度 {@code pct} に置いた写し（{@code 0%, 50% { … }} の複数のセレクタ。値は読み直さない）。 */
    public KeyframeBlock at(float pct) {
        return new KeyframeBlock(pct, easing, declarations, declared, defined, opacity, color, bgColor, transforms, transformsDeclared, marks);
    }

    /** 名指した要素 {@code element} の値で解いた段（解くものが無ければこの段）。変形のほかの長さは論理の側が重ねて算出し直すので、字句のまま。 */
    KeyframeBlock computed(NamedRules element) {
        if (marks == 0) return this;
        Map<String, String> out = new java.util.LinkedHashMap<>(declarations);
        out.replaceAll((property, text) -> element.value(property, text, (PropertyRegistry.motionChannel(property) & AnimationSpec.CH_TRANSFORM) != 0));
        String timing = out.remove(CssProperty.ANIMATION_TIMING_FUNCTION); // var() を含むので、規則を読むときに緩急にできなかった
        MotionList steps = timing != null ? MotionList.easings(timing) : null;
        return of(percent, steps != null ? MotionList.easing(steps, 0) : easing, java.util.Collections.unmodifiableMap(out));
    }

    /**
     * 同じ段か: 進行度・緩急・宣言（順も。後のショートハンドは前のロングハンドを消す）で比べる。ほかの欄は宣言から決まる（BX-370。シートを読み
     * 直したときに、中身の同じ {@code @keyframes} を替わったものと数えない）。
     */
    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof KeyframeBlock b && Float.compare(b.percent, percent) == 0 && Objects.equals(b.easing, easing)
                && List.copyOf(b.declarations.entrySet()).equals(List.copyOf(declarations.entrySet()));
    }

    @Override
    public int hashCode() {
        return Float.hashCode(percent) * 31 + declarations.hashCode();
    }

    /** 変形のプロパティ {@code property}（{@link KeyframeTransforms#TRANSLATE} ほかの位置）を宣言したか。 */
    public boolean declaresTransform(int property) {
        return (transformsDeclared & (1 << property)) != 0;
    }

    /** 変形のプロパティ {@code property} の関数の列（null は {@code none}・宣言なし）。 */
    public TransformList transform(int property) {
        return transforms[property];
    }

    private static TransformList parseTransform(int property, String text) {
        return switch (property) {
            case KeyframeTransforms.TRANSLATE -> TransformList.translate(text);
            case KeyframeTransforms.ROTATE -> TransformList.rotate(text);
            case KeyframeTransforms.SCALE -> TransformList.scale(text);
            default -> TransformList.parse(text);
        };
    }

    /** キーフレームの {@code opacity}（数か割合。0〜1 に収める）。読めなければ NaN。 */
    static float opacityOf(String value) {
        if (value == null) return Float.NaN;
        float v = (float) NumericValues.ratio(value);
        return Float.isNaN(v) ? v : Math.clamp(v, 0f, 1f);
    }
}
