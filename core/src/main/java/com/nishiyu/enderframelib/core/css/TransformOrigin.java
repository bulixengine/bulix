package com.nishiyu.enderframelib.core.css;

import java.util.List;
import java.util.Locale;

/**
 * {@code transform-origin} の算出値（CSS Transforms 1 §6）。横と縦の {@code <length-percentage>} を持ち、キーワードは割合に直す
 * （{@code left}・{@code top} は 0%、{@code center} は 50%、{@code right}・{@code bottom} は 100%）。3 つ目の値（z）は読まない
 * （2D の変形だけを描く）。キーワードは自分の軸に付く: 1 語の {@code top}・{@code bottom} は縦で横は {@code center}、2 語は縦のキーワードが
 * 先でも（{@code top left}）横・縦に読む。
 *
 * <p>何が壊れていたか（M8-8 ④）: 以前は文字列のまま持ち、描画が箱を描くたびに {@code 0}・{@code px}・{@code em}・{@code rem} だけの写しの
 * 単位の表で読み直していた（§1.5 ⑦）。{@code calc()}・{@code vw}・{@code pt} の原点は中心になった。字句はスタイルを組むときに 1 回
 * だけ、単位は {@code CssUnits}・式は {@code CssMath} で読む。</p>
 *
 * @param text 算出値の書き方（{@link #cssText()}）
 * @param x    横の位置（% は箱の幅に対して）
 * @param y    縦の位置（% は箱の高さに対して）
 */
public record TransformOrigin(String text, LengthResolver.CompiledLength x, LengthResolver.CompiledLength y) {

    private static final LengthResolver.CompiledLength START = percent(0), CENTER = percent(50), END = percent(100);

    private static LengthResolver.CompiledLength percent(float p) {
        return new LengthResolver.CompiledLength(LengthResolver.Unit.PERCENT, p, p + "%");
    }

    /** 字句を読む。空・読めない語は中心（{@code null} の値は null）。 */
    public static TransformOrigin parse(String value) {
        if (value == null) return null;
        List<List<CssSyntax.ComponentValue>> parts = CssSyntax.splitOnWhitespace(CssSyntax.parseComponentValues(value));
        String text = value.trim();
        if (parts.isEmpty()) return new TransformOrigin(text, CENTER, CENTER);
        List<CssSyntax.ComponentValue> a = parts.get(0);
        if (parts.size() == 1) {
            return vertical(a) ? new TransformOrigin(text, CENTER, position(a)) : new TransformOrigin(text, position(a), CENTER);
        }
        List<CssSyntax.ComponentValue> b = parts.get(1);
        if (vertical(a) || horizontal(b)) { // 縦・横の順に書かれた 2 語（top left・center left）
            List<CssSyntax.ComponentValue> t = a;
            a = b;
            b = t;
        }
        return new TransformOrigin(text, position(a), position(b));
    }

    private static String keyword(List<CssSyntax.ComponentValue> part) {
        CssSyntax.Token t = part.size() == 1 ? CssSyntax.tokenOf(part.getFirst()) : null;
        return t != null && t.type() == CssSyntax.Type.IDENT ? t.value().toLowerCase(Locale.ROOT) : null;
    }

    private static boolean vertical(List<CssSyntax.ComponentValue> part) {
        String k = keyword(part);
        return "top".equals(k) || "bottom".equals(k);
    }

    private static boolean horizontal(List<CssSyntax.ComponentValue> part) {
        String k = keyword(part);
        return "left".equals(k) || "right".equals(k);
    }

    /** 1 語の位置。読めない語は中心。 */
    private static LengthResolver.CompiledLength position(List<CssSyntax.ComponentValue> part) {
        String k = keyword(part);
        if (k != null) {
            return switch (k) {
                case "left", "top" -> START;
                case "right", "bottom" -> END;
                default -> CENTER;
            };
        }
        LengthResolver.CompiledLength c = LengthResolver.compile(CssSyntax.serialize(part), part);
        return c.unit() == LengthResolver.Unit.NONE ? CENTER : c;
    }

    /**
     * 箱の幅 {@code width}・高さ {@code height} に対する割合 {@code {x, y}}。長さは寸法で割り、寸法が 0 なら 0。
     * {@code vw}・{@code vh} はビューポート、字の大きさは算出で解いた残りの式のため。
     */
    public float[] fractions(float width, float height, float vw, float vh, float fontPx, float rootFontPx) {
        return new float[]{fraction(x, width, vw, vh, fontPx, rootFontPx), fraction(y, height, vw, vh, fontPx, rootFontPx)};
    }

    private static float fraction(LengthResolver.CompiledLength c, float size, float vw, float vh, float fontPx, float rootFontPx) {
        if (c.unit() == LengthResolver.Unit.PERCENT) return c.value() / 100f;
        return size > 0 ? c.resolve(size, vw, vh, fontPx, rootFontPx) / size : 0f;
    }

    /** 算出値の書き方（宣言の書き方のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい（読んだ式の木は比べない）。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof TransformOrigin t && t.text.equals(text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }
}
