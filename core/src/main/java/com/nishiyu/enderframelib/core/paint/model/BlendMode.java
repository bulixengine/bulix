package com.nishiyu.enderframelib.core.paint.model;

import java.util.Locale;

/**
 * {@code mix-blend-mode} の合成の種類（Compositing and Blending 1 §10）。
 *
 * <p>層の合成シェーダー（{@code LayerCompositor}）の {@code blendMode} は {@link #ordinal()} と同じ番号。CPU の画素の式は
 * {@code PixelBlend}（整数の事前乗算。M3g-4）、仕様の浮動小数点の式はテストの {@code BlendFormula} が持つ。
 */
public enum BlendMode {
    // 順序はシェーダーの番号と同じ（変えるときはシェーダーも）
    NORMAL, MULTIPLY, SCREEN, OVERLAY, DARKEN, LIGHTEN, COLOR_DODGE, COLOR_BURN, HARD_LIGHT, SOFT_LIGHT,
    DIFFERENCE, EXCLUSION, HUE, SATURATION, COLOR, LUMINOSITY, PLUS_LIGHTER;

    public String cssName() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** CSS のキーワードから。知らない値・{@code null} は {@link #NORMAL}。 */
    public static BlendMode fromCss(String keyword) {
        if (keyword == null) return NORMAL;
        String k = keyword.trim().toLowerCase(Locale.ROOT);
        for (BlendMode m : values()) {
            if (m.cssName().equals(k)) return m;
        }
        return NORMAL;
    }
}
