package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Token;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;
import com.nishiyu.enderframelib.core.css.LengthResolver.Quantity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 算出値の数式（{@code calc()}・{@code min()}・{@code clamp()} など）を、計算の木の上で記号のまま簡約して書く（CSS Values 4 §10.10・
 * §10.12・§10.13。M7-2b で入れ、M7-5 で木の簡約に書き直した）。
 *
 * <p>算出値の字句は相対の単位（{@code em} など）を px に置き換えてあるので、式の中は絶対の単位・割合・数になる。式を和・積・符号の反転・
 * 逆数・比べる関数（{@code min()}・{@code max()}・{@code clamp()}）の木に 1 回だけ読み、同じ単位の項をまとめる: 長さだけなら
 * {@code 30px}、割合と長さの和なら {@code calc(5% + 10px)}、単位が混ざった比べる関数は {@code min(100%, 500px)} のまま（同じ単位の
 * 引数だけをまとめる）。値の範囲が 0 以上のプロパティは、値の決まった負の結果を 0 に丸める（§10.12）。</p>
 *
 * <p>何が壊れていたか: 以前は割合の基準を 0・100・200 の 3 通りに置いて数で評価し、基準に線形なら「割合 + 長さ」に分けていた。区分線形の
 * 式（{@code min(100%, 500px)} は基準 200 まで 100% と同じ）を {@code calc(100% + 0px)} と誤って書き、1 つの式を最大 5 回解き直していた。</p>
 */
public final class CalcSimplifier {
    private CalcSimplifier() {}

    // ==========================================
    // 計算の木
    // ==========================================

    /** 計算の木の節。 */
    private sealed interface Calc permits Num, Sum, Product, Negate, Invert, Compare {}

    /** 数の値。{@code unit} は正準の単位（数は空、割合は {@code %}、長さ {@code px}・角度 {@code deg}・時間 {@code s}・解像度 {@code dppx}）。 */
    private record Num(double value, String unit) implements Calc {
        Num scaled(double k) {
            return new Num(value * k, unit);
        }
    }

    private record Sum(List<Calc> items) implements Calc {}

    private record Product(List<Calc> items) implements Calc {}

    private record Negate(Calc item) implements Calc {}

    private record Invert(Calc item) implements Calc {}

    /** {@code min()}・{@code max()}・{@code clamp()}。{@code clamp()} の {@code none} の引数は null。 */
    private record Compare(String name, List<Calc> args) implements Calc {}

    /** 式を読めない・簡約しない（書いたまま残す）印。 */
    private static final class Unsupported extends RuntimeException {
        private static final Unsupported INSTANCE = new Unsupported();

        private Unsupported() {
            super(null, null, false, false);
        }
    }

    // ==========================================
    // 入口
    // ==========================================

    /** プロパティ {@code property} の算出値の字句 {@code value} の数式を簡約する。簡約できるものが無ければ {@code value} そのもの。 */
    public static String computed(String property, String value) {
        if (value == null || value.indexOf('(') < 0) return value;
        List<ComponentValue> values = CssSyntax.parseComponentValues(value);
        int[] copied = {0};
        Boolean[] nonNegative = {null};
        StringBuilder out = rewrite(property, value, values, null, copied, nonNegative);
        if (out == null) return value;
        return out.append(value, copied[0], value.length()).toString();
    }

    private static StringBuilder rewrite(String property, String text, List<ComponentValue> values, StringBuilder out,
                                         int[] copied, Boolean[] nonNegative) {
        for (ComponentValue v : values) {
            if (v instanceof CssSyntax.Function f) {
                boolean math = LengthResolver.isMathFunction(f.name());
                String replacement = math ? simplify(f, property, nonNegative) : null;
                if (replacement != null) {
                    if (out == null) out = new StringBuilder(text.length());
                    out.append(text, copied[0], f.start()).append(replacement);
                    copied[0] = f.end();
                } else if (!math) {
                    out = rewrite(property, text, f.args(), out, copied, nonNegative);
                }
            } else if (v instanceof CssSyntax.Block b) {
                out = rewrite(property, text, b.body(), out, copied, nonNegative);
            }
        }
        return out;
    }

