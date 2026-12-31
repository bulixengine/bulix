package io.github.bulixengine.core.l2_document.css.property_values.length_and_calc;

import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Type;
import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits.Category;
import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits.Unit;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver.Dimension;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver.Quantity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 数式（{@code calc()}・{@code min()}・{@code round()}・三角関数ほか。CSS Values 4 §10）の唯一の計算の木（BX-325 ①。計画書 §1.3 決定 DB）。
 * コンポーネント値から 1 回だけ木に読み（{@link #parse}。入れ子の深さに上限がある）、その木の上で型を確かめ（{@link #type}。基本型
 * ごとの指数）、値を解き（{@link #evaluate}）、算出値の記号の簡約（{@code CalcSimplifier}）をする。
 *
 * <p>何が壊れていたか: 数式を読む器が 4 つあった（解析の型の検査 {@code MathTypes}・評価 {@code LengthResolver.MathExpression}・
 * 算出値の簡約 {@code CalcSimplifier}・登録したカスタムプロパティ）。それぞれが字句を自分で読み、{@code clamp()} の {@code none} を
 * 許す引数・知らない関数・定数の扱いが食い違い、評価する口は関数を一度文字列に直して字句解析し直していた。</p>
 */
public final class CssMath {
    private CssMath() {}

    /** 入れ子（関数と括弧）の深さの上限（細工した値でスタックを溢れさせない）。 */
    static final int MAX_DEPTH = 32;
    /** 型の指数の欄の数: {@link Category} の 6 つと割合。 */
    private static final int SLOTS = 7;
    /** 割合の欄。 */
    public static final int PERCENT = 6;
    /** 数（どの指数も 0）の型を求めるときの目印。 */
    public static final int NUMBER = -1;
    public static final int LENGTH = Category.LENGTH.ordinal(), ANGLE = Category.ANGLE.ordinal(), TIME = Category.TIME.ordinal(),
            FREQUENCY = Category.FREQUENCY.ordinal(), RESOLUTION = Category.RESOLUTION.ordinal(), FLEX = Category.FLEX.ordinal();

    // ==========================================
    // 計算の木
    // ==========================================

    /**
     * 計算の木の節。種類で分ける所は {@code instanceof} で書く: 型の {@code switch} は、最初の呼び出しで JVM が分岐を組み立てるので起動が遅くなる
     * （BX-419B。CSS を読む道は最初の頁で必ず通る。{@code CssSyntax}・{@code ValueMatch} も同じ）。
     */
    public sealed interface Node permits Num, Pct, Dim, Ident, Opaque, Sum, Product, Negate, Invert, Call {}

    /** 数。 */
    public record Num(double value) implements Node {}

    /** 割合（{@code 50%} は 50）。 */
    public record Pct(double value) implements Node {}

    /** 単位つきの数。 */
    public record Dim(double value, Unit unit) implements Node {}

    /** 式の中の名前（相対色の {@code r}・{@code h} など。評価のときに数を引く）。小文字。 */
    public record Ident(String name) implements Node {}

    /** 値を数式の外で決める長さ（{@code anchor()}・{@code anchor-size()}。型は長さ、評価はできない）。 */
    public record Opaque(String name) implements Node {}

    public record Sum(List<Node> items) implements Node {}

    public record Product(List<Node> items) implements Node {}

    public record Negate(Node item) implements Node {}

    public record Invert(Node item) implements Node {}

    /**
     * 数式の関数（{@code calc()} は読むときに中身へ置き換えるので現れない）。{@code clamp()} の {@code none} の引数は null。
     * {@code round()} の丸め方は {@code strategy}（省けば {@code nearest}）。
     */
    public record Call(Fn fn, List<Node> args, String strategy) implements Node {}

    /** 数式の関数。 */
    public enum Fn {
        MIN, MAX, CLAMP, ROUND, MOD, REM, SIN, COS, TAN, ASIN, ACOS, ATAN, ATAN2, POW, SQRT, HYPOT, LOG, EXP, ABS, SIGN;

        static Fn of(String lower) {
            return switch (lower) {
                case "min" -> MIN; case "max" -> MAX; case "clamp" -> CLAMP; case "round" -> ROUND; case "mod" -> MOD;
                case "rem" -> REM; case "sin" -> SIN; case "cos" -> COS; case "tan" -> TAN; case "asin" -> ASIN;
                case "acos" -> ACOS; case "atan" -> ATAN; case "atan2" -> ATAN2; case "pow" -> POW; case "sqrt" -> SQRT;
                case "hypot" -> HYPOT; case "log" -> LOG; case "exp" -> EXP; case "abs" -> ABS; case "sign" -> SIGN;
                default -> null;
            };
        }

        /** CSS の名前。 */
        public String cssName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** 関数名が数式の関数か（大文字小文字を問わない）。 */
    public static boolean isMathFunction(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return isCalc(lower) || Fn.of(lower) != null;
    }

    private static boolean isCalc(String lower) {
        return lower.equals("calc") || lower.equals("-webkit-calc") || lower.equals("-moz-calc");
    }

    // ==========================================
    // 読み取り（コンポーネント値 → 木。1 回だけ）
    // ==========================================

    /** 数式の関数 1 つを木に読む。数式でない・形が崩れている・深すぎるなら null。 */
    public static Node parse(CssSyntax.Function f) {
        try {
            return new Reader().function(f);
        } catch (Malformed e) {
            return null;
        }
    }

    /** 数式の文字列（関数 1 つ）を木に読む。数式でなければ null。 */
    public static Node parse(String text) {
        return parse(CssSyntax.trim(CssSyntax.parseComponentValues(text == null ? "" : text)));
    }

    /** 読んだ値 {@code values}（前後の空白を除いた、関数 1 つ）を木に読む。数式でなければ null。 */
    public static Node parse(List<ComponentValue> values) {
        return values.size() == 1 && values.getFirst() instanceof CssSyntax.Function f ? parse(f) : null;
    }

    /** 読めない式の印。 */
    private static final class Malformed extends RuntimeException {
        private static final Malformed INSTANCE = new Malformed();

        private Malformed() {
            super(null, null, false, false);
        }
    }

    private static final class Reader {
        private int depth;

        Node function(CssSyntax.Function f) {
            if (++depth > MAX_DEPTH) throw Malformed.INSTANCE;
            try {
                String name = f.name().toLowerCase(Locale.ROOT);
                List<List<ComponentValue>> args = CssSyntax.split(f.args(), Type.COMMA);
                if (isCalc(name)) {
                    if (args.size() != 1) throw Malformed.INSTANCE;
                    return sum(args.getFirst());
                }
                Fn fn = Fn.of(name);
                if (fn == null) throw Malformed.INSTANCE;
                String strategy = null;
                if (fn == Fn.ROUND && !args.isEmpty()) {
                    String word = soleIdent(args.getFirst());
                    if (word != null && switch (word) {
                        case "nearest", "up", "down", "to-zero" -> true;
                        default -> false;
                    }) {
                        strategy = word;
                        args = args.subList(1, args.size());
                    }
                }
                List<Node> nodes = new ArrayList<>(args.size());
                for (int i = 0; i < args.size(); i++) {
                    List<ComponentValue> arg = args.get(i);
                    if (fn == Fn.CLAMP && i != 1 && "none".equals(soleIdent(arg))) nodes.add(null);
                    else nodes.add(sum(arg));
                }
                if (!arity(fn, nodes.size())) throw Malformed.INSTANCE;
                return new Call(fn, nodes, strategy);
            } finally {
                depth--;
            }
        }

        /** {@code <calc-sum>}。{@code +} と {@code -} は前後に空白のある区切り（{@code 1px -2px} は 2 つの値で、演算子ではない）。 */
        Node sum(List<ComponentValue> values) {
            List<ComponentValue> v = CssSyntax.trim(values);
            if (v.isEmpty()) throw Malformed.INSTANCE;
            int[] cursor = {0};
            List<Node> items = new ArrayList<>(2);
            items.add(product(v, cursor));
            while (true) {
                skipWhitespace(v, cursor);
                if (cursor[0] >= v.size()) break;
                Token op = CssSyntax.tokenOf(v.get(cursor[0]));
                if (op == null || !(op.isDelim('+') || op.isDelim('-')) || !CssSyntax.isWhitespace(v.get(cursor[0] - 1))
                        || cursor[0] + 1 >= v.size() || !CssSyntax.isWhitespace(v.get(cursor[0] + 1))) {
                    throw Malformed.INSTANCE;
                }
                cursor[0]++;
                Node right = product(v, cursor);
                items.add(op.isDelim('-') ? new Negate(right) : right);
            }
            return items.size() == 1 ? items.getFirst() : new Sum(List.copyOf(items));
        }

        private Node product(List<ComponentValue> v, int[] cursor) {
            skipWhitespace(v, cursor);
            List<Node> items = new ArrayList<>(2);
            items.add(term(v, cursor));
            while (true) {
                int save = cursor[0];
                skipWhitespace(v, cursor);
                Token op = cursor[0] < v.size() ? CssSyntax.tokenOf(v.get(cursor[0])) : null;
                if (op == null || !(op.isDelim('*') || op.isDelim('/'))) {
                    cursor[0] = save;
                    break;
                }
                cursor[0]++;
                skipWhitespace(v, cursor);
                Node right = term(v, cursor);
                items.add(op.isDelim('/') ? new Invert(right) : right);
            }
            return items.size() == 1 ? items.getFirst() : new Product(List.copyOf(items));
        }

        private Node term(List<ComponentValue> v, int[] cursor) {
            if (cursor[0] >= v.size()) throw Malformed.INSTANCE;
            ComponentValue c = v.get(cursor[0]++);
            if (c instanceof CssSyntax.Block b) {
                if (b.open() != Type.LEFT_PAREN || ++depth > MAX_DEPTH) throw Malformed.INSTANCE;
                try {
                    return sum(b.body());
                } finally {
                    depth--;
                }
            }
            if (c instanceof CssSyntax.Function f) {
                String name = f.name().toLowerCase(Locale.ROOT);
                // アンカーの位置と寸法は長さ（どの文法で使えるかは置き換えのときに決まる。CSS Anchor Positioning 1 §2.1）
                if (name.equals("anchor") || name.equals("anchor-size")) return new Opaque(name);
                return function(f);
            }
            Token t = CssSyntax.tokenOf(c);
            if (t == null) throw Malformed.INSTANCE;
            return switch (t.type()) {
                case NUMBER -> new Num(t.number());
                case PERCENTAGE -> new Pct(t.number());
                case DIMENSION -> {
                    Unit u = CssUnits.of(t.unit());
                    if (u == null) throw Malformed.INSTANCE;
                    yield new Dim(t.number(), u);
                }
                case IDENT -> {
                    String name = t.value().toLowerCase(Locale.ROOT);
                    yield switch (name) {
                        case "pi" -> new Num(Math.PI);
                        case "e" -> new Num(Math.E);
                        case "infinity" -> new Num(Double.POSITIVE_INFINITY);
                        case "-infinity" -> new Num(Double.NEGATIVE_INFINITY);
                        case "nan" -> new Num(Double.NaN);
                        default -> new Ident(name);
                    };
                }
                default -> throw Malformed.INSTANCE;
            };
        }
    }

    /** 関数の引数の数が合うか。 */
    private static boolean arity(Fn fn, int n) {
        return switch (fn) {
            case MIN, MAX, HYPOT -> n >= 1;
            case CLAMP -> n == 3;
            case ROUND, LOG -> n == 1 || n == 2;
            case MOD, REM, ATAN2, POW -> n == 2;
            default -> n == 1;
        };
    }

    private static String soleIdent(List<ComponentValue> arg) {
        List<ComponentValue> t = CssSyntax.trim(arg);
        Token tok = CssSyntax.soleToken(t);
        return tok != null && tok.is(Type.IDENT) ? tok.value().toLowerCase(Locale.ROOT) : null;
    }

    private static void skipWhitespace(List<ComponentValue> v, int[] cursor) {
        while (cursor[0] < v.size() && CssSyntax.isWhitespace(v.get(cursor[0]))) cursor[0]++;
    }

    // ==========================================
    // 型（CSS Values 4 §10.9。基本型ごとの指数）
    // ==========================================

    /**
     * 数式 {@code f} が型 {@code expected}（基本型の添字か {@link #NUMBER}・{@link #PERCENT}）に合うか。{@code percentAs} は割合を
     * 読み替える基本型（{@code <length-percentage>} なら {@link #LENGTH}。読み替えないなら -1）。範囲は当てない（§10.12: 算出で丸める）。
     */
    public static boolean matches(CssSyntax.Function f, int expected, int percentAs) {
        Node n = parse(f);
        return n != null && matches(n, expected, percentAs);
    }

    static boolean matches(Node n, int expected, int percentAs) {
        int[] t = type(n, percentAs);
        if (t == null) return false;
        for (int i = 0; i < SLOTS; i++) {
            if (t[i] != (i == expected ? 1 : 0)) return false;
        }
        return true;
    }

    /** 木の型（基本型ごとの指数。割合は {@code percentAs} の欄か {@link #PERCENT}）。型が合わない式・知らない名前は null。 */
    static int[] type(Node node, int percentAs) {
        if (node instanceof Num) return new int[SLOTS];
        if (node instanceof Pct) return unit(percentAs >= 0 ? percentAs : PERCENT);
        if (node instanceof Dim d) return unit(d.unit().category.ordinal());
        if (node instanceof Ident) return null;
        if (node instanceof Opaque) return unit(LENGTH);
        if (node instanceof Negate n) return type(n.item(), percentAs);
        if (node instanceof Invert i) {
            int[] t = type(i.item(), percentAs);
            if (t != null) for (int s = 0; s < SLOTS; s++) t[s] = -t[s];
            return t;
        }
        if (node instanceof Sum s) {
            int[] first = null;
            for (Node item : s.items()) {
                int[] t = type(item, percentAs);
                if (t == null || first != null && !Arrays.equals(first, t)) return null;
                if (first == null) first = t;
            }
            return first;
        }
        if (node instanceof Product p) {
            int[] out = new int[SLOTS];
            for (Node item : p.items()) {
                int[] t = type(item, percentAs);
                if (t == null) return null;
                for (int s = 0; s < SLOTS; s++) out[s] += t[s];
            }
            return out;
        }
        return callType((Call) node, percentAs);
    }

    private static int[] callType(Call c, int percentAs) {
        List<Node> args = c.args();
        return switch (c.fn()) {
            case MIN, MAX, HYPOT, MOD, REM, CLAMP -> sameTypes(args, percentAs);
            case ROUND -> {
                int[] a = type(args.getFirst(), percentAs);
                if (a == null) yield null;
                if (args.size() == 1) yield isNumber(a) ? a : null;
                yield Arrays.equals(a, type(args.get(1), percentAs)) ? a : null;
            }
            case SIN, COS, TAN -> {
                int[] a = type(args.getFirst(), percentAs);
                yield isNumber(a) || Arrays.equals(a, unit(ANGLE)) ? new int[SLOTS] : null;
            }
            case ASIN, ACOS, ATAN -> isNumber(type(args.getFirst(), percentAs)) ? unit(ANGLE) : null;
            case ATAN2 -> sameTypes(args, percentAs) != null ? unit(ANGLE) : null;
            case POW, SQRT, EXP, LOG -> {
                for (Node a : args) if (!isNumber(type(a, percentAs))) yield null;
                yield new int[SLOTS];
            }
            case ABS -> type(args.getFirst(), percentAs);
            case SIGN -> type(args.getFirst(), percentAs) != null ? new int[SLOTS] : null;
        };
    }

    /** 引数がどれも同じ型（{@code clamp()} の {@code none}〔null〕は飛ばす）。 */
    private static int[] sameTypes(List<Node> args, int percentAs) {
        int[] first = null;
        for (Node a : args) {
            if (a == null) continue;
            int[] t = type(a, percentAs);
            if (t == null || first != null && !Arrays.equals(first, t)) return null;
            if (first == null) first = t;
        }
        return first;
    }

    private static int[] unit(int slot) {
        int[] t = new int[SLOTS];
        t[slot] = 1;
        return t;
    }

    private static boolean isNumber(int[] t) {
        if (t == null) return false;
        for (int v : t) if (v != 0) return false;
        return true;
    }

    // ==========================================
    // 評価
    // ==========================================

    /**
     * 式を解く文脈。
     *
     * @param percentBase {@code %} の基準（px）。NaN なら {@code %} は長さにせず割合のまま（{@link Dimension#PERCENT}）
     * @param units       長さの単位の基準。null は算出後の式（単位は px だけで、基準の要る単位は解けない）
     * @param keywords    名前（相対色の {@code r}・{@code h} など）の数
     */
    public record Env(float percentBase, UnitBasis units, Map<String, Double> keywords) {
        /** 算出後の式で、{@code %} を割合のまま解く文脈（数・角度・時間の値）。 */
        public static final Env PERCENT_AS_IS = computed(Float.NaN);

        /** 算出後の式（長さの単位は px だけ）を、{@code %} の基準 {@code percentBase} で解く文脈。 */
        public static Env computed(float percentBase) {
            return new Env(percentBase, null, Map.of());
        }

        /** 算出の前の式を、単位の基準 {@code units} で解く文脈（{@code %} は割合のまま）。 */
        public static Env of(UnitBasis units) {
            return new Env(Float.NaN, units, Map.of());
        }

        /** 解析のときに式の型を確かめる文脈（{@code %} は割合のまま。要素が決まる前なので、単位の基準は仮の初期値）。 */
        public static Env typeCheck(Map<String, Double> keywords) {
            return new Env(Float.NaN, UnitBasis.initial(0, 0), keywords);
        }
    }

    /**
     * 木を解く。型が合わない・解けない（{@code anchor()}・基準の無い単位）なら null。0 除算は IEEE の無限大・NaN のまま返し、呼び出し側が丸める。
     */
    public static Quantity evaluate(Node node, Env env) {
        if (node == null) return null;
        if (node instanceof Num n) return new Quantity(n.value(), Dimension.NUMBER);
        if (node instanceof Pct p) {
            return Float.isNaN(env.percentBase())
                    ? new Quantity(p.value(), Dimension.PERCENT)
                    : new Quantity(env.percentBase() * p.value() / 100.0, Dimension.LENGTH);
        }
        if (node instanceof Dim d) return dimension(d, env.units());
        if (node instanceof Ident i) {
            Double bound = env.keywords().get(i.name());
            return bound != null ? new Quantity(bound, Dimension.NUMBER) : null;
        }
        if (node instanceof Opaque) return null;
        if (node instanceof Negate n) {
            Quantity q = evaluate(n.item(), env);
            return q == null ? null : new Quantity(-q.value(), q.dimension());
        }
        if (node instanceof Invert i) {
            Quantity q = evaluate(i.item(), env);
            return q == null || q.dimension() != Dimension.NUMBER ? null : new Quantity(1 / q.value(), Dimension.NUMBER);
        }
        if (node instanceof Sum s) {
            Quantity acc = null;
            for (Node item : s.items()) {
                Quantity q = evaluate(item, env);
                if (q == null || acc != null && acc.dimension() != q.dimension()) return null;
                acc = acc == null ? q : new Quantity(acc.value() + q.value(), q.dimension());
            }
            return acc;
        }
        return node instanceof Product p ? product(p, env) : CssMathFunctions.evaluate((Call) node, env);
    }

    /** 積: 数を掛ける・割るのは何にでも、同じ次元どうしの商は数（{@code calc(100px / 10px)} = 10）。 */
    private static Quantity product(Product p, Env env) {
        Quantity acc = null;
        for (Node item : p.items()) {
            boolean divide = item instanceof Invert;
            Quantity q = evaluate(divide ? ((Invert) item).item() : item, env);
            if (q == null) return null;
            if (acc == null) {
                if (divide) return null;
                acc = q;
            } else if (divide) {
                if (q.dimension() == Dimension.NUMBER) acc = new Quantity(acc.value() / q.value(), acc.dimension());
                else if (acc.dimension() == q.dimension()) acc = new Quantity(acc.value() / q.value(), Dimension.NUMBER);
                else return null;
            } else if (acc.dimension() == Dimension.NUMBER) {
                acc = new Quantity(acc.value() * q.value(), q.dimension());
            } else if (q.dimension() == Dimension.NUMBER) {
                acc = new Quantity(acc.value() * q.value(), acc.dimension());
            } else {
                return null;
            }
        }
        return acc;
    }

    /** 単位つきの数を正準の単位の量へ（長さは px。周波数と {@code fr} は解かない）。 */
    private static Quantity dimension(Dim d, UnitBasis units) {
        Unit u = d.unit();
        return switch (u.category) {
            case ANGLE -> new Quantity(u.toCanonical(d.value()), Dimension.ANGLE);
            case TIME -> new Quantity(u.toCanonical(d.value()), Dimension.TIME);
            case RESOLUTION -> new Quantity(u.toCanonical(d.value()), Dimension.RESOLUTION);
            case LENGTH -> {
                double perUnit = LengthUnits.perUnit(u, units);
                yield Double.isNaN(perUnit) ? null : new Quantity(d.value() * perUnit, Dimension.LENGTH);
            }
            default -> null;
        };
    }

    /** 関数を解く（{@link #parse} と {@link #evaluate} を続けて）。 */
    public static Quantity evaluate(CssSyntax.Function f, Env env) {
        return evaluate(parse(f), env);
    }
}
