package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.CssMath.Call;
import com.nishiyu.enderframelib.core.css.CssMath.Node;
import com.nishiyu.enderframelib.core.css.LengthResolver.Dimension;
import com.nishiyu.enderframelib.core.css.LengthResolver.Metrics;
import com.nishiyu.enderframelib.core.css.LengthResolver.Quantity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 数式の関数の値（{@link CssMath} の木の {@link Call} を解く。CSS Values 4 §10.2〜§10.8。M8-4 ① で {@code LengthResolver} の評価器から
 * 移した）。比べる関数・丸め・剰余・三角関数・累乗・指数と対数・符号。引数の次元が合わなければ null。
 */
final class CssMathFunctions {
    private CssMathFunctions() {}

    static Quantity evaluate(Call c, Metrics metrics, Map<String, Double> keywords) {
        List<Node> args = c.args();
        return switch (c.fn()) {
            case MIN, MAX -> minMax(c.fn() == CssMath.Fn.MIN, all(args, metrics, keywords));
            case CLAMP -> clamp(args, metrics, keywords);
            case ROUND -> round(c.strategy() == null ? "nearest" : c.strategy(), all(args, metrics, keywords));
            case MOD, REM -> modRem(c.fn() == CssMath.Fn.REM, all(args, metrics, keywords));
            case SIN, COS, TAN -> trig(c.fn(), one(args, metrics, keywords));
            case ASIN, ACOS, ATAN -> inverseTrig(c.fn(), one(args, metrics, keywords));
            case ATAN2 -> atan2(all(args, metrics, keywords));
            case POW -> {
                List<Quantity> q = all(args, metrics, keywords);
                yield q == null || !numbers(q) ? null : new Quantity(Math.pow(q.get(0).value(), q.get(1).value()), Dimension.NUMBER);
            }
            case SQRT -> number(one(args, metrics, keywords), Math::sqrt);
            case EXP -> number(one(args, metrics, keywords), Math::exp);
            case HYPOT -> hypot(all(args, metrics, keywords));
            case LOG -> {
                List<Quantity> q = all(args, metrics, keywords);
                if (q == null || !numbers(q)) yield null;
                double v = q.getFirst().value();
                yield new Quantity(q.size() == 2 ? Math.log(v) / Math.log(q.get(1).value()) : Math.log(v), Dimension.NUMBER);
            }
            case ABS -> {
                Quantity q = one(args, metrics, keywords);
                yield q == null ? null : new Quantity(Math.abs(q.value()), q.dimension());
            }
            case SIGN -> {
                Quantity q = one(args, metrics, keywords);
                yield q == null ? null : new Quantity(Math.signum(q.value()), Dimension.NUMBER);
            }
        };
    }

    private static Quantity one(List<Node> args, Metrics metrics, Map<String, Double> keywords) {
        return CssMath.evaluate(args.getFirst(), metrics, keywords);
    }

    private static List<Quantity> all(List<Node> args, Metrics metrics, Map<String, Double> keywords) {
        List<Quantity> out = new ArrayList<>(args.size());
        for (Node a : args) {
            Quantity q = CssMath.evaluate(a, metrics, keywords);
            if (q == null) return null;
            out.add(q);
        }
        return out;
    }

    private static boolean sameDimension(List<Quantity> q) {
        for (Quantity next : q) if (next.dimension() != q.getFirst().dimension()) return false;
        return true;
    }

    private static boolean numbers(List<Quantity> q) {
        for (Quantity next : q) if (next.dimension() != Dimension.NUMBER) return false;
        return true;
    }

    private static Quantity number(Quantity q, java.util.function.DoubleUnaryOperator op) {
        return q != null && q.dimension() == Dimension.NUMBER ? new Quantity(op.applyAsDouble(q.value()), Dimension.NUMBER) : null;
    }

    private static Quantity minMax(boolean min, List<Quantity> q) {
        if (q == null || q.isEmpty() || !sameDimension(q)) return null;
        double result = q.getFirst().value();
        for (Quantity next : q) {
            if (Double.isNaN(next.value())) return new Quantity(Double.NaN, q.getFirst().dimension());
            result = min ? Math.min(result, next.value()) : Math.max(result, next.value());
        }
        return new Quantity(result, q.getFirst().dimension());
    }

