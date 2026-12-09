package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.model.TextProps;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.text.model.FontStyle;

/** 描く項目（L5）に載っている指定から {@link FontStyle}（L2）を作る。書体規則（L2）が描く項目を知らなくて済むよう、ここに置く。 */
public final class ItemFonts {
    private ItemFonts() {}

    /** 描画要素に載っている指定から、測定と同じ {@link FontStyle} を作る。 */
    public static FontStyle fontStyleFor(PaintItem el, float fontSizePx) {
        TextProps p = el.textProps();
        return (p != null ? p : TextProps.DEFAULT).fontStyle(fontSizePx); // features: kern=0 なら詰めない（FontStyle の構築子が読む）
    }
}
