package com.nishiyu.enderframelib.core.paint.model;

import com.nishiyu.enderframelib.core.text.model.BitmapFontFace;

/**
 * 生成器が描画命令の語へ書くメタの入力（箱ごとに作り、層の命令が共有する。{@code MetaWords} が語に詰める）。描画側はオブジェクトとして読まない
 * （描く項目は語から写す {@code OpItem}）。付帯情報（親の錨・影の形・グラデーション・遷移など）は持たず、生成器が命令を足すときに
 * 部品の付帯情報から語へ直接書く（M3b-4.30d で {@code RenderHints} を消した）。
 */
public record RenderMeta(
        ClipRect clipRect,
        Corners borderRadii,
        CircleBorderSpec circleBorder,
        float fontHeight,
        float baseline,
        float lineHeight,
        float originX,
        float originY,
        int itemCount,
        boolean interactiveState,
        RoundedBorderSpec roundedBorder
) {

    public RenderMeta(ClipRect clipRect, Corners borderRadii, CircleBorderSpec circleBorder,
                      float fontHeight, float baseline, float lineHeight,
                      float originX, float originY, int itemCount, boolean interactiveState) {
        this(clipRect, borderRadii, circleBorder, fontHeight, baseline, lineHeight,
                originX, originY, itemCount, interactiveState, null);
    }

    /**
     * 行の情報を持たない要素（テキスト以外）のための短縮形。
     */
    public RenderMeta(ClipRect clipRect, Corners borderRadii, CircleBorderSpec circleBorder,
                      float fontHeight, float originX, float originY, int itemCount, boolean interactiveState) {
        this(clipRect, borderRadii, circleBorder, fontHeight, 0.0f, 0.0f,
                originX, originY, itemCount, interactiveState);
    }

    public static final RenderMeta EMPTY = new RenderMeta(null, null, null, 16.0f, 0.5f, 0.5f, 1, false);

    public RenderMeta withClip(ClipRect newClip) {
        if (java.util.Objects.equals(clipRect, newClip)) return this;
        return new RenderMeta(newClip, borderRadii, circleBorder, fontHeight, baseline, lineHeight,
                originX, originY, itemCount, interactiveState, roundedBorder);
    }

    /**
     * 素のサイズからのフォントの倍率。
     */
    public float textScale() {
        return fontHeight / BitmapFontFace.MC_UNITS_PER_EM;
    }

    /** 行送り（px）。レイアウトが解決していなければ {@code line-height: normal} 相当。 */
    public float resolvedLineHeight() {
        if (lineHeight > 0) return lineHeight;
        return fontHeight * (1.0f + BitmapFontFace.MC_LINE_GAP_RATIO);
    }

    public boolean hasClip() {
        return clipRect != null;
    }

    public boolean hasBorderRadii() {
        return borderRadii != null && borderRadii.hasRadius();
    }
}