    /** {@code clamp(MIN, VAL, MAX)} は {@code max(MIN, min(VAL, MAX))}。{@code none}（null）は片側を外す。 */
    private static Quantity clamp(List<Node> args, Metrics metrics, Map<String, Double> keywords) {
        Quantity value = CssMath.evaluate(args.get(1), metrics, keywords);
        Quantity low = args.get(0) == null ? null : CssMath.evaluate(args.get(0), metrics, keywords);
        Quantity high = args.get(2) == null ? null : CssMath.evaluate(args.get(2), metrics, keywords);
        if (value == null || (low == null && args.get(0) != null) || (high == null && args.get(2) != null)) return null;
        if ((low != null && low.dimension() != value.dimension()) || (high != null && high.dimension() != value.dimension())) {
            return null;
        }
        double result = value.value();
        if (high != null) result = Math.min(result, high.value());
        if (low != null) result = Math.max(low.value(), result);
        return new Quantity(result, value.dimension());
    }

    /** {@code round(<strategy>?, A, B?)}。B は A が数のときだけ省ける（1）。 */
    private static Quantity round(String strategy, List<Quantity> q) {
        if (q == null || q.isEmpty() || q.size() > 2) return null;
        Quantity a = q.getFirst();
        Quantity b = q.size() == 2 ? q.get(1) : new Quantity(1, Dimension.NUMBER);
        if (q.size() == 1 && a.dimension() != Dimension.NUMBER) return null;
        if (a.dimension() != b.dimension()) return null;
        return new Quantity(roundTo(strategy, a.value(), b.value()), a.dimension());
    }

    static double roundTo(String strategy, double a, double step) {
        if (Double.isNaN(a) || Double.isNaN(step) || step == 0 || Double.isInfinite(a) && Double.isInfinite(step)) {
            return Double.NaN;
        }
        if (Double.isInfinite(step)) {
            // 無限大の刻みへの丸め（Values 4 §10.3）。丸め先は 0 か ±無限大
            return switch (strategy) {
                case "up" -> a > 0 ? Double.POSITIVE_INFINITY : a == 0 ? a : 0.0;
                case "down" -> a < 0 ? Double.NEGATIVE_INFINITY : a == 0 ? a : 0.0;
                default -> a == 0 ? a : 0.0;
            };
        }
        if (Double.isInfinite(a)) return a;
        double s = Math.abs(step);
        double q = a / s;
        double rounded = switch (strategy) {
            case "up" -> Math.ceil(q);
            case "down" -> Math.floor(q);
            case "to-zero" -> q < 0 ? Math.ceil(q) : Math.floor(q);
            // nearest は中間値を正の無限大の側へ丸める（Math.round と同じ）
            default -> Math.floor(q + 0.5);
        };
        return rounded * s;
    }

    /** {@code mod()} は割る数と同じ符号、{@code rem()} は割られる数と同じ符号の余り。 */
    private static Quantity modRem(boolean rem, List<Quantity> q) {
        if (q == null || q.size() != 2 || !sameDimension(q)) return null;
        double a = q.get(0).value();
        double b = q.get(1).value();
        double result;
        if (b == 0 || Double.isInfinite(a) || Double.isNaN(a) || Double.isNaN(b)) {
            result = Double.NaN;
        } else if (Double.isInfinite(b)) {
            boolean sameSign = (a < 0) == (b < 0) || a == 0;
            result = rem || sameSign ? a : Double.NaN;
        } else if (rem) {
            result = a % b;
        } else {
            result = a - b * Math.floor(a / b);
        }
        return new Quantity(result, q.get(0).dimension());
    }

    private static Quantity trig(CssMath.Fn fn, Quantity q) {
        if (q == null) return null;
        double radians;
        if (q.dimension() == Dimension.ANGLE) radians = Math.toRadians(q.value());
        else if (q.dimension() == Dimension.NUMBER) radians = q.value();
        else return null;
        double r = switch (fn) {
            case SIN -> Math.sin(radians);
            case COS -> Math.cos(radians);
            default -> Math.tan(radians);
        };
        return new Quantity(r, Dimension.NUMBER);
    }

    private static Quantity inverseTrig(CssMath.Fn fn, Quantity q) {
        if (q == null || q.dimension() != Dimension.NUMBER) return null;
        double radians = switch (fn) {
            case ASIN -> Math.asin(q.value());
            case ACOS -> Math.acos(q.value());
            default -> Math.atan(q.value());
        };
        return new Quantity(Math.toDegrees(radians), Dimension.ANGLE);
    }

    private static Quantity atan2(List<Quantity> q) {
        if (q == null || q.size() != 2 || !sameDimension(q) || q.getFirst().dimension() == Dimension.PERCENT) return null;
        return new Quantity(Math.toDegrees(Math.atan2(q.get(0).value(), q.get(1).value())), Dimension.ANGLE);
    }

    private static Quantity hypot(List<Quantity> q) {
        if (q == null || q.isEmpty() || !sameDimension(q)) return null;
        double sum = 0;
        for (Quantity next : q) sum += next.value() * next.value();
        return new Quantity(Math.sqrt(sum), q.getFirst().dimension());
    }
}
