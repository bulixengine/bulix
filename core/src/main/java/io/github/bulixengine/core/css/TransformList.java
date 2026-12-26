package io.github.bulixengine.core.css;

import io.github.bulixengine.core.css.CssSyntax.ComponentValue;
import io.github.bulixengine.core.css.CssSyntax.Token;
import io.github.bulixengine.core.css.CssSyntax.Type;
import io.github.bulixengine.core.kernel.style.CssUnits;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 変形の算出値（{@code transform} と個別の {@code translate}・{@code rotate}・{@code scale}。CSS Transforms 1・2）を、宣言の順の関数の列に
 * 1 回だけ読んだ値（M9-3A）。個別のプロパティも同じ形（{@code translate} は 1 つの平行移動、{@code rotate} は回転、{@code scale} は拡縮）に
 * する。平行移動の長さは式と基準のまま持ち（{@code %} は箱の幅・高さ）、箱の寸法が分かった描画で {@link #x}・{@link #y} が解く。角度はラジアン、
 * 拡縮・行列は数に読んでおく。行列への合成は描画の {@code Transforms}。
 *
 * <p>何が壊れていたか: 以前は算出値を文字列のまま持ち、描画が層を組むたび・補間の姿勢を求めるたびに字句から読み直していた
 * （§1.4 ①・M9-3A の完了条件）。</p>
 */
public final class TransformList {

    /** 関数の種類。{@code n} の並びは {@link #number} を参照。 */
    public enum Op {
        /** {@code translate*}: 長さ {@link #x}・{@link #y}（z は描かない）。 */
        TRANSLATE,
        /** {@code scale*}: {@code {sx, sy}}。 */
        SCALE,
        /** {@code rotate}・{@code rotateZ}: {@code {角度}}。 */
        ROTATE,
        /** {@code rotate3d}・{@code rotateX}・{@code rotateY}: {@code {x, y, z, 角度}}（2D へ正射影して描く）。 */
        ROTATE3D,
        /** {@code skew*}: {@code {横の角度, 縦の角度}}。 */
        SKEW,
        /** {@code matrix}・{@code matrix3d} の x・y の面: {@code {a, b, c, d, e, f}}。 */
        MATRIX
    }

    private static final LengthResolver.CompiledLength ZERO = new LengthResolver.CompiledLength(LengthResolver.Unit.PIXELS, 0f, "0");

    /** 関数 1 つ（入れ子の型を外へ出さない。読み口は {@link TransformList} のメソッド）。 */
    private record Fn(Op op, LengthResolver.CompiledLength x, LengthResolver.CompiledLength y, double[] n) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Fn f && op == f.op && x.equals(f.x) && y.equals(f.y) && Arrays.equals(n, f.n);
        }

        @Override
        public int hashCode() {
            return (op.hashCode() * 31 + x.hashCode()) * 31 + Arrays.hashCode(n);
        }
    }

    private final String text;
    private final boolean none;
    private final List<Fn> fns;

    /** 字句がちょうど {@code none} の値（初期値。要素ごとに解いて作らない）。 */
    private static final TransformList NONE = new TransformList("none", true, List.of());

    private TransformList(String text, boolean none, List<Fn> fns) {
        this.text = text;
        this.none = none;
        this.fns = fns;
    }

    /** {@code transform} の値（関数の列）。知らない関数・引数の無い関数は飛ばす（恒等）。null は null。 */
    public static TransformList parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    static TransformList parse(String value, List<ComponentValue> values) {
        if (value == null) return null;
        if ("none".equals(value)) return NONE;
        if (isNoneText(value)) return new TransformList(value, true, List.of());
        List<Fn> out = new ArrayList<>();
        for (ComponentValue v : CssSyntax.valuesOf(value, values)) {
            if (v instanceof CssSyntax.Function fn) {
                Fn f = function(fn);
                if (f != null) out.add(f);
            }
        }
        return new TransformList(value, false, List.copyOf(out));
    }

    /** {@code translate} の値（{@code <length-percentage> [<length-percentage> <length>?]?}。z は描かない）。 */
    public static TransformList translate(String value) {
        return translate(value, null);
    }

    /** {@link #translate(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    static TransformList translate(String value, List<ComponentValue> values) {
        if (value == null) return null;
        if ("none".equals(value)) return NONE;
        List<ComponentValue> parts = words(value, values);
        if (isNoneText(value) || parts.isEmpty()) return new TransformList(value, isNoneText(value), List.of());
        Fn f = new Fn(Op.TRANSLATE, length(List.of(parts.get(0))), parts.size() > 1 ? length(List.of(parts.get(1))) : ZERO, null);
        return new TransformList(value, false, List.of(f));
    }

    /** {@code rotate} の値（「軸 角度」「x y z 角度」「角度」〈z 軸まわり〉）。 */
    public static TransformList rotate(String value) {
        return rotate(value, null);
    }

    /** {@link #rotate(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    static TransformList rotate(String value, List<ComponentValue> values) {
        if (value == null) return null;
        if ("none".equals(value)) return NONE;
        List<ComponentValue> parts = words(value, values);
        if (isNoneText(value) || parts.isEmpty()) return new TransformList(value, isNoneText(value), List.of());
        Fn f;
        Token first = CssSyntax.tokenOf(parts.get(0));
        if (first != null && first.type() == Type.IDENT) {
            if (parts.size() < 2) return new TransformList(value, false, List.of());
            double ang = angle(List.of(parts.get(1)));
            String axis = first.value().toLowerCase(Locale.ROOT); // 軸の語（x・y・z。単位ではない）
            f = axis.length() != 1 ? null : switch (axis.charAt(0)) {
                case 'x' -> numbers(Op.ROTATE3D, 1, 0, 0, ang);
                case 'y' -> numbers(Op.ROTATE3D, 0, 1, 0, ang);
                case 'z' -> numbers(Op.ROTATE, ang);
                default -> null;
            };
        } else if (parts.size() == 4) {
            f = numbers(Op.ROTATE3D, number(List.of(parts.get(0)), 0), number(List.of(parts.get(1)), 0), number(List.of(parts.get(2)), 0),
                    angle(List.of(parts.get(3))));
        } else {
            f = numbers(Op.ROTATE, angle(List.of(parts.getLast())));
        }
        return new TransformList(value, false, f == null ? List.of() : List.of(f));
    }

    /** {@code scale} の値（{@code [<number> | <percentage>]{1,3}}。z は描かない）。 */
    public static TransformList scale(String value) {
        return scale(value, null);
    }

    /** {@link #scale(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    static TransformList scale(String value, List<ComponentValue> values) {
        if (value == null) return null;
        if ("none".equals(value)) return NONE;
        List<ComponentValue> parts = words(value, values);
        if (isNoneText(value) || parts.isEmpty()) return new TransformList(value, isNoneText(value), List.of());
        double sx = number(List.of(parts.get(0)), 1);
        double sy = parts.size() > 1 ? number(List.of(parts.get(1)), sx) : sx;
        return new TransformList(value, false, List.of(numbers(Op.SCALE, sx, sy)));
    }

    /**
     * キーフレームの宣言の 4 つ（どれも null 可）を合成の順（{@code translate} → {@code rotate} → {@code scale} → {@code transform}。
     * CSS Transforms 2 §6）の 1 つの列にする。算出値ではない（{@link #cssText} は合成の順に並べた字句）。
     */
    public static TransformList of(String translate, String rotate, String scale, String transform) {
        List<Fn> out = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        for (TransformList t : new TransformList[]{translate(translate), rotate(rotate), scale(scale), parse(transform)}) {
            if (t == null) continue;
            out.addAll(t.fns);
            text.append(text.isEmpty() ? "" : " ").append(t.text);
        }
        return new TransformList(text.toString(), out.isEmpty(), List.copyOf(out));
    }

    /** {@code none}（か空）で、変形を作らない値か。読めない関数だけの値は {@code none} ではない（重ねの文脈を作る）。 */
    public boolean isNone() {
        return none;
    }

    /** 値が null か {@code none}（変形の宣言が無い）か。 */
    public static boolean isNone(TransformList t) {
        return t == null || t.none;
    }

    /** 関数の数。 */
    public int size() {
        return fns.size();
    }

    /** {@code i} 番目の関数の種類。 */
    public Op op(int i) {
        return fns.get(i).op;
    }

    /** {@code i} 番目の関数の数 {@code k}（{@link Op} の並び。角度はラジアン）。 */
    public double number(int i, int k) {
        return fns.get(i).n[k];
    }

    /** 平行移動 {@code i} の横の px（{@code %} は箱の幅 {@code boxW}）。 */
    public float x(int i, float boxW, float rootW, float rootH, float fontSize, float rootFontSize) {
        return fns.get(i).x.paintPx(boxW, rootW, rootH, fontSize, rootFontSize);
    }

    /** 平行移動 {@code i} の縦の px（{@code %} は箱の高さ {@code boxH}）。 */
    public float y(int i, float boxH, float rootW, float rootH, float fontSize, float rootFontSize) {
        return fns.get(i).y.paintPx(boxH, rootW, rootH, fontSize, rootFontSize);
    }

    /** 算出値の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい（差分・共有の鍵。読んだ列は書き方から決まる）。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof TransformList t && java.util.Objects.equals(text, t.text) && (text != null || fns.equals(t.fns));
    }

    @Override
    public int hashCode() {
        return text != null ? text.hashCode() : fns.hashCode();
    }

    @Override
    public String toString() {
        return text != null ? text : fns.toString();
    }

    // ---- 関数 ----

    private static Fn function(CssSyntax.Function fn) {
        List<List<ComponentValue>> args = arguments(fn);
        if (args.isEmpty()) return null;
        List<ComponentValue> a0 = args.get(0);
        return switch (fn.name().toLowerCase(Locale.ROOT)) {
            case "translate", "translate3d" -> new Fn(Op.TRANSLATE, length(a0), args.size() > 1 ? length(args.get(1)) : ZERO, null);
            case "translatex" -> new Fn(Op.TRANSLATE, length(a0), ZERO, null);
            case "translatey" -> new Fn(Op.TRANSLATE, ZERO, length(a0), null);
            case "scale" -> {
                double sx = number(a0, 1);
                yield numbers(Op.SCALE, sx, args.size() > 1 ? number(args.get(1), sx) : sx);
            }
            case "scale3d" -> numbers(Op.SCALE, number(a0, 1), args.size() > 1 ? number(args.get(1), 1) : 1);
            case "scalex" -> numbers(Op.SCALE, number(a0, 1), 1);
            case "scaley" -> numbers(Op.SCALE, 1, number(a0, 1));
            case "rotate", "rotatez" -> numbers(Op.ROTATE, angle(a0));
            case "rotate3d" -> args.size() < 4 ? null
                    : numbers(Op.ROTATE3D, number(a0, 0), number(args.get(1), 0), number(args.get(2), 0), angle(args.get(3)));
            case "rotatex" -> numbers(Op.ROTATE3D, 1, 0, 0, angle(a0));
            case "rotatey" -> numbers(Op.ROTATE3D, 0, 1, 0, angle(a0));
            case "skew" -> numbers(Op.SKEW, angle(a0), args.size() > 1 ? angle(args.get(1)) : 0);
            case "skewx" -> numbers(Op.SKEW, angle(a0), 0);
            case "skewy" -> numbers(Op.SKEW, 0, angle(a0));
            case "matrix" -> args.size() != 6 ? null : numbers(Op.MATRIX, number(a0, 1), number(args.get(1), 0), number(args.get(2), 0),
                    number(args.get(3), 1), number(args.get(4), 0), number(args.get(5), 0));
            // 列優先の 4x4 の、x・y の面だけを取る（m11 m12 / m21 m22 / m41 m42）
            case "matrix3d" -> args.size() != 16 ? null : numbers(Op.MATRIX, number(a0, 1), number(args.get(1), 0), number(args.get(4), 0),
                    number(args.get(5), 1), number(args.get(12), 0), number(args.get(13), 0));
            default -> null;
        };
    }

    private static Fn numbers(Op op, double... n) {
        return new Fn(op, ZERO, ZERO, n);
    }

    private static boolean isNoneText(String value) {
        String v = value.trim();
        return v.isEmpty() || v.equalsIgnoreCase("none");
    }

    /** 関数の引数をカンマで区切り、前後の空白を除いて返す。 */
    private static List<List<ComponentValue>> arguments(CssSyntax.Function fn) {
        List<List<ComponentValue>> out = new ArrayList<>();
        List<ComponentValue> current = new ArrayList<>();
        for (ComponentValue v : fn.args()) {
            if (CssSyntax.isToken(v, Type.COMMA)) {
                out.add(CssSyntax.trim(current));
                current = new ArrayList<>();
            } else {
                current.add(v);
            }
        }
        List<ComponentValue> last = CssSyntax.trim(current);
        if (!last.isEmpty() || !out.isEmpty()) out.add(last);
        return out;
    }

    private static List<ComponentValue> words(String value, List<ComponentValue> values) {
        List<ComponentValue> out = new ArrayList<>();
        for (ComponentValue v : CssSyntax.valuesOf(value, values)) {
            if (!CssSyntax.isWhitespace(v)) out.add(v);
        }
        return out;
    }

    private static LengthResolver.CompiledLength length(List<ComponentValue> arg) {
        return LengthResolver.compile(CssSyntax.serialize(arg), arg);
    }

    private static double number(List<ComponentValue> arg, double fallback) {
        if (arg.size() != 1) return fallback;
        Token t = CssSyntax.tokenOf(arg.getFirst());
        if (t == null) return fallback;
        return switch (t.type()) {
            case NUMBER -> t.number();
            case PERCENTAGE -> t.number() / 100.0;
            default -> fallback;
        };
    }

    /** 角度をラジアンにする。単位なしの数は度として読む（これまでの文書が度のつもりで書いている）。知らない単位は 0。 */
    private static double angle(List<ComponentValue> arg) {
        if (arg.size() != 1) return 0;
        Token t = CssSyntax.tokenOf(arg.getFirst());
        if (t == null) return 0;
        if (t.type() == Type.NUMBER) return Math.toRadians(t.number());
        if (t.type() != Type.DIMENSION) return 0;
        double r = CssUnits.radians(t.number(), t.unit());
        return Double.isNaN(r) ? 0 : r;
    }
}
