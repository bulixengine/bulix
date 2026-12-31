package io.github.bulixengine.core.l1_base.text.text_types;

/**
 * 送り幅を持たず描かない字（制御文字・{@code &shy;}・ZWSP/ZWNJ/ZWJ・双方向の書式文字・単語結合子ほか・BOM）。書体の幅の計算
 * （{@code OutlineFontFace}）と描画（{@code TextRaster}・{@code CanvasText}）が同じこの 1 つの判定で飛ばす（BX-308 ②。以前は描画が空白と
 * 双方向の書式文字だけを飛ばし、幅 0 で測った {@code &shy;} の字形〔書体によってはハイフンの形〕を描いていた）。Chrome も幅 0 で描かない。
 */
public final class ZeroWidth {
    private ZeroWidth() { }

    /** 送り幅を持たず描かない字か。 */
    public static boolean is(int cp) {
        return cp < 0x20 || (cp >= 0x7F && cp < 0xA0) || cp == 0x00AD || cp == 0x061C
                || (cp >= 0x200B && cp <= 0x200F) || (cp >= 0x2028 && cp <= 0x202E) || (cp >= 0x2060 && cp <= 0x2064)
                || (cp >= 0x2066 && cp <= 0x2069) || cp == 0xFEFF;
    }
}
