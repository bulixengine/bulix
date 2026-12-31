package io.github.bulixengine.core.l2_document.css.value;

import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.Type;
import io.github.bulixengine.core.l2_document.css.value.LengthResolver.CompiledLength;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code border-image-slice}・{@code border-image-width}・{@code border-image-outset} の算出値（4 辺の数・%・長さ・{@code auto} と、slice の
 * {@code fill}。CSS Backgrounds 3 §6.3・§6.4・§6.6）を、1〜4 値の展開まで 1 回だけ読んだ値（BX-323B ②）。数の意味（画像の画素・枠の太さの倍数）と
 * % の基準は描く側が決める（{@link Edge#resolve}）。
 *
 * <p>何が壊れていたか: 以前は描画が算出値を描くたびに空白で区切り、語の末尾の文字（{@code px}・{@code em}・{@code rem}）で長さを読み直した。
 * {@code rem} は根の字の大きさでなく 16px に固定、{@code calc()} は空白で割れて枠の太さに戻り、{@code border-image-outset} は読まなかった。</p>
 */
public final class BorderImageEdges {

    /** 1 辺の値の種類。 */
    public enum Kind { NUMBER, PERCENT, LENGTH, AUTO }

    /** 1 辺の値。{@code NUMBER} と {@code PERCENT} は {@code number}、{@code LENGTH} は {@code length}。 */
    public record Edge(Kind kind, float number, CompiledLength length) {
        /**
         * 辺の px。
         *
         * @param numberUnit  数 1 の px（slice は画像の画素 1、width・outset は枠の太さ）
         * @param percentBase % の基準（px）
         * @param auto        {@code auto} の px（width の切り出しの大きさ）
         */
        public float resolve(float numberUnit, float percentBase, float auto) {
            return switch (kind) {
                case NUMBER -> number * numberUnit;
                case PERCENT -> number / 100f * percentBase;
                case LENGTH -> length.resolve(percentBase);
                case AUTO -> auto;
            };
        }
    }

    /** {@code border-image-slice} の初期値 {@code 100%}。 */
    public static final BorderImageEdges SLICE = parse("100%");
    /** {@code border-image-width} の初期値 {@code 1}。 */
    public static final BorderImageEdges WIDTH = parse("1");
    /** {@code border-image-outset} の初期値 {@code 0}。 */
    public static final BorderImageEdges OUTSET = parse("0");

    private final String text;
    /** 上・右・下・左（読めない値は null）。 */
    private final Edge[] edges;
    private final boolean fill;

    private BorderImageEdges(String text, Edge[] edges, boolean fill) {
        this.text = text;
        this.edges = edges;
        this.fill = fill;
    }

    /** 値を読む。null は null。読めない語があれば辺の無い値（{@link #or} が既定値に替える）。 */
    public static BorderImageEdges parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    public static BorderImageEdges parse(String value, List<ComponentValue> values) {
        if (value == null) return null;
        List<Edge> read = new ArrayList<>(4);
        boolean fill = false;
        for (List<ComponentValue> word : CssSyntax.splitOnWhitespace(CssSyntax.trim(CssSyntax.valuesOf(value, values)))) {
            Token t = CssSyntax.soleToken(word);
            if (t != null && t.type() == Type.IDENT && t.value().equalsIgnoreCase("fill")) {
                fill = true;
                continue;
            }
            Edge e = edge(word, t);
            if (e == null || read.size() == 4) return new BorderImageEdges(value, null, false);
            read.add(e);
        }
        if (read.isEmpty()) return new BorderImageEdges(value, null, false);
        int n = read.size();
        // 1〜4 値の展開（上・右・下・左）
        Edge[] sides = {read.get(0), read.get(n > 1 ? 1 : 0), read.get(n > 2 ? 2 : 0), read.get(n > 3 ? 3 : n > 1 ? 1 : 0)};
        return new BorderImageEdges(value, sides, fill);
    }

    private static Edge edge(List<ComponentValue> word, Token t) {
        if (word.size() == 1 && word.getFirst() instanceof CssSyntax.Function f && LengthResolver.isMathFunction(f.name())) {
            return new Edge(Kind.LENGTH, 0, LengthResolver.compile(CssSyntax.serialize(word), word));
        }
        if (t == null) return null;
        return switch (t.type()) {
            case NUMBER -> new Edge(Kind.NUMBER, (float) t.number(), null);
            case PERCENTAGE -> new Edge(Kind.PERCENT, (float) t.number(), null);
            case DIMENSION -> LengthResolver.isLengthUnit(t.unit())
                    ? new Edge(Kind.LENGTH, 0, LengthResolver.compile(CssSyntax.serialize(word), word)) : null;
            case IDENT -> t.value().equalsIgnoreCase("auto") ? new Edge(Kind.AUTO, 0, null) : null;
            default -> null;
        };
    }

    /** {@code v} が null か読めない値なら {@code initial}。 */
    public static BorderImageEdges or(BorderImageEdges v, BorderImageEdges initial) {
        return v == null || v.edges == null ? initial : v;
    }

    /** 辺 {@code side}（0 上・1 右・2 下・3 左）の値。 */
    public Edge edge(int side) {
        return edges[side];
    }

    /** {@code fill}（slice の中央の区画を描く）か。 */
    public boolean fill() {
        return fill;
    }

    /** 算出値の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof BorderImageEdges e && text.equals(e.text);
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