    /** 1 つの数式の簡約した字句。相対の単位・知らない名前・型の合わない式・無限大や NaN を含むなら null（書いたまま残す）。 */
    private static String simplify(CssSyntax.Function f, String property, Boolean[] nonNegative) {
        try {
            Calc root = simplify(function(f));
            if (root instanceof Num n) {
                double v = n.value();
                if ((n.unit().equals("px") || n.unit().equals("%")) && v < 0 && nonNegative(property, nonNegative)) v = 0;
                return finite(v) + n.unit();
            }
            checkTypes(root);
            return serializeFunction(root);
        } catch (Unsupported e) {
            return null;
        }
    }

    // ==========================================
    // 読み取り（コンポーネント値 → 木。1 回だけ）
    // ==========================================

    private static Calc function(CssSyntax.Function f) {
        String name = f.name().toLowerCase(Locale.ROOT);
        List<List<ComponentValue>> args = CssSyntax.split(f.args(), Type.COMMA);
        switch (name) {
            case "calc", "-webkit-calc", "-moz-calc" -> {
                if (args.size() != 1) throw Unsupported.INSTANCE;
                return sum(args.getFirst());
            }
            case "min", "max" -> {
                List<Calc> items = new ArrayList<>(args.size());
                for (List<ComponentValue> a : args) items.add(sum(a));
                if (items.isEmpty()) throw Unsupported.INSTANCE;
                return new Compare(name, items);
            }
            case "clamp" -> {
                if (args.size() != 3) throw Unsupported.INSTANCE;
                List<Calc> items = new ArrayList<>(3);
                for (int i = 0; i < 3; i++) items.add(i != 1 && isNone(args.get(i)) ? null : sum(args.get(i)));
                return new Compare(name, items);
            }
            default -> {
                // 丸め・剰余・三角関数・累乗など: 引数の値が決まれば数で評価する（割合は割合のまま。基準に依る式は簡約しない）
                if (!absoluteOnly(f.args())) throw Unsupported.INSTANCE;
                Quantity q = LengthResolver.evaluateMath(f, Map.of());
                if (q == null) throw Unsupported.INSTANCE;
                return switch (q.dimension()) {
                    case NUMBER -> new Num(q.value(), "");
                    case PERCENT -> new Num(q.value(), "%");
                    case LENGTH -> new Num(q.value(), "px");
                    case ANGLE -> new Num(q.value(), "deg");
                    case TIME -> new Num(q.value(), "s");
                    case RESOLUTION -> new Num(q.value(), "dppx");
                };
            }
        }
    }

