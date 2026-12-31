package io.github.bulixengine.core.l1_base.raster.canvas_2d;

import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;

/**
 * {@link CanvasRenderingContext2D} の書体（{@code font} の一括指定を解いた値）。{@code <canvas>} の字句は CSS の側が解いて渡し
 * （{@code core.l2_document.css.style_derivation.FontShorthand}）、SVG の描き手は自分の値から作る。ここでは CSS を読まない。
 *
 * <p>何が壊れていたか: 以前は字句のまま持ち、描く・測るたびに canvas だけの単位の表で読み直した。SVG の描き手も、解いた値を字句に組み立てて
 * 読み直させていたので、読めない太さ（{@code 450}）があると大きさと書体名ごと捨てられた。</p>
 *
 * @param cssText 書き出し（{@code font} の読み出し）
 * @param sizePx  字の大きさ（px。正）
 * @param weight  太さ（1〜1000）
 * @param family  書体名の並び
 */
public record CanvasFont(String cssText, float sizePx, int weight, boolean italic, String family) {

    /** 初期値（HTML §4.12.5.1.4）。 */
    public static final CanvasFont DEFAULT = of(10, FontStyle.NORMAL_WEIGHT, false, "sans-serif");

    /** 解いた値の書体（書き出しは値から作る）。 */
    public static CanvasFont of(float sizePx, int weight, boolean italic, String family) {
        String size = sizePx == Math.rint(sizePx) ? Integer.toString((int) sizePx) : Float.toString(sizePx);
        return new CanvasFont((italic ? "italic " : "") + (weight != FontStyle.NORMAL_WEIGHT ? weight + " " : "") + size + "px " + family,
                sizePx, weight, italic, family);
    }

    /** 大きさを {@code px} にした書体の指定。 */
    FontStyle style(float px) {
        return new FontStyle(px, weight >= 600, italic, 0, weight, true);
    }
}
