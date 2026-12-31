package io.github.bulixengine.core.l4_paint.paint_item.layer_effect;

/**
 * {@code mix-blend-mode} の合成の種類（Compositing and Blending 1 §10）。
 *
 * <p>層の合成シェーダー（{@code LayerCompositor}）の {@code blendMode} は {@link #ordinal()} と同じ番号。CPU の画素の式は
 * {@code PixelBlend}（整数の事前乗算。BX-302）、仕様の浮動小数点の式はテストの {@code BlendFormula} が持つ。
 */
public enum BlendMode {
    // 順序はシェーダーの番号と同じ（変えるときはシェーダーも）
    NORMAL, MULTIPLY, SCREEN, OVERLAY, DARKEN, LIGHTEN, COLOR_DODGE, COLOR_BURN, HARD_LIGHT, SOFT_LIGHT,
    DIFFERENCE, EXCLUSION, HUE, SATURATION, COLOR, LUMINOSITY, PLUS_LIGHTER;

    /** {@code mix-blend-mode} の算出の値から（{@code null} は {@link #NORMAL}）。 */
    public static BlendMode of(io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.MixBlendMode mode) {
        return mode == null ? NORMAL : BY_KEYWORD[mode.ordinal()]; // 描くたびに引くので字句を組まない
    }

    /** {@code mix-blend-mode} の列挙の序数 → 合成の種類（合成で描けない {@code plus-darker} は {@link #NORMAL}）。 */
    private static final BlendMode[] BY_KEYWORD;

    static {
        var keywords = io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.MixBlendMode.values();
        BY_KEYWORD = new BlendMode[keywords.length];
        for (var k : keywords) {
            BY_KEYWORD[k.ordinal()] = NORMAL;
            for (BlendMode m : values()) if (m.name().equals(k.name())) BY_KEYWORD[k.ordinal()] = m; // 同じ名前の種類（plus-darker は無い）
        }
    }
}