    /** 引数の単位が絶対の長さ・角度・時間・解像度だけか（相対の単位を仮の基準で数にしない）。 */
    private static boolean absoluteOnly(List<ComponentValue> values) {
        for (ComponentValue v : values) {
            if (v instanceof CssSyntax.Function f) {
                if (!absoluteOnly(f.args())) return false;
            } else if (v instanceof CssSyntax.Block b) {
                if (!absoluteOnly(b.body())) return false;
            } else if (CssSyntax.tokenOf(v) instanceof Token t && t.is(Type.DIMENSION)) {
                try {
                    dimension(1, t.unit().toLowerCase(Locale.ROOT));
                } catch (Unsupported e) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isNone(List<ComponentValue> arg) {
        List<ComponentValue> t = CssSyntax.trim(arg);
        return t.size() == 1 && CssSyntax.tokenOf(t.getFirst()) instanceof Token tok && tok.isIdent("none");
    }

    /** {@code <calc-sum>}。{@code +} と {@code -} は前後に空白のある区切り。 */
    private static Calc sum(List<ComponentValue> values) {
        List<ComponentValue> v = CssSyntax.trim(values);
        if (v.isEmpty()) throw Unsupported.INSTANCE;
        int[] cursor = {0};
        List<Calc> items = new ArrayList<>();
        items.add(product(v, cursor));
        while (true) {
            skipWhitespace(v, cursor);
            if (cursor[0] >= v.size()) break;
            Token op = CssSyntax.tokenOf(v.get(cursor[0]));
            if (op == null || !(op.isDelim('+') || op.isDelim('-')) || !CssSyntax.isWhitespace(v.get(cursor[0] - 1))
                    || cursor[0] + 1 >= v.size() || !CssSyntax.isWhitespace(v.get(cursor[0] + 1))) {
                throw Unsupported.INSTANCE;
            }
            cursor[0]++;
            Calc right = product(v, cursor);
            items.add(op.isDelim('-') ? new Negate(right) : right);
        }
        return items.size() == 1 ? items.getFirst() : new Sum(items);
    }

    private static Calc product(List<ComponentValue> v, int[] cursor) {
        skipWhitespace(v, cursor);
        List<Calc> items = new ArrayList<>();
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
            Calc right = term(v, cursor);
            items.add(op.isDelim('/') ? new Invert(right) : right);
        }
        return items.size() == 1 ? items.getFirst() : new Product(items);
    }

    private static Calc term(List<ComponentValue> v, int[] cursor) {
        if (cursor[0] >= v.size()) throw Unsupported.INSTANCE;
        ComponentValue c = v.get(cursor[0]++);
        if (c instanceof CssSyntax.Block b && b.open() == Type.LEFT_PAREN) return sum(b.body());
        if (c instanceof CssSyntax.Function f && LengthResolver.isMathFunction(f.name())) return function(f);
        Token t = CssSyntax.tokenOf(c);
        if (t == null) throw Unsupported.INSTANCE;
        return switch (t.type()) {
            case NUMBER -> new Num(t.number(), "");
            case PERCENTAGE -> new Num(t.number(), "%");
            case DIMENSION -> dimension(t.number(), t.unit().toLowerCase(Locale.ROOT));
            case IDENT -> switch (t.value().toLowerCase(Locale.ROOT)) {
                case "pi" -> new Num(Math.PI, "");
                case "e" -> new Num(Math.E, "");
                case "infinity" -> new Num(Double.POSITIVE_INFINITY, "");
                case "-infinity" -> new Num(Double.NEGATIVE_INFINITY, "");
                case "nan" -> new Num(Double.NaN, "");
                default -> throw Unsupported.INSTANCE;
            };
            default -> throw Unsupported.INSTANCE;
        };
    }

    /** 単位つきの数を正準の単位へ。相対の単位（算出値の字句に残らないはず）は簡約しない。 */
    private static Num dimension(double n, String unit) {
        return switch (unit) {
            case "deg" -> new Num(n, "deg");
            case "grad" -> new Num(n * 0.9, "deg");
            case "rad" -> new Num(Math.toDegrees(n), "deg");
            case "turn" -> new Num(n * 360.0, "deg");
            case "s" -> new Num(n, "s");
            case "ms" -> new Num(n / 1000.0, "s");
            case "dppx", "x" -> new Num(n, "dppx");
            case "dpi" -> new Num(n / 96.0, "dppx");
            case "dpcm" -> new Num(n * 2.54 / 96.0, "dppx");
            default -> {
                float perUnit = LengthResolver.absoluteToPixels(1f, unit);
                if (Float.isNaN(perUnit)) throw Unsupported.INSTANCE;
                yield new Num(n * perUnit, "px");
            }
        };
    }

    private static void skipWhitespace(List<ComponentValue> v, int[] cursor) {
        while (cursor[0] < v.size() && CssSyntax.isWhitespace(v.get(cursor[0]))) cursor[0]++;
    }

    // ==========================================
    // 簡約（§10.10.1）
    // ==========================================

    private static Calc simplify(Calc node) {
        return switch (node) {
            case Num n -> n;
            case Negate n -> negate(simplify(n.item()));
            case Invert i -> {
                Calc c = simplify(i.item());
                yield c instanceof Num n && n.unit().isEmpty() ? new Num(1 / n.value(), "") : new Invert(c);
            }
            case Sum s -> sum(s);
            case Product p -> product(p);
            case Compare c -> compare(c);
        };
    }

    /** 符号の反転: 数は値を、和は各項を反転し、二重の反転は外す。 */
    private static Calc negate(Calc c) {
        return switch (c) {
            case Num n -> n.scaled(-1);
            case Negate n -> n.item();
            case Sum s -> {
                List<Calc> items = new ArrayList<>(s.items().size());
                for (Calc item : s.items()) items.add(negate(item));
                yield new Sum(items);
            }
            default -> new Negate(c);
        };
    }

    /** 和: 入れ子の和を平らにし、同じ単位の数を 1 つにまとめる（割合と長さは別の項のまま。係数が 0 の項も残す）。 */
    private static Calc sum(Sum s) {
        List<Calc> flat = new ArrayList<>();
        for (Calc item : s.items()) {
            Calc c = simplify(item);
            if (c instanceof Sum inner) flat.addAll(inner.items());
            else flat.add(c);
        }
        List<Calc> out = new ArrayList<>(flat.size());
        for (Calc c : flat) {
            if (c instanceof Num n) {
                int at = indexOfUnit(out, n.unit());
                if (at >= 0) {
                    out.set(at, new Num(((Num) out.get(at)).value() + n.value(), n.unit()));
                    continue;
                }
            }
            out.add(c);
        }
        return out.size() == 1 ? out.getFirst() : new Sum(out);
    }

    private static int indexOfUnit(List<Calc> items, String unit) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i) instanceof Num n && n.unit().equals(unit)) return i;
        }
        return -1;
    }

    /**
     * 積: 数の因子を掛け合わせ、残りの 1 つの項（数・和）に掛ける。同じ単位の量どうしの商は数。それ以外（比べる関数に数を掛ける）は
     * 積のまま残す。
     */
    private static Calc product(Product p) {
        double factor = 1;
        List<Calc> rest = new ArrayList<>();
        for (Calc item : p.items()) {
            Calc c = simplify(item);
            List<Calc> parts = c instanceof Product inner ? inner.items() : List.of(c);
            for (Calc part : parts) {
                if (part instanceof Num n && n.unit().isEmpty()) factor *= n.value();
                else rest.add(part);
            }
        }
        if (rest.size() == 2 && rest.get(0) instanceof Num a && rest.get(1) instanceof Invert inv
                && inv.item() instanceof Num b && a.unit().equals(b.unit())) {
            return new Num(factor * a.value() / b.value(), "");
        }
        if (rest.isEmpty()) return new Num(factor, "");
        if (rest.size() == 1) {
            Calc only = rest.getFirst();
            if (factor == 1) return only;
            if (only instanceof Num n) return n.scaled(factor);
            if (only instanceof Sum s && s.items().stream().allMatch(i -> i instanceof Num)) {
                List<Calc> scaled = new ArrayList<>(s.items().size());
                for (Calc i : s.items()) scaled.add(((Num) i).scaled(factor));
                return new Sum(scaled);
            }
        }
        List<Calc> out = new ArrayList<>(rest.size() + 1);
        if (factor != 1) out.add(new Num(factor, ""));
        out.addAll(rest);
        return out.size() == 1 ? out.getFirst() : new Product(out);
    }

    /**
     * 比べる関数: 引数が全て同じ単位の数なら値を決める。単位が混ざれば、同じ単位の数の引数だけを 1 つにまとめ、比べる関数のまま残す
     * （割合の基準が決まるまで、割合と長さの大小は分からない）。
     */
    private static Calc compare(Compare c) {
        List<Calc> args = new ArrayList<>(c.args().size());
        for (Calc a : c.args()) args.add(a == null ? null : simplify(a));
        if (c.name().equals("clamp")) {
            Calc low = args.get(0), val = args.get(1), high = args.get(2);
            if (val instanceof Num v && (low == null || low instanceof Num l && l.unit().equals(v.unit()))
                    && (high == null || high instanceof Num h && h.unit().equals(v.unit()))) {
                double r = v.value();
                if (high != null) r = Math.min(r, ((Num) high).value());
                if (low != null) r = Math.max(((Num) low).value(), r);
                return new Num(r, v.unit());
            }
            return new Compare("clamp", args);
        }
        boolean min = c.name().equals("min");
        List<Calc> out = new ArrayList<>(args.size());
        for (Calc a : args) {
            if (a instanceof Num n) {
                int at = indexOfUnit(out, n.unit());
                if (at >= 0) {
                    double prev = ((Num) out.get(at)).value();
                    double r = Double.isNaN(prev) || Double.isNaN(n.value()) ? Double.NaN
                            : min ? Math.min(prev, n.value()) : Math.max(prev, n.value());
                    out.set(at, new Num(r, n.unit()));
                    continue;
                }
            }
            out.add(a);
        }
        return out.size() == 1 ? out.getFirst() : new Compare(c.name(), out);
    }

    /** 簡約した木が型の合う式か（積に単位つきの量が 2 つ残る・単位つきの量の逆数は書けない）。合わなければ書いたまま残す。 */
    private static void checkTypes(Calc node) {
        switch (node) {
            case Num n -> { }
            case Negate n -> checkTypes(n.item());
            case Invert i -> {
                if (!(i.item() instanceof Num n) || !n.unit().isEmpty()) throw Unsupported.INSTANCE;
            }
            case Sum s -> s.items().forEach(CalcSimplifier::checkTypes);
            case Product p -> {
                int unitful = 0;
                for (Calc item : p.items()) {
                    checkTypes(item);
                    if (!(item instanceof Num n && n.unit().isEmpty())) unitful++;
                }
                if (unitful > 1) throw Unsupported.INSTANCE;
            }
            case Compare c -> {
                for (Calc a : c.args()) if (a != null) checkTypes(a);
            }
        }
    }

    // ==========================================
    // 書き出し（§10.13）
    // ==========================================

    /** 最上位の数式: 演算の節は {@code calc()} に包み、比べる関数はその名前で書く。引数の外側の括弧は外す。 */
    private static String serializeFunction(Calc root) {
        StringBuilder s = new StringBuilder();
        if (root instanceof Compare c) {
            s.append(c.name()).append('(');
            for (int i = 0; i < c.args().size(); i++) {
                if (i > 0) s.append(", ");
                Calc a = c.args().get(i);
                s.append(a == null ? "none" : unwrapped(serialize(a)));
            }
        } else {
            s.append("calc(").append(unwrapped(serialize(root)));
        }
        return s.append(')').toString();
    }

    private static String unwrapped(String s) {
        return s.startsWith("(") && s.endsWith(")") ? s.substring(1, s.length() - 1) : s;
    }

    private static String serialize(Calc node) {
        return switch (node) {
            case Num n -> finite(n.value()) + n.unit();
            case Compare c -> serializeFunction(c);
            case Negate n -> "(-1 * " + serialize(n.item()) + ")";
            case Invert i -> "(1 / " + serialize(i.item()) + ")";
            case Sum sum -> {
                List<Calc> items = sorted(sum.items());
                StringBuilder s = new StringBuilder("(").append(serialize(items.getFirst()));
                for (Calc c : items.subList(1, items.size())) {
                    if (c instanceof Negate n) s.append(" - ").append(serialize(n.item()));
                    else if (c instanceof Num n && n.value() < 0) {
                        s.append(" - ").append(serialize(n.scaled(-1)));
                    } else s.append(" + ").append(serialize(c));
                }
                yield s.append(')').toString();
            }
            case Product p -> {
                List<Calc> items = sorted(p.items());
                StringBuilder s = new StringBuilder("(").append(serialize(items.getFirst()));
                for (Calc c : items.subList(1, items.size())) {
                    if (c instanceof Invert i) s.append(" / ").append(serialize(i.item()));
                    else s.append(" * ").append(serialize(c));
                }
                yield s.append(')').toString();
            }
        };
    }

    /** 和と積の項の並び（§10.13: 数、割合、単位の名前の順の量、それ以外は元の順）。 */
    private static List<Calc> sorted(List<Calc> items) {
        List<Calc> out = new ArrayList<>(items);
        out.sort(Comparator.comparingInt(CalcSimplifier::rank).thenComparing(c -> c instanceof Num n ? n.unit() : ""));
        return out;
    }

    private static int rank(Calc c) {
        if (!(c instanceof Num n)) return 3;
        return n.unit().isEmpty() ? 0 : n.unit().equals("%") ? 1 : 2;
    }

    private static boolean nonNegative(String property, Boolean[] memo) {
        if (memo[0] == null) {
            PropertyRegistry.Property p = PropertyRegistry.get(property);
            memo[0] = p != null && p.grammar() != null && ValueGrammar.lengthsNonNegative(p.grammar().root());
        }
        return memo[0];
    }

    /** CSS の数の書き方（有効数字 6 桁。{@code -0} は {@code 0}）。無限大と NaN は書かない（式を書いたまま残す）。 */
    private static String finite(double v) {
        if (!Double.isFinite(v)) throw Unsupported.INSTANCE;
        if (v == 0) return "0";
        double abs = Math.abs(v);
        int digits = abs >= 1e5 ? 0 : abs >= 1 ? 6 - (int) Math.floor(Math.log10(abs)) - 1 : 6;
        String s = CssNumbers.trimmed(v, Math.max(0, Math.min(7, digits)));
        return s.equals("-0") ? "0" : s;
    }
}
