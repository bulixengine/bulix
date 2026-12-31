package io.github.bulixengine.core.l2_document.css.value;

import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.syntax.CssWords;
import io.github.bulixengine.core.l2_document.css.syntax.ParsedValue;
import io.github.bulixengine.core.l2_document.css.value.LengthResolver.CompiledLength;

import java.util.List;
import java.util.Locale;

/**
 * 角の半径のロングハンド（{@code border-top-left-radius} ほか。{@code <length-percentage [0,∞]>{1,2}}。CSS Backgrounds 3 §5.1）を、横と縦の
 * 長さ（{@code calc()} も 1 つの値）に 1 回だけ読んだ値（BX-323B ②）。1 語の角は横と縦が同じ。横の % は箱の幅、縦の % は箱の高さが基準。
 *
 * <p>何が壊れていたか: 以前は算出値の文字列のまま持ち、スタイルを解き直すたびに（リサイズでは毎フレーム全ての角丸の箱で）% と
 * ビューポートの単位を探して字句へ分け、半径を読み直していた（プロセスで共有した字句の表の最大の読み手）。</p>
 */
public final class CornerRadius {

    private final String text;
    private final CompiledLength x;
    private final CompiledLength y;
    /** 半径が箱の寸法とビューポートに依らない（%・ビューポートの単位を式の中にも含まない）か。 */
    private final boolean fixed;

    private CornerRadius(String text, CompiledLength x, CompiledLength y, boolean fixed) {
        this.text = text;
        this.x = x;
        this.y = y;
        this.fixed = fixed;
    }

    /** 値を読む。null は null。 */
    public static CornerRadius parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    public static CornerRadius parse(String value, List<ComponentValue> values) {
        if (value == null) return null;
        return of(value, CssSyntax.trim(CssSyntax.valuesOf(value, values)));
    }

    /** 読んだ値 {@code values}（前後の空白を除いた 1〜2 語）から。{@code text} は算出値の書き方。 */
    static CornerRadius of(String text, List<ComponentValue> values) {
        List<List<ComponentValue>> words = CssSyntax.splitOnWhitespace(values);
        if (words.isEmpty()) return new CornerRadius(text, CompiledLength.ZERO, CompiledLength.ZERO, true);
        CompiledLength x = length(words.getFirst());
        CompiledLength y = words.size() > 1 ? length(words.get(1)) : x;
        return new CornerRadius(text, x, y, fixed(x) && fixed(y));
    }

    /**
     * {@code border-radius} の値（{@code 10px 20px / 5px} など）を角ごとのロングハンドの値に分ける（左上・右上・右下・左下の順）。解けなければ null。
     */
    public static ParsedValue[] corners(ParsedValue value) {
        List<List<ComponentValue>> words = CssWords.wordsWithSlash(value.values());
        int slash = -1;
        for (int i = 0; i < words.size(); i++) {
            if (!CssWords.isDelim(words.get(i), '/')) continue;
            if (slash >= 0) return null;
            slash = i;
        }
        List<List<ComponentValue>> horizontal = slash < 0 ? words : words.subList(0, slash);
        List<List<ComponentValue>> vertical = slash < 0 ? horizontal : words.subList(slash + 1, words.size());
        for (List<List<ComponentValue>> axis : List.of(horizontal, vertical)) {
            for (List<ComponentValue> w : axis) if (!isRadius(w)) return null;
        }
        ParsedValue[] h = CssWords.fourSides(horizontal);
        ParsedValue[] v = CssWords.fourSides(vertical);
        if (h == null || v == null) return null;
        for (int i = 0; i < 4; i++) if (!h[i].text().equals(v[i].text())) h[i] = CssWords.join(List.of(h[i], v[i]));
        return h;
    }

