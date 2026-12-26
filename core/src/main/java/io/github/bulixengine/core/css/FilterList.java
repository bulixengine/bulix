package io.github.bulixengine.core.css;

import io.github.bulixengine.core.css.CssSyntax.ComponentValue;
import io.github.bulixengine.core.css.CssSyntax.Token;
import io.github.bulixengine.core.css.CssSyntax.Type;
import io.github.bulixengine.core.kernel.style.CssUnits;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code filter}・{@code backdrop-filter} の算出値（Filter Effects 1・2）を、関数の列に 1 回だけ読んだ値（M9-3A）。量（数・割合・角度）と色は
 * 読んでおき、長さ（{@code blur()} の半径・{@code drop-shadow()} のずれとぼかし）は式と基準のまま持って、描画がビューポートと字の大きさで解く
 * （{@link #length}）。色の行列への変換と畳み込みは描画の {@code FilterOp}。
 *
 * <p>読めない関数（{@code url()} の参照・知らない名前・負の量）を含む値は関数を持たない（フィルターなし）が、{@code none} ではない
 * （重ねの文脈と固定配置の包含ブロックを作る。Filter Effects 1 §5）。以前は算出値を文字列のまま持ち、描画が層を組むたびに読み直していた。</p>
 */
public final class FilterList {

    /** 関数の種類。 */
    public enum Kind { BLUR, BRIGHTNESS, CONTRAST, GRAYSCALE, SEPIA, SATURATE, INVERT, OPACITY, HUE_ROTATE, DROP_SHADOW }

    /** 関数 1 つ。{@code amount} は量（割合は 1 で割った数。{@code HUE_ROTATE} はラジアン）。 */
    private record Fn(Kind kind, double amount, LengthResolver.CompiledLength[] lengths, int color, boolean currentColor) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Fn f && kind == f.kind && Double.compare(amount, f.amount) == 0
                    && java.util.Arrays.equals(lengths, f.lengths) && color == f.color && currentColor == f.currentColor;
        }

        @Override
        public int hashCode() {
            return ((kind.hashCode() * 31 + Double.hashCode(amount)) * 31 + java.util.Arrays.hashCode(lengths)) * 31 + color;
        }
    }

    private static final LengthResolver.CompiledLength[] NO_LENGTHS = {};
    private static final LengthResolver.CompiledLength ZERO = new LengthResolver.CompiledLength(LengthResolver.Unit.PIXELS, 0f, "0");

    private final String text;
    private final boolean none;
    private final List<Fn> fns;

    /** 字句がちょうど {@code none} の値（初期値。要素ごとに解いて作らない）。 */
    private static final FilterList NONE = new FilterList("none", true, List.of());

    private FilterList(String text, boolean none, List<Fn> fns) {
        this.text = text;
        this.none = none;
        this.fns = fns;
    }

    /** 値を読む。null は null。 */
    public static FilterList parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    static FilterList parse(String value, List<ComponentValue> values) {
        if (value == null) return null;
        if ("none".equals(value)) return NONE;
        String v = value.trim();
        if (v.isEmpty() || v.equalsIgnoreCase("none")) return new FilterList(value, true, List.of());
        List<Fn> out = new ArrayList<>();
        for (ComponentValue cv : CssSyntax.valuesOf(v, values)) {
            if (CssSyntax.isWhitespace(cv)) continue;
            Fn f = cv instanceof CssSyntax.Function fn ? function(fn) : null;
            if (f == null) return new FilterList(value, false, List.of());
            out.add(f);
        }
        return new FilterList(value, false, List.copyOf(out));
    }

    /** {@code none}（か空）か。読めない値は {@code none} ではない。 */
    public boolean isNone() {
        return none;
    }

    /** 値が null か {@code none} か。 */
    public static boolean isNone(FilterList f) {
        return f == null || f.none;
    }

    /** 関数の数（読めない値は 0）。 */
    public int size() {
        return fns.size();
    }

    public Kind kind(int i) {
        return fns.get(i).kind;
    }

    /** 関数 {@code i} の量（数・割合は 1 で割った数・{@code hue-rotate} はラジアン）。 */
    public double amount(int i) {
        return fns.get(i).amount;
    }

    /** 関数 {@code i} の長さの数（{@code blur} は 1、{@code drop-shadow} は 2〜3）。 */
    public int lengthCount(int i) {
        return fns.get(i).lengths.length;
    }

    /** 関数 {@code i} の長さ {@code k} の px（ビューポート {@code rootW × rootH}・字の大きさで解く。{@code %} は書けない）。 */
    public float length(int i, int k, float rootW, float rootH, float fontSize, float rootFontSize) {
        return fns.get(i).lengths[k].paintPx(0f, rootW, rootH, fontSize, rootFontSize);
    }

    /** {@code drop-shadow} の色（ARGB）。{@link #currentColor} なら 0。 */
    public int color(int i) {
        return fns.get(i).color;
    }

    /** {@code drop-shadow} の色が要素の色（省略か {@code currentcolor}）か。 */
    public boolean currentColor(int i) {
        return fns.get(i).currentColor;
    }

    /** 算出値の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof FilterList f && text.equals(f.text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    @Override
    public String toString() {
        return text;
    }

    // ---- 関数 ----

    private static Fn function(CssSyntax.Function fn) {
        List<ComponentValue> args = new ArrayList<>();
        for (ComponentValue a : fn.args()) if (!CssSyntax.isWhitespace(a)) args.add(a);
        Kind kind = switch (fn.name().toLowerCase(Locale.ROOT)) {
            case "blur" -> Kind.BLUR;
            case "brightness" -> Kind.BRIGHTNESS;
            case "contrast" -> Kind.CONTRAST;
            case "grayscale" -> Kind.GRAYSCALE;
            case "sepia" -> Kind.SEPIA;
            case "saturate" -> Kind.SATURATE;
            case "invert" -> Kind.INVERT;
            case "opacity" -> Kind.OPACITY;
            case "hue-rotate" -> Kind.HUE_ROTATE;
            case "drop-shadow" -> Kind.DROP_SHADOW;
            default -> null;
        };
        if (kind == null) return null;
        return switch (kind) {
            case BLUR -> {
                LengthResolver.CompiledLength r = args.isEmpty() ? ZERO : length(args.get(0));
                yield r == null ? null : new Fn(kind, 0, new LengthResolver.CompiledLength[]{r}, 0, false);
            }
            case BRIGHTNESS, CONTRAST, SATURATE -> amount(kind, args, false);
            case GRAYSCALE, SEPIA, INVERT, OPACITY -> amount(kind, args, true);
            case HUE_ROTATE -> {
                double rad = args.isEmpty() ? 0 : angle(args.get(0));
                yield Double.isNaN(rad) ? null : new Fn(kind, rad, NO_LENGTHS, 0, false);
            }
            case DROP_SHADOW -> dropShadow(args);
        };
    }

    /** 数か割合（% は 100 で割る）。省略は 1、読めない・負（{@code clamp01} なら 1 を越える値は 1）は null。 */
    private static Fn amount(Kind kind, List<ComponentValue> args, boolean clamp01) {
        double v = 1;
        if (!args.isEmpty()) {
            Token t = CssSyntax.tokenOf(args.get(0));
            if (t == null) return null;
            if (t.type() == Type.NUMBER) v = t.number();
            else if (t.type() == Type.PERCENTAGE) v = t.number() / 100.0;
            else return null;
            if (v < 0) return null;
            if (clamp01) v = Math.min(v, 1);
        }
        return new Fn(kind, (float) v, NO_LENGTHS, 0, false);
    }

    /** {@code drop-shadow(<offset-x> <offset-y> [<blur>] [<color>])}。色は前後どちらにも書ける。 */
    private static Fn dropShadow(List<ComponentValue> args) {
        List<LengthResolver.CompiledLength> lengths = new ArrayList<>();
        int color = 0;
        boolean current = true;
        for (ComponentValue a : args) {
            Token t = CssSyntax.tokenOf(a);
            boolean isLength = t != null && (t.type() == Type.NUMBER || t.type() == Type.DIMENSION)
                    || a instanceof CssSyntax.Function f && CssMath.isMathFunction(f.name());
            if (isLength) {
                LengthResolver.CompiledLength len = length(a);
                if (len == null) return null;
                lengths.add(len);
            } else {
                String text = CssSyntax.serialize(a).trim();
                if (!ColorParser.isColor(text)) return null;
                // 素の currentcolor は算出値でも語のまま（M7-6）。要素の色で描く
                current = text.equalsIgnoreCase("currentcolor");
                color = current ? 0 : ColorParser.parseColor(text);
            }
        }
        if (lengths.size() < 2 || lengths.size() > 3) return null;
        return new Fn(Kind.DROP_SHADOW, 0, lengths.toArray(LengthResolver.CompiledLength[]::new), color, current);
    }

    /** 長さ（単位の無い数は 0 だけ）。長さでない字句は null（値全体を捨てる）。 */
    private static LengthResolver.CompiledLength length(ComponentValue cv) {
        Token t = CssSyntax.tokenOf(cv);
        if (t != null && t.type() == Type.NUMBER && t.number() != 0) return null;
        if (t != null && t.type() != Type.NUMBER && t.type() != Type.DIMENSION) return null;
        return LengthResolver.compile(CssSyntax.serialize(cv), List.of(cv));
    }

    /** 角度（ラジアン）。単位なしの 0 は 0。読めなければ NaN。 */
    private static double angle(ComponentValue cv) {
        Token t = CssSyntax.tokenOf(cv);
        if (t == null) return Double.NaN;
        if (t.type() == Type.NUMBER) return t.number() == 0 ? 0 : Double.NaN;
        if (t.type() != Type.DIMENSION) return Double.NaN;
        return CssUnits.radians(t.number(), t.unit());
    }
}
