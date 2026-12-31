package io.github.bulixengine.core.l4_paint.paint_item;

import io.github.bulixengine.core.l1_base.text.text_types.BitmapFontFace;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.CircleBorderSpec;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipRect;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.Corners;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.RoundedBorderSpec;

/**
 * 生成器が描画命令の語へ書くメタの入力（箱ごとに作り、層の命令が共有する。{@code MetaWords} が語に詰める）。描画側はオブジェクトとして読まない
 * （描く項目は語から写す {@code OpItem}）。描くときに読む値だけを持つ: 命令は層の鍵の中身として前回と比べるので、描かない値を載せると、見た目の
 * 同じ描き直しが起きる（操作できる箱か・{@code pointer-events} は当たり判定が層から答える。BX-399E で外した）。付帯情報（親の錨・影の形・グラデーション・遷移など）は持たず、生成器が命令を足すときに
 * 部品の付帯情報から語へ直接書く（BX-209D で {@code RenderHints} を消した）。
 */
public record RenderMeta(
        ClipRect clipRect,
        Corners borderRadii,
        CircleBorderSpec circleBorder,
        float fontHeight,
        float baseline,
        float originX,
        float originY,
        RoundedBorderSpec roundedBorder
) {

    /**
     * 行の情報を持たない要素（テキスト以外）のための短縮形。
     */
    public RenderMeta(ClipRect clipRect, Corners borderRadii, CircleBorderSpec circleBorder,
                      float fontHeight, float originX, float originY) {
        this(clipRect, borderRadii, circleBorder, fontHeight, 0.0f, originX, originY, null);
    }

    public static final RenderMeta EMPTY = new RenderMeta(null, null, null, 16.0f, 0.5f, 0.5f);

    /**
     * ベースライン（項目の上端から）を {@code b} にした写し。{@code b} が NaN なら自分（記録が無い。描画は字の上端を項目の上端に置く）。
     */
    public RenderMeta withBaseline(float b) {
        if (Float.isNaN(b) || b == baseline) return this;
        return new RenderMeta(clipRect, borderRadii, circleBorder, fontHeight, b, originX, originY, roundedBorder);
    }

    /**
     * 素のサイズからのフォントの倍率。
     */
    public float textScale() {
        return fontHeight / BitmapFontFace.DEFAULT_UNITS_PER_EM;
    }
}
