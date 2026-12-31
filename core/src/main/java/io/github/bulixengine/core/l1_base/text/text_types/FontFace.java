package io.github.bulixengine.core.l1_base.text.text_types;


/**
 * 測定と描画が共有する書体のモデル。
 *
 * 部分文字列の幅の合計が一致しなかった（折り返し位置が描画とずれる原因）。
 *
 * 実装は丸めない。丸めるのは描画の最終段だけ。
 */
public interface FontFace {

    /** テキストの送り幅（px）。字送りを含む。 */
    float advance(String text, FontStyle style);

    /**
     * {@code text} の {@code [start, end)} の送り幅（{@code advance(text.substring(start, end), style)} と同じ値）。行を組む側が語を
     * 測る口で、実装は部分文字列を作らずに覚えた値を引いてよい（BX-336）。
     */
    default float advance(String text, int start, int end, FontStyle style) {
        return advance(start == 0 && end == text.length() ? text : text.substring(start, end), style);
    }

    /**
     * 縦書きで正立させる字を縦に並べた送り（px。BX-307。字送りを含む）。既定は字ごとに ascent + descent（縦の計量を持たない書体の
     * 代わりの値。Blink と同じ）。
     */
    default float verticalAdvance(String text, FontStyle style) {
        if (text == null || text.isEmpty()) return 0;
        int n = text.codePointCount(0, text.length());
        return n * (ascent(style) + descent(style) + style.letterSpacingPx());
    }

    /**
     * 正立させた先頭の 1 字の縦の原点（px。BX-307）: 縦の送りの上端からベースラインまでの距離（書体の {@code VORG}・{@code vmtx}）。書体が縦の
     * 計量を持たなければ字の箱（ascent + descent）を縦の送りの中央に寄せた位置（{@link #centeredVerticalOrigin}。描画は書体が決めたこの値を
     * 読むだけ。BX-330 ⑤）。
     */
    default float verticalOrigin(String text, FontStyle style) {
        return centeredVerticalOrigin(text, style);
    }

    /** 縦の計量の無い字の縦の原点: 字の箱を先頭の字の縦の送りの中央に寄せる（Blink の縦の計量の無い書体と同じ）。 */
    default float centeredVerticalOrigin(String text, FontStyle style) {
        if (text == null || text.isEmpty()) return 0f;
        String first = text.substring(0, Character.charCount(text.codePointAt(0)));
        return (verticalAdvance(first, style) + ascent(style) - descent(style)) / 2f;
    }

    /** ベースラインから上の高さ（px）。 */
    float ascent(FontStyle style);

    /**
     * 最初の書体（代替の前）が字 {@code cp} を持つか（{@code hyphenate-character: auto} が U+2010 と U+002D を選ぶ。BX-308 ②）。既定は持つ。
     */
    default boolean primaryHasGlyph(int cp, FontStyle style) {
        return true;
    }

    /** ベースラインから下の高さ（px）。 */
    float descent(FontStyle style);

    /** 行と行の間に入る余白（px）。{@code line-height: normal} はこれを含む。 */
    float lineGap(FontStyle style);

    /**
     * x ハイト（px）。{@code vertical-align: middle} の基準。
     * 既定は ascent の 5/7 で、Minecraft のフォント（ascent 7 / 小文字の高さ 5）と一致する。
     */
    default float xHeight(FontStyle style) {
        return ascent(style) * (5f / 7f);
    }

    /** 文字数（コードポイント単位）。省略位置とキャレット位置の決定に使う。 */
    default int glyphCount(String text) {
        return text == null || text.isEmpty() ? 0 : text.codePointCount(0, text.length());
    }

    /**
     * {@code line-height: normal} の文字の並びが代替書体の字を含むとき、使った書体ごとの（半分の行間を足した）ascent と descent の最大
     * （px。{@code [0]} が上、{@code [1]} が下。CSS Inline 3 §5.2: normal の行の高さは使った書体の全てを含む）。第 1 書体だけなら null。
     */
    default float[] usedFontExtents(String text, FontStyle style) {
        return null;
    }

    /** {@code line-height: normal} が予約する 1 行の高さ（px）。 */
    default float normalLineHeight(FontStyle style) {
        return io.github.bulixengine.core.l1_base.primitives.LayoutUnit.snap(ascent(style) + descent(style) + lineGap(style));
    }

    /**
     * 先頭から {@code maxWidth} に収まる最長の部分文字列の長さ（char 単位）。
     * 戻り値は必ずコードポイント境界なので、そのまま {@code substring} に渡せる。
     */
    default int fitChars(String text, FontStyle style, float maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0) return 0;
        float used = 0;
        int i = 0;
        while (i < text.length()) {
            int next = text.offsetByCodePoints(i, 1);
            float w = advance(text.substring(i, next), style);
            if (used + w > maxWidth) return i;
            used += w;
            i = next;
        }
        return text.length();
    }

    /** ヘッドレステストと Minecraft 不在時のための実装。 */
    FontFace FALLBACK = new BitmapFontFace() {
        @Override
        protected float naturalAdvance(String text, boolean bold) {
            if (text == null || text.isEmpty()) return 0;
            int width = 0;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (ZeroWidth.is(c)) continue; // &shy;・ZWSP・書式文字は幅 0（描画と同じ判定。BX-308 ②）
                if (c == 'l' || c == 'i' || c == '!' || c == '.' || c == ':' || c == '|') width += 3;
                else if (c == ' ') width += 4;
                else if (c <= 0x00FF) width += 7;
                else width += 12;
            }
            if (bold) width += text.length(); // 太字は少し広く
            return width;
        }
    };

}
