package io.github.bulixengine.core.l4_paint.box_painting.image_placement;

import io.github.bulixengine.core.l4_paint.paint_item.TextProps;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;

/** 描く項目（L4）に載っている指定から {@link FontStyle}（L1）を作る。書体規則（L1）が描く項目を知らなくて済むよう、ここに置く。 */
public final class ItemFonts {
    private ItemFonts() {}

    /** 描画要素に載っている指定から、測定と同じ {@link FontStyle} を作る。 */
    public static FontStyle fontStyleFor(PaintItem el, float fontSizePx) {
        TextProps p = el.textProps();
        return (p != null ? p : TextProps.DEFAULT).fontStyle(fontSizePx); // features: kern=0 なら詰めない（FontStyle の構築子が読む）
    }
}
