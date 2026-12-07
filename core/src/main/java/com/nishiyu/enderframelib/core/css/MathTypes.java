package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Token;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 数式（{@code calc()} ほか。CSS Values 4 §10）の型の検査（M7-2a。計画書 §1.3 決定 CR）。解析のときに、数式が文法の求める数の型
 * （長さ・割合・数・角度・時間…）に合うかだけを見る。値は解かない（{@code em} や {@code %} の基準は算出のときまで分からない）。
 *
 * <p>型は基本型ごとの指数（CSS Typed OM の「型」）で表し、掛け算は指数を足し、割り算は引き、足し算は同じ型どうしに限る
 * （§10.9）。{@code calc(1 / 2px)} は長さの −1 乗なので長さの文法に合わない。割合は、文法が割合を長さ（角度）として読む文脈
 * （{@code <length-percentage>} など）でだけ長さ（角度）の型になり、それ以外では割合の型のまま。</p>
 *
 * <p>範囲（{@code [0,∞]}）は数式には当てない: 範囲の外の値は算出のときに丸める（§10.12）。</p>
 */
final class MathTypes {
    static final int LENGTH = 0, ANGLE = 1, TIME = 2, FREQUENCY = 3, RESOLUTION = 4, FLEX = 5, PERCENT = 6;
    /** 数（どの指数も 0）の型を求めるときの目印。 */
    static final int NUMBER = -1;
    private static final int SLOTS = 7;
    /** 入れ子の深さの上限（細工した値でスタックを溢れさせない）。 */
    private static final int MAX_DEPTH = 32;

    private final int percentAs;
    private int depth;

    private MathTypes(int percentAs) {
        this.percentAs = percentAs;
    }

    /** 関数名が数式の関数か（大文字小文字を区別しない）。 */
    static boolean isMathFunction(String name) {
        return LengthResolver.isMathFunction(name);
    }

    /**
     * 数式 {@code f} が型 {@code expected}（基本型の番号か {@link #NUMBER}）に合うか。{@code percentAs} は割合を読み替える基本型
     * （割合を長さとして読む文脈なら {@link #LENGTH}。読み替えないなら -1）。
     */
    static boolean matches(CssSyntax.Function f, int expected, int percentAs) {
        int[] t = new MathTypes(percentAs).function(f);
        if (t == null) return false;
        for (int i = 0; i < SLOTS; i++) {
            if (t[i] != (i == expected ? 1 : 0)) return false;
        }
        return true;
    }

    // ---- 関数

    private int[] function(CssSyntax.Function f) {
        if (++depth > MAX_DEPTH) return null;
        try {
            String name = f.name().toLowerCase(Locale.ROOT);
            List<List<ComponentValue>> args = CssSyntax.split(f.args(), Type.COMMA);
            return switch (name) {
                case "calc", "-webkit-calc", "-moz-calc" -> args.size() == 1 ? sum(args.getFirst()) : null;
                case "min", "max", "hypot" -> sameTypes(args, false);
                case "clamp" -> args.size() == 3 ? sameTypes(args, true) : null;
                case "round" -> round(args);
                case "mod", "rem" -> args.size() == 2 ? sameTypes(args, false) : null;
                case "sin", "cos", "tan" -> args.size() == 1 && numberOrAngle(sum(args.getFirst())) ? number() : null;
                case "asin", "acos", "atan" -> args.size() == 1 && isNumber(sum(args.getFirst())) ? unit(ANGLE) : null;
                case "atan2" -> args.size() == 2 && sameTypes(args, false) != null ? unit(ANGLE) : null;
                case "pow" -> args.size() == 2 && isNumber(sum(args.get(0))) && isNumber(sum(args.get(1))) ? number() : null;
                case "sqrt", "exp" -> args.size() == 1 && isNumber(sum(args.getFirst())) ? number() : null;
                case "log" -> (args.size() == 1 || args.size() == 2) && allNumbers(args) ? number() : null;
                case "abs" -> args.size() == 1 ? sum(args.getFirst()) : null;
                case "sign" -> args.size() == 1 && sum(args.getFirst()) != null ? number() : null;
                default -> null;
            };
        } finally {
            depth--;
        }
    }

    /** 引数がどれも同じ型（{@code allowNone} なら {@code none} の引数を飛ばす）。 */
    private int[] sameTypes(List<List<ComponentValue>> args, boolean allowNone) {
        int[] first = null;
        for (List<ComponentValue> arg : args) {
            if (allowNone && isIdent(arg, "none")) continue;
            int[] t = sum(arg);
            if (t == null) return null;
            if (first == null) first = t;
            else if (!Arrays.equals(first, t)) return null;
        }
        return first;
    }

    /** {@code round(<strategy>?, A, B?)}。B を省けるのは A が数のときだけ。 */
    private int[] round(List<List<ComponentValue>> args) {
        List<List<ComponentValue>> rest = args;
        if (!args.isEmpty() && args.getFirst().size() == 1) {
            Token t = CssSyntax.tokenOf(args.getFirst().getFirst());
            if (t != null && t.is(Type.IDENT) && switch (t.value().toLowerCase(Locale.ROOT)) {
                case "nearest", "up", "down", "to-zero" -> true;
                default -> false;
            }) {
                rest = args.subList(1, args.size());
            }
        }
        if (rest.isEmpty() || rest.size() > 2) return null;
        int[] a = sum(rest.getFirst());
        if (a == null) return null;
        if (rest.size() == 1) return isNumber(a) ? a : null;
        return Arrays.equals(a, sum(rest.get(1))) ? a : null;
    }

