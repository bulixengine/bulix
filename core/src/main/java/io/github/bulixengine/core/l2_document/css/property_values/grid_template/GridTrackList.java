package io.github.bulixengine.core.l2_document.css.property_values.grid_template;

import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssMath;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.NumericValues;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code grid-template-columns}・{@code grid-template-rows}・{@code grid-auto-columns}・{@code grid-auto-rows} の算出値（CSS Grid 2
 * §7.2・§7.6。BX-310 ①）: トラックの並び（線の名前・トラックの寸法の関数・{@code repeat()}）か、{@code subgrid} の線の名前の並び。
 *
 * <p>何が壊れていたか: 以前は文字列のまま持ち、グリッドを組むたびにレイアウトが空白・括弧で切り、{@code Integer.parseInt}・
 * {@code LengthResolver.parseDim} で読み直していた（決定 DB。§1.4 ①）。サブグリッドの線の名前は正規表現で読んでいた。不定の空間の
 * {@code calc()} の % は {@code calc} で始まるかの文字の照合で見落とし、0 を基準に解いていた（§7.2.1 では auto）。字句はスタイルを
 * 組むときに 1 回だけ読み、長さは {@link LengthResolver.CompiledLength} にしておく（ビューポートの単位と式・% はレイアウトで解く）。</p>
 *
 * @param text    算出値の書き方（{@link #cssText()}）
 * @param subgrid {@code subgrid} か（{@code entries} は線の名前の並び: {@link Names} と、{@link Repeat} の中の {@link Names}）
 * @param entries 並びの項（{@code none}・{@code masonry} は空）
 */
public record GridTrackList(String text, boolean subgrid, List<Entry> entries) {

    /** 並びの 1 項。 */
    public sealed interface Entry permits Names, Track, Repeat { }

    /** 線の名前 {@code [a b]}。 */
    public record Names(List<String> names) implements Entry { }

    /**
     * 1 本のトラックの寸法の関数（min と max。{@code fr} は max にだけ置く。{@code fit-content()} と {@code <flex>} の単独の指定は min が
     * auto）。
     */
    public record Track(Size min, Size max) implements Entry {
        static final Track AUTO = new Track(Size.AUTO, Size.AUTO);
    }

    /**
     * {@code repeat()}。{@code count} は繰り返す数（{@code auto-fill}・{@code auto-fit} なら 0 で {@code auto} が {@link #AUTO_FILL}・
     * {@link #AUTO_FIT}）。
     */
    public record Repeat(int count, int auto, List<Entry> body) implements Entry {
        public static final int AUTO_FILL = 1, AUTO_FIT = 2;
    }

    /** トラックの寸法の関数の片側の種類。 */
    public enum Kind { LENGTH, FR, AUTO, MIN_CONTENT, MAX_CONTENT, FIT_CONTENT }

    /**
     * トラックの寸法の関数の片側。{@code fr} は係数、{@code length} は長さ（{@link Kind#LENGTH} と {@link Kind#FIT_CONTENT} の引数）、
     * {@code percent} は長さが % を含むか（式の中も。不定の空間では auto〈§7.2.1〉）。
     */
    public record Size(Kind kind, float fr, LengthResolver.CompiledLength length, boolean percent) {
        public static final Size AUTO = new Size(Kind.AUTO, 0, null, false);
        static final Size MIN_CONTENT = new Size(Kind.MIN_CONTENT, 0, null, false);
        static final Size MAX_CONTENT = new Size(Kind.MAX_CONTENT, 0, null, false);
    }

    private static final GridTrackList NONE = new GridTrackList("none", false, List.of());

    /** 字句を読む。読めない値は null（初期値になる）。{@code none}・{@code masonry} は空の並び。 */
    public static GridTrackList parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    public static GridTrackList parse(String value, List<CssSyntax.ComponentValue> values) {
        if (value == null) return null;
        values = CssSyntax.trim(CssSyntax.valuesOf(value, values));
        String text = value.trim();
        if (values.size() == 1) {
            CssSyntax.Token t = CssSyntax.tokenOf(values.getFirst());
            if (t != null && (t.isIdent("none") || t.isIdent("masonry"))) return text.equals("none") ? NONE : new GridTrackList(text, false, List.of());
        }
        boolean subgrid = !values.isEmpty() && CssSyntax.tokenOf(values.getFirst()) instanceof CssSyntax.Token t && t.isIdent("subgrid");
        List<Entry> entries = new ArrayList<>();
        if (!readList(subgrid ? values.subList(1, values.size()) : values, entries, subgrid, true)) return null;
        return new GridTrackList(text, subgrid, List.copyOf(entries));
    }

    /** 並び {@code values} を {@code out} へ読む。{@code subgrid} なら線の名前の並びだけ。{@code top} でなければ {@code repeat()} を許さない。 */
    private static boolean readList(List<CssSyntax.ComponentValue> values, List<Entry> out, boolean subgrid, boolean top) {
        for (CssSyntax.ComponentValue v : values) {
            if (CssSyntax.isWhitespace(v)) continue;
            if (v instanceof CssSyntax.Block b && b.open() == CssSyntax.Type.LEFT_BRACKET) {
                List<String> names = new ArrayList<>();
                for (CssSyntax.ComponentValue n : b.body()) {
                    if (CssSyntax.isWhitespace(n)) continue;
                    CssSyntax.Token t = CssSyntax.tokenOf(n);
                    if (t == null || t.type() != CssSyntax.Type.IDENT) return false;
                    names.add(t.value());
                }
                out.add(new Names(List.copyOf(names)));
            } else if (top && v instanceof CssSyntax.Function f && f.is("repeat")) {
                Repeat r = repeat(f, subgrid);
                if (r == null) return false;
                out.add(r);
            } else if (subgrid) {
                return false;
            } else {
                Track t = track(v);
                if (t == null) return false;
                out.add(t);
            }
        }
        return true;
    }

    private static Repeat repeat(CssSyntax.Function f, boolean subgrid) {
        List<List<CssSyntax.ComponentValue>> args = CssSyntax.split(f.args(), CssSyntax.Type.COMMA);
        if (args.size() != 2 || args.get(0).size() != 1) return null;
        CssSyntax.Token c = CssSyntax.tokenOf(args.get(0).getFirst());
        Long math = NumericValues.integerMath(args.get(0).getFirst());
        if (c == null && math == null) return null;
        int count = 0, auto = 0;
        if (math != null) count = (int) Math.clamp(math, 1, 10000);
        else if (c.isIdent("auto-fill")) auto = Repeat.AUTO_FILL;
        else if (!subgrid && c.isIdent("auto-fit")) auto = Repeat.AUTO_FIT;
        else if (c.type() == CssSyntax.Type.NUMBER && c.flag() && c.number() >= 1) count = (int) Math.min(10000, c.number());
        else return null;
        List<Entry> body = new ArrayList<>();
        if (!readList(args.get(1), body, subgrid, false) || body.isEmpty()) return null;
        return new Repeat(count, auto, List.copyOf(body));
    }

    /** {@code <track-size>}: 寸法 1 つ・{@code minmax(a, b)}・{@code fit-content(長さ)}。 */
    private static Track track(CssSyntax.ComponentValue v) {
        if (v instanceof CssSyntax.Function f && f.is("minmax")) {
            List<List<CssSyntax.ComponentValue>> args = CssSyntax.split(f.args(), CssSyntax.Type.COMMA);
            if (args.size() != 2) return null;
            Size min = size(args.get(0)), max = size(args.get(1));
            if (min == null || max == null) return null;
            return new Track(min.kind == Kind.FR ? Size.AUTO : min, max); // fr は min に置けない
        }
        Size s = size(List.of(v));
        if (s == null) return null;
        return s.kind == Kind.FR || s.kind == Kind.FIT_CONTENT ? new Track(Size.AUTO, s) : new Track(s, s);
    }

    private static Size size(List<CssSyntax.ComponentValue> values) {
        if (values.size() != 1) return null;
        CssSyntax.ComponentValue v = values.getFirst();
        CssSyntax.Token t = CssSyntax.tokenOf(v);
        if (t != null && t.type() == CssSyntax.Type.IDENT) {
            if (t.isIdent("auto")) return Size.AUTO;
            if (t.isIdent("min-content")) return Size.MIN_CONTENT;
            if (t.isIdent("max-content")) return Size.MAX_CONTENT;
            return null;
        }
        if (t != null && t.type() == CssSyntax.Type.DIMENSION && CssUnits.of(t.unit()) == CssUnits.Unit.FR) {
            return new Size(Kind.FR, (float) Math.max(0, t.number()), null, false);
        }
        if (v instanceof CssSyntax.Function f && f.is("fit-content")) {
            List<CssSyntax.ComponentValue> arg = CssSyntax.trim(f.args());
            LengthResolver.CompiledLength c = length(arg);
            return c == null ? null : new Size(Kind.FIT_CONTENT, 0, c, hasPercent(arg));
        }
        LengthResolver.CompiledLength c = length(values);
        return c == null ? null : new Size(Kind.LENGTH, 0, c, hasPercent(values));
    }

    private static LengthResolver.CompiledLength length(List<CssSyntax.ComponentValue> values) {
        if (values.size() == 1 && values.getFirst() instanceof CssSyntax.Function f && !CssMath.isMathFunction(f.name())) return null;
        LengthResolver.CompiledLength c = LengthResolver.compile(CssSyntax.serialize(values), values);
        return c.unit() == LengthResolver.Unit.NONE ? null : c;
    }

    /** 値が % を含むか（関数の中も）。 */
    private static boolean hasPercent(List<CssSyntax.ComponentValue> values) {
        for (CssSyntax.ComponentValue v : values) {
            if (CssSyntax.isToken(v, CssSyntax.Type.PERCENTAGE)) return true;
            if (v instanceof CssSyntax.Function f && hasPercent(f.args())) return true;
            if (v instanceof CssSyntax.Block b && hasPercent(b.body())) return true;
        }
        return false;
    }

    /** トラックの寸法がブロックの軸の基準（% と {@code repeat(auto-*)}）に依らないか。宣言の無い値（null）は依らない。 */
    public static boolean blockBaseFree(GridTrackList list) {
        return list == null || baseFree(list.entries);
    }

    private static boolean baseFree(List<Entry> entries) {
        for (Entry e : entries) {
            if (e instanceof Track t && (t.min.percent || t.max.percent)) return false;
            if (e instanceof Repeat r && (r.auto != 0 || !baseFree(r.body))) return false;
        }
        return true;
    }

    /** 算出値の書き方（宣言の書き方のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい（読んだ並びは比べない）。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof GridTrackList g && g.text.equals(text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }
}
