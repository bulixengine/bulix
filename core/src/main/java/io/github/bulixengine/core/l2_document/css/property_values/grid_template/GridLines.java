package io.github.bulixengine.core.l2_document.css.property_values.grid_template;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssMath;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import java.util.ArrayList;
import java.util.List;

/**
 * グリッドの線の指定の算出値（CSS Grid 2 §8.3）: {@code grid-row-start} ほかのロングハンドは 1 本、{@code grid-row}・{@code grid-column}
 * は {@code /} で区切った 2 本まで、{@code grid-area} は 4 本まで（BX-310 ①）。
 *
 * <p>何が壊れていたか: 以前は文字列のまま持ち、グリッドを組むたびにレイアウトが {@code /} と空白で切り、{@code Integer.parseInt} を試して
 * 失敗した語を名前にしていた（決定 DB。§1.4 ①）。字句はスタイルを組むときに 1 回だけ読む。</p>
 *
 * @param text  算出値の書き方（{@link #cssText()}）
 * @param lines {@code /} で区切った線（1〜4 本）
 */
public record GridLines(String text, List<Line> lines) {

    /**
     * 1 本の線: {@code auto}・番号（0 は無い）・名前（無ければ null）・{@code span} の数（{@code span} でなければ 0）。
     *
     * @param number 線の番号（負は明示的なグリッドの末尾から。0 は番号なし）
     * @param name   線の名前（{@code <custom-ident>}。無ければ null）
     * @param span   {@code span} の数（{@code span} でなければ 0）
     */
    public record Line(int number, String name, int span) {
        public static final Line AUTO = new Line(0, null, 0);

        /** {@code auto}（番号・名前・{@code span} のどれも無い）か。 */
        public boolean auto() {
            return number == 0 && name == null && span == 0;
        }

        /** 名前だけの線（{@code <custom-ident>}）か。 */
        public boolean ident() {
            return name != null && number == 0 && span == 0;
        }
    }

    /** 字句を読む。読めない値は null（初期値の auto）。 */
    public static GridLines parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    public static GridLines parse(String value, List<CssSyntax.ComponentValue> values) {
        if (value == null) return null;
        values = CssSyntax.trim(CssSyntax.valuesOf(value, values));
        List<Line> lines = new ArrayList<>(2);
        int from = 0;
        for (int i = 0; i <= values.size(); i++) {
            if (i < values.size() && !(CssSyntax.tokenOf(values.get(i)) instanceof CssSyntax.Token t && t.isDelim('/'))) continue;
            Line l = line(CssSyntax.trim(values.subList(from, i)));
            if (l == null || lines.size() == 4) return null;
            lines.add(l);
            from = i + 1;
        }
        boolean math = false;
        for (CssSyntax.ComponentValue v : values) math |= v instanceof CssSyntax.Function;
        return new GridLines(math ? serialize(lines) : value.trim(), List.copyOf(lines));
    }

    /** 式を解いた線の書き方（{@code calc(1.1) a} は {@code 1 a}、{@code span calc(-1)} は {@code span 1}。CSSOM の算出値）。 */
    private static String serialize(List<Line> lines) {
        StringBuilder sb = new StringBuilder();
        for (Line l : lines) {
            if (!sb.isEmpty()) sb.append(" / ");
            if (l.auto()) {
                sb.append("auto");
                continue;
            }
            StringBuilder one = new StringBuilder();
            if (l.span() > 0) one.append("span ").append(l.span());
            else if (l.number() != 0) one.append(l.number());
            if (l.name() != null) one.append(one.isEmpty() ? "" : " ").append(l.name());
            sb.append(one);
        }
        return sb.toString();
    }

    private static Line line(List<CssSyntax.ComponentValue> values) {
        boolean span = false;
        int number = 0;
        String name = null;
        for (CssSyntax.ComponentValue v : values) {
            if (CssSyntax.isWhitespace(v)) continue;
            if (v instanceof CssSyntax.Function f && CssMath.isMathFunction(f.name())) { // 整数の式は最も近い整数へ丸める（CSS Values 4 §10.9）
                LengthResolver.Quantity q = CssMath.evaluate(f, CssMath.Env.PERCENT_AS_IS);
                if (q == null || q.dimension() != LengthResolver.Dimension.NUMBER || Double.isNaN(q.value())) return null;
                number = (int) Math.max(-10000, Math.min(10000, Math.round(q.value())));
                continue;
            }
            CssSyntax.Token t = CssSyntax.tokenOf(v);
            if (t == null) return null;
            if (t.isIdent("span")) {
                span = true;
            } else if (t.isIdent("auto")) {
                if (values.size() != 1) return null;
                return Line.AUTO;
            } else if (t.type() == CssSyntax.Type.NUMBER && t.flag()) {
                number = (int) Math.max(-10000, Math.min(10000, t.number()));
            } else if (t.type() == CssSyntax.Type.IDENT) {
                name = t.value();
            } else {
                return null;
            }
        }
        if (span) return new Line(0, name, Math.max(1, number != 0 ? number : 1));
        return number == 0 && name == null ? Line.AUTO : new Line(number, name, 0);
    }

    /** {@code i} 本目の線（無ければ null）。 */
    public Line at(int i) {
        return i < lines.size() ? lines.get(i) : null;
    }

    /** 算出値の書き方（宣言の書き方のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof GridLines g && g.text.equals(text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }
}
