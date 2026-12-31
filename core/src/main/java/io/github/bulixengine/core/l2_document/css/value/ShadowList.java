package io.github.bulixengine.core.l2_document.css.value;

import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.Type;
import io.github.bulixengine.core.l2_document.css.value.LengthResolver.CompiledLength;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code box-shadow}・{@code text-shadow} の算出値（{@code none | <shadow>#}。CSS Backgrounds 3 §7.1・CSS Text Decoration 3 §4）を、影ごとの
 * 長さ（{@code <offset-x> <offset-y> [<blur> [<spread>]]}。{@code calc()} も 1 つの値）・色・{@code inset} に 1 回だけ読んだ値（BX-323B ②）。
 * 色の無い影と素の {@code currentcolor} は要素の色（描くときに解く）。長さが 2 つ未満か 4 つより多い影、色が 2 つの影、色でも長さでもない語の
 * ある影が 1 つでもあれば、値全体が影を持たない。
 *
 * <p>何が壊れていたか: 以前は描画が算出値を描くたびにカンマと空白で区切り直し、語ごとに字句へ分けて長さか色かを確かめていた（文字の影は
 * 文字の流れごとに、箱の影は箱ごとに）。</p>
 */
public final class ShadowList {

    /** 影 1 つ。{@code currentColor} なら色は要素の色。 */
    private record Shadow(CompiledLength x, CompiledLength y, CompiledLength blur, CompiledLength spread,
                          int argb, boolean currentColor, boolean inset) {}

    /** 初期値 {@code none}。 */
    public static final ShadowList NONE = new ShadowList("none", List.of());

    private final String text;
    private final List<Shadow> shadows;

    private ShadowList(String text, List<Shadow> shadows) {
        this.text = text;
        this.shadows = shadows;
    }

    /** 値を読む。null は null。 */
    public static ShadowList parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    public static ShadowList parse(String value, List<ComponentValue> values) {
        if (value == null) return null;
        if ("none".equals(value)) return NONE;
        List<Shadow> out = new ArrayList<>();
        for (List<ComponentValue> part : CssSyntax.split(CssSyntax.valuesOf(value, values), Type.COMMA)) {
            List<List<ComponentValue>> words = CssSyntax.splitOnWhitespace(CssSyntax.trim(part));
            if (words.size() == 1 && isWord(words.getFirst(), "none")) return new ShadowList(value, List.of());
            Shadow s = shadow(words);
            if (s == null) return new ShadowList(value, List.of());
            out.add(s);
        }
        return new ShadowList(value, List.copyOf(out));
    }

    private static Shadow shadow(List<List<ComponentValue>> words) {
        List<CompiledLength> lengths = new ArrayList<>(4);
        Integer color = null;
        boolean current = false;
        boolean inset = false;
        for (List<ComponentValue> word : words) {
            if (isWord(word, "inset")) {
                inset = true;
            } else if (isLength(word)) {
                lengths.add(LengthResolver.compile(CssSyntax.serialize(word), word));
            } else {
                String text = CssSyntax.serialize(word);
                if (color != null || !ColorParser.isColor(text)) return null; // 色が 2 つ、または色でも長さでもない語
                current = isWord(word, "currentcolor");
                color = current ? 0 : ColorParser.parseColor(text, word);
            }
        }
        if (lengths.size() < 2 || lengths.size() > 4) return null;
        CompiledLength zero = CompiledLength.ZERO;
        return new Shadow(lengths.get(0), lengths.get(1), lengths.size() > 2 ? lengths.get(2) : zero,
                lengths.size() > 3 ? lengths.get(3) : zero, color == null ? 0 : color, color == null || current, inset);
    }

    private static boolean isWord(List<ComponentValue> word, String ident) {
        Token t = CssSyntax.soleToken(word);
        return t != null && t.type() == Type.IDENT && t.value().equalsIgnoreCase(ident);
    }

    /** 長さ（寸法・割合・単位の無い数）か数式の語か。 */
    private static boolean isLength(List<ComponentValue> word) {
        if (word.size() != 1) return false;
        if (word.getFirst() instanceof CssSyntax.Function f) return LengthResolver.isMathFunction(f.name());
        Token token = CssSyntax.tokenOf(word.getFirst());
        if (token == null) return false;
        return switch (token.type()) {
            case NUMBER, PERCENTAGE -> true;
            case DIMENSION -> LengthResolver.isLengthUnit(token.unit());
            default -> false;
        };
    }

    /** 値が null か影を持たないか。 */
    public static boolean isNone(ShadowList l) {
        return l == null || l.shadows.isEmpty();
    }

    /** 影の数（先頭が最前面）。 */
    public int size() {
        return shadows.size();
    }

    /**
     * 影 {@code i} の横・縦のずれ・ぼかし・広がり（px。ぼかしは 0 以上）を {@code out[0..3]} へ書く。% は 0 を基準にする（以前の描画の読みと
     * 同じ）。
     */
    public void lengths(int i, float[] out) {
        Shadow s = shadows.get(i);
        out[0] = s.x.resolve(0);
        out[1] = s.y.resolve(0);
        out[2] = Math.max(0, s.blur.resolve(0));
        out[3] = s.spread.resolve(0);
    }

    /** 影 {@code i} の色（ARGB）。色の無い影と {@code currentcolor} は要素の色 {@code current}。 */
    public int color(int i, int current) {
        Shadow s = shadows.get(i);
        return s.currentColor ? current : s.argb;
    }

    /** 要素の色で描く影（色を省いた・{@code currentcolor}）を持つか。 */
    public boolean usesCurrentColor() {
        for (Shadow s : shadows) if (s.currentColor) return true;
        return false;
    }

    /** 影 {@code i} が {@code inset} か。 */
    public boolean inset(int i) {
        return shadows.get(i).inset;
    }

    /** 算出値の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof ShadowList l && text.equals(l.text);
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