    private boolean allNumbers(List<List<ComponentValue>> args) {
        for (List<ComponentValue> arg : args) {
            if (!isNumber(sum(arg))) return false;
        }
        return true;
    }

    // ---- 式（<calc-sum> = <calc-product> [ [ '+' | '-' ] <calc-product> ]*）

    private int[] sum(List<ComponentValue> raw) {
        List<ComponentValue> v = CssSyntax.trim(raw);
        if (v.isEmpty()) return null;
        int[] type = null;
        int from = 0;
        for (int i = 0; i <= v.size(); i++) {
            boolean end = i == v.size();
            if (!end && !isAdditive(v, i)) continue;
            int[] term = product(v.subList(from, i));
            if (term == null) return null;
            if (type == null) type = term;
            else if (!Arrays.equals(type, term)) return null;
            from = i + 1;
        }
        return type;
    }

    /** {@code +} と {@code -} は前後に空白が要る（{@code 1px -2px} は 2 つの値で、演算子ではない）。 */
    private static boolean isAdditive(List<ComponentValue> v, int i) {
        Token t = CssSyntax.tokenOf(v.get(i));
        if (t == null || !(t.isDelim('+') || t.isDelim('-'))) return false;
        return i > 0 && i + 1 < v.size() && CssSyntax.isWhitespace(v.get(i - 1)) && CssSyntax.isWhitespace(v.get(i + 1));
    }

    private int[] product(List<ComponentValue> raw) {
        List<ComponentValue> v = CssSyntax.trim(raw);
        if (v.isEmpty()) return null;
        int[] type = null;
        boolean divide = false;
        List<ComponentValue> factor = new ArrayList<>(3);
        for (int i = 0; i <= v.size(); i++) {
            Token t = i < v.size() ? CssSyntax.tokenOf(v.get(i)) : null;
            boolean op = t != null && (t.isDelim('*') || t.isDelim('/'));
            if (i < v.size() && !op) {
                factor.add(v.get(i));
                continue;
            }
            int[] f = value(CssSyntax.trim(factor));
            if (f == null) return null;
            if (type == null) {
                type = f;
            } else {
                for (int s = 0; s < SLOTS; s++) type[s] += divide ? -f[s] : f[s];
            }
            factor.clear();
            divide = op && t.isDelim('/');
        }
        return type;
    }

    private int[] value(List<ComponentValue> v) {
        if (v.size() != 1) return null;
        ComponentValue only = v.getFirst();
        if (only instanceof CssSyntax.Block b) {
            if (b.open() != Type.LEFT_PAREN || ++depth > MAX_DEPTH) return null;
            try {
                return sum(b.body());
            } finally {
                depth--;
            }
        }
        if (only instanceof CssSyntax.Function f) {
            String name = f.name().toLowerCase(Locale.ROOT);
            // アンカーの位置と寸法は長さ（どの文法で使えるかは置き換えのときに決まる。CSS Anchor Positioning 1 §2.1）
            if (name.equals("anchor") || name.equals("anchor-size")) return unit(LENGTH);
            return isMathFunction(name) ? function(f) : null;
        }
        Token t = CssSyntax.tokenOf(only);
        if (t == null) return null;
        return switch (t.type()) {
            case NUMBER -> number();
            case PERCENTAGE -> unit(percentAs >= 0 ? percentAs : PERCENT);
            case DIMENSION -> {
                int slot = slotOfUnit(t.unit());
                yield slot < 0 ? null : unit(slot);
            }
            case IDENT -> switch (t.value().toLowerCase(Locale.ROOT)) {
                case "e", "pi", "infinity", "-infinity", "nan" -> number();
                default -> null;
            };
            default -> null;
        };
    }

    /** 単位の基本型（知らない単位は -1）。 */
    static int slotOfUnit(String unit) {
        String u = unit.toLowerCase(Locale.ROOT);
        return switch (u) {
            case "deg", "grad", "rad", "turn" -> ANGLE;
            case "s", "ms" -> TIME;
            case "hz", "khz" -> FREQUENCY;
            case "dpi", "dpcm", "dppx", "x" -> RESOLUTION;
            case "fr" -> FLEX;
            default -> LengthResolver.isLengthUnit(u) ? LENGTH : -1;
        };
    }

    // ---- 型

    private static int[] number() {
        return new int[SLOTS];
    }

    private static int[] unit(int slot) {
        int[] t = new int[SLOTS];
        t[slot] = 1;
        return t;
    }

    private static boolean isNumber(int[] t) {
        return t != null && Arrays.equals(t, new int[SLOTS]);
    }

    private static boolean numberOrAngle(int[] t) {
        return isNumber(t) || Arrays.equals(t, unit(ANGLE));
    }

    private static boolean isIdent(List<ComponentValue> arg, String word) {
        List<ComponentValue> v = CssSyntax.trim(arg);
        Token t = v.size() == 1 ? CssSyntax.tokenOf(v.getFirst()) : null;
        return t != null && t.isIdent(word);
    }
}