    /** 半径の語: 負でない数・寸法・割合か、数式の関数（文法の照合の前に展開器だけで呼ばれる経路の、最低限の確かめ）。 */
    private static boolean isRadius(List<ComponentValue> word) {
        if (word.size() != 1) return false;
        if (word.getFirst() instanceof CssSyntax.Function f) {
            String name = f.name().toLowerCase(Locale.ROOT);
            return name.equals("calc") || name.equals("min") || name.equals("max") || name.equals("clamp");
        }
        CssSyntax.Token t = CssSyntax.tokenOf(word.getFirst());
        return t != null && (t.type() == CssSyntax.Type.NUMBER || t.type() == CssSyntax.Type.DIMENSION || t.type() == CssSyntax.Type.PERCENTAGE)
                && !t.raw().startsWith("-");
    }

    /**
     * {@code border-radius} のショートハンドの形を 1 回だけ角ごとに読んだ半径。{@code clip-path: inset(... round ...)} の算出値が持ち
     * （{@link ClipPath}。BX-323A）、箱の寸法が分かったときに {@link #resolve} で解く。読めない値は全部 0。
     */
    static final class Radii {
        private final CornerRadius[] corners = new CornerRadius[4];

        Radii(List<ComponentValue> borderRadius) {
            ParsedValue[] v = corners(ParsedValue.of(borderRadius));
            if (v != null) for (int i = 0; i < 4; i++) corners[i] = of(v[i].text(), CssSyntax.trim(v[i].values()));
        }

        /**
         * 矩形 {@code w × h} の四隅の楕円の半径 {@code {rx0..rx3, ry0..ry3}}（辺に収まるよう縮める）。割合は基準の箱 {@code baseW × baseH} に対して。
         */
        float[] resolve(float w, float h, float baseW, float baseH) {
            return radii(corners, w, h, baseW, baseH);
        }
    }

    /** 四隅 {@code corners}（null は 0）の半径 {@code {rx0..rx3, ry0..ry3}}。割合は {@code baseW × baseH} に対して解き、矩形 {@code w × h} に収める。 */
    public static float[] radii(CornerRadius[] corners, float w, float h, float baseW, float baseH) {
        float[] out = new float[8];
        for (int i = 0; i < 4; i++) {
            CornerRadius c = corners[i];
            if (c == null) continue;
            float rx = c.x(baseW);
            float ry = c.y(baseH);
            if (rx <= 0 || ry <= 0) rx = ry = 0;
            out[i] = rx;
            out[4 + i] = ry;
        }
        float f = fit(out, w, h);
        if (f < 1f) for (int i = 0; i < 8; i++) out[i] *= f;
        return out;
    }

    /** 隣り合う角の半径の和が辺を越えないように、全部の半径に掛ける倍率（CSS Backgrounds 3 §5.5。収まるなら 1）。 */
    public static float fit(float[] r, float w, float h) {
        float f = 1f;
        if (r[0] + r[1] > w) f = Math.min(f, w / (r[0] + r[1]));
        if (r[3] + r[2] > w) f = Math.min(f, w / (r[3] + r[2]));
        if (r[4] + r[7] > h) f = Math.min(f, h / (r[4] + r[7]));
        if (r[5] + r[6] > h) f = Math.min(f, h / (r[5] + r[6]));
        return f;
    }

    private static CompiledLength length(List<ComponentValue> word) {
        return LengthResolver.compile(CssSyntax.serialize(word), word);
    }

    private static boolean fixed(CompiledLength l) {
        return switch (l.unit()) {
            case PIXELS, NONE -> true;
            case EXPRESSION -> l.raw().indexOf('%') < 0;
            default -> false;
        };
    }

    /** 横の半径（px。% は箱の幅 {@code w}）。 */
    float x(float w) {
        return x.resolve(w);
    }

    /** 縦の半径（px。% は箱の高さ {@code h}）。 */
    float y(float h) {
        return y.resolve(h);
    }

    /** 半径が箱の寸法とビューポートに依らないか（字の大きさには依ってよい）。 */
    public boolean fixed() {
        return fixed;
    }

    /** 算出値の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof CornerRadius c && text.equals(c.text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    @Override
    public String toString() {
        return text;
    }
}
