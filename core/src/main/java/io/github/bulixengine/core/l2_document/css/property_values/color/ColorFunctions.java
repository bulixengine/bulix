package io.github.bulixengine.core.l2_document.css.property_values.color;

import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Type;

import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssMath;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.NumericValues;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** CSS の色の関数（{@code rgb()}・{@code hsl()}・{@code hwb()}・{@code lab()}・{@code lch()}・{@code oklab()}・{@code oklch()}・{@code color()}・
 * {@code color-mix()}・{@code light-dark()}・相対色）を色の値に解く。{@link ColorParser} から分けた（BX-242）。 */
public final class ColorFunctions {

    private ColorFunctions() {}

    /** {@link ColorParser#mixer} の本体。読めなければ {@code oklab}。 */
    /** 2 色（ARGB）を Oklab で混ぜる（{@link ColorParser#OKLAB}）。 */
    static int mixOklab(int from, int to, double t) {
        return mix(ColorValue.fromArgb(from), ColorValue.fromArgb(to), 1 - t, t, Interpolation.OKLAB, 1.0).toArgb();
    }

    // ==========================================
    // 関数（rgb / hsl / hwb / lab / lch / oklab / oklch / color / color-mix）
    // ==========================================

    static ColorValue parseFunction(CssSyntax.Function f) {
        return switch (f.name().toLowerCase(Locale.ROOT)) {
            case "rgb", "rgba" -> parseRgb(f);
            case "hsl", "hsla" -> parsePolarOrLab(f, ColorSpace.HSL);
            case "hwb" -> parsePolarOrLab(f, ColorSpace.HWB);
            case "lab" -> parsePolarOrLab(f, ColorSpace.LAB);
            case "lch" -> parsePolarOrLab(f, ColorSpace.LCH);
            case "oklab" -> parsePolarOrLab(f, ColorSpace.OKLAB);
            case "oklch" -> parsePolarOrLab(f, ColorSpace.OKLCH);
            case "color" -> parseColorFunction(f);
            case "color-mix" -> parseColorMix(f);
            case "light-dark" -> parseLightDark(f);
            default -> null;
        };
    }

    /** {@code light-dark(<light>, <dark>)}。このエンジンは明るい配色（color-scheme: light）なので前者を選ぶ。 */
    static ColorValue parseLightDark(CssSyntax.Function f) {
        List<List<ComponentValue>> args = CssSyntax.split(f.args(), Type.COMMA);
        if (args.size() != 2) return null;
        ColorValue light = parseColorArgument(args.get(0));
        ColorValue dark = parseColorArgument(args.get(1));
        return light == null || dark == null ? null : light;
    }

    /** 引数の列（空白区切り）を 1 つの色として読む。 */
    static ColorValue parseColorArgument(List<ComponentValue> arg) {
        List<ComponentValue> v = CssSyntax.trim(arg);
        return v.size() == 1 ? color(v.getFirst()) : null;
    }

    /** 値 1 つを色として読む（関数は色空間と {@code none} を保ったまま。{@code currentcolor}・グラデーション・色でないものは null）。 */
    public static ColorValue color(ComponentValue v) {
        if (v instanceof CssSyntax.Function f) return parseFunction(f);
        long parsed = ColorParser.parseValue(v);
        return parsed == ColorParser.INVALID ? null : ColorValue.fromArgb((int) parsed);
    }

    /**
     * 古い書き方の色か（CSS Color 4 §12: 名前・16 進・{@code rgb()}・{@code hsl()}・{@code hwb()}）。全部が古い書き方なら既定の補間は sRGB、1 つでも
     * 違えば Oklab（{@code currentcolor} は古い書き方として扱う）。相対色と {@code color-mix()} は新しい書き方。
     */
    public static boolean legacy(ComponentValue v) {
        if (!(v instanceof CssSyntax.Function f)) return true;
        return switch (f.name().toLowerCase(Locale.ROOT)) {
            case "rgb", "rgba", "hsl", "hsla", "hwb" -> {
                Token first = CssSyntax.trim(f.args()).isEmpty() ? null : CssSyntax.tokenOf(CssSyntax.trim(f.args()).getFirst());
                yield first == null || !first.isIdent("from");
            }
            case "light-dark" -> CssSyntax.split(f.args(), Type.COMMA).stream().map(CssSyntax::trim).allMatch(a -> a.size() == 1 && legacy(a.getFirst()));
            default -> false;
        };
    }

    /** 端の 2 色を補間空間へ 1 度だけ移した混ぜ方（グラデーションの 1 区間。{@code t} は 0 で前の色、1 で後ろの色）。 */
    public static java.util.function.DoubleFunction<ColorValue> between(ColorValue from, ColorValue to, Interpolation in) {
        ColorValue a = ColorSpaces.convertKeepingMissing(from, in.space()), b = ColorSpaces.convertKeepingMissing(to, in.space());
        return t -> mix(a, b, 1 - t, t, in, 1.0);
    }

    /** 成分の 1 つの書き方。 */
    private enum Channel {
        /** 数または割合。{@code percentOf} は 100% に当たる値。 */
        VALUE,
        /** 色相（数＝度、または角度）。 */
        HUE,
        /** アルファ（数 0〜1 または割合）。 */
        ALPHA
    }

    /** {@code (<chan> <chan> <chan> [/ <alpha>])} を解く（相対色の {@code from} も読む）。 */
    private static final class ChannelParser {
        final Map<String, Double> keywords = new HashMap<>();

        /** 空白区切り（旧式はカンマ）の成分の列から、成分 3 つとアルファを取り出す。 */
        List<List<ComponentValue>> split(List<ComponentValue> body, boolean legacyAllowed) {
            List<List<ComponentValue>> result = new ArrayList<>();
            boolean hasComma = false;
            for (ComponentValue v : body) {
                if (CssSyntax.isToken(v, Type.COMMA)) hasComma = true;
            }
            if (hasComma) {
                if (!legacyAllowed) return null;
                for (List<ComponentValue> part : CssSyntax.split(body, Type.COMMA)) result.add(part);
                if (result.size() != 3 && result.size() != 4) return null;
                while (result.size() < 4) result.add(null);
                return result;
            }
            List<ComponentValue> main = body;
            List<ComponentValue> alpha = null;
            for (int i = 0; i < body.size(); i++) {
                Token t = CssSyntax.tokenOf(body.get(i));
                if (t != null && t.isDelim('/')) {
                    main = body.subList(0, i);
                    alpha = CssSyntax.trim(body.subList(i + 1, body.size()));
                    if (alpha.isEmpty()) return null;
                    break;
                }
            }
            List<List<ComponentValue>> channels = CssSyntax.splitOnWhitespace(main);
            // 空白で分けた 1 成分は 1 つの値（calc(a + b) のような関数は 1 つのコンポーネント値）
            if (channels.size() != 3) return null;
            result.addAll(channels);
            result.add(alpha);
            return result;
        }

        /**
         * 成分を読む。{@code none} は NaN、読めなければ null。
         *
         * @param percentOf 割合 100% に当たる値（色相とアルファでは使わない）
         */
        Double read(List<ComponentValue> arg, Channel kind, double percentOf) {
            if (arg == null) return kind == Channel.ALPHA ? 1.0 : null;
            List<ComponentValue> v = CssSyntax.trim(arg);
            if (v.size() != 1) return null;
            ComponentValue only = v.getFirst();
            if (only instanceof CssSyntax.Function f) {
                LengthResolver.Quantity q = CssMath.evaluate(f, CssMath.Env.typeCheck(keywords));
                return q == null ? null : fromQuantity(q, kind, percentOf);
            }
            Token t = CssSyntax.tokenOf(only);
            if (t == null) return null;
            switch (t.type()) {
                case NUMBER:
                    return kind == Channel.HUE ? t.number() : t.number();
                case PERCENTAGE:
                    if (kind == Channel.HUE) return null;
                    return kind == Channel.ALPHA ? t.number() / 100.0 : t.number() / 100.0 * percentOf;
                case DIMENSION:
                    if (kind != Channel.HUE) return null;
                    return CssUnits.degrees(t.number(), t.unit());
                case IDENT:
                    String name = t.value().toLowerCase(Locale.ROOT);
                    if (name.equals("none")) return Double.NaN;
                    return keywords.get(name);
                default:
                    return null;
            }
        }

        private static Double fromQuantity(LengthResolver.Quantity q, Channel kind, double percentOf) {
            return switch (q.dimension()) {
                case NUMBER -> q.value();
                case PERCENT -> kind == Channel.ALPHA ? q.value() / 100.0
                        : kind == Channel.HUE ? null : q.value() / 100.0 * percentOf;
                case ANGLE -> kind == Channel.HUE ? q.value() : null;
                default -> null;
            };
        }
    }

    /** {@code rgb()} / {@code rgba()}。旧式（カンマ）は 3 成分とも数、または 3 成分とも割合。 */
    static ColorValue parseRgb(CssSyntax.Function f) {
        ChannelParser parser = new ChannelParser();
        List<ComponentValue> body = prepareBody(f, parser, ColorSpace.SRGB);
        if (body == null) return null;
        boolean legacy = body.stream().anyMatch(v -> CssSyntax.isToken(v, Type.COMMA));
        List<List<ComponentValue>> parts = parser.split(body, true);
        if (parts == null) return null;

        if (legacy) {
            boolean percents = isPercentage(parts.get(0));
            for (int i = 0; i < 3; i++) {
                if (isPercentage(parts.get(i)) != percents || isNone(parts.get(i))) return null;
            }
        }
        Double r = parser.read(parts.get(0), Channel.VALUE, 255);
        Double g = parser.read(parts.get(1), Channel.VALUE, 255);
        Double b = parser.read(parts.get(2), Channel.VALUE, 255);
        Double a = parser.read(parts.get(3), Channel.ALPHA, 1);
        if (r == null || g == null || b == null || a == null) return null;
        return new ColorValue(ColorSpace.SRGB, r / 255.0, g / 255.0, b / 255.0, a);
    }

    static boolean isPercentage(List<ComponentValue> arg) {
        List<ComponentValue> v = CssSyntax.trim(arg);
        return v.size() == 1 && CssSyntax.isToken(v.getFirst(), Type.PERCENTAGE);
    }

    static boolean isNone(List<ComponentValue> arg) {
        List<ComponentValue> v = CssSyntax.trim(arg);
        return v.size() == 1 && CssSyntax.tokenOf(v.getFirst()) != null && CssSyntax.tokenOf(v.getFirst()).isIdent("none");
    }

    /**
     * hsl / hwb / lab / lch / oklab / oklch。hsl の旧式（カンマ）は {@code s} と {@code l} が割合。
     * 内部の成分は {@link Color} の尺度（hsl・hwb の s / l / w / b は 0〜100）。
     */
    static ColorValue parsePolarOrLab(CssSyntax.Function f, ColorSpace space) {
        ChannelParser parser = new ChannelParser();
        List<ComponentValue> body = prepareBody(f, parser, space);
        if (body == null) return null;
        boolean legacyAllowed = space == ColorSpace.HSL;
        List<List<ComponentValue>> parts = parser.split(body, legacyAllowed);
        if (parts == null) return null;
        boolean legacy = legacyAllowed && body.stream().anyMatch(v -> CssSyntax.isToken(v, Type.COMMA));
        if (legacy && (!isPercentage(parts.get(1)) || !isPercentage(parts.get(2)))) return null;

        Double c0;
        Double c1;
        Double c2;
        switch (space) {
            case HSL, HWB -> {
                c0 = parser.read(parts.get(0), Channel.HUE, 0);
                c1 = parser.read(parts.get(1), Channel.VALUE, 100);
                c2 = parser.read(parts.get(2), Channel.VALUE, 100);
            }
            case LAB -> {
                c0 = parser.read(parts.get(0), Channel.VALUE, 100);
                c1 = parser.read(parts.get(1), Channel.VALUE, 125);
                c2 = parser.read(parts.get(2), Channel.VALUE, 125);
            }
            case LCH -> {
                c0 = parser.read(parts.get(0), Channel.VALUE, 100);
                c1 = parser.read(parts.get(1), Channel.VALUE, 150);
                c2 = parser.read(parts.get(2), Channel.HUE, 0);
            }
            case OKLAB -> {
                c0 = parser.read(parts.get(0), Channel.VALUE, 1);
                c1 = parser.read(parts.get(1), Channel.VALUE, 0.4);
                c2 = parser.read(parts.get(2), Channel.VALUE, 0.4);
            }
            default -> { // OKLCH
                c0 = parser.read(parts.get(0), Channel.VALUE, 1);
                c1 = parser.read(parts.get(1), Channel.VALUE, 0.4);
                c2 = parser.read(parts.get(2), Channel.HUE, 0);
            }
        }
        Double a = parser.read(parts.get(3), Channel.ALPHA, 1);
        if (c0 == null || c1 == null || c2 == null || a == null) return null;
        return new ColorValue(space, c0, c1, c2, a);
    }

    /** {@code color(<space> c1 c2 c3 [/ a])}。成分は数か割合（100% = 1）。 */
    static ColorValue parseColorFunction(CssSyntax.Function f) {
        ChannelParser parser = new ChannelParser();
        List<ComponentValue> body = new ArrayList<>(CssSyntax.trim(f.args()));
        ColorValue origin = null;
        if (!body.isEmpty() && CssSyntax.tokenOf(body.getFirst()) != null && CssSyntax.tokenOf(body.getFirst()).isIdent("from")) {
            int[] used = {1};
            origin = readOrigin(body, used);
            if (origin == null) return null;
            body = new ArrayList<>(body.subList(used[0], body.size()));
        }
        body = new ArrayList<>(CssSyntax.trim(body));
        if (body.isEmpty() || !(CssSyntax.tokenOf(body.getFirst()) != null && CssSyntax.tokenOf(body.getFirst()).is(Type.IDENT))) {
            return null;
        }
        String name = CssSyntax.tokenOf(body.getFirst()).value();
        ColorSpace space = ColorSpace.of(name);
        if (space == null || space.hueIndex() >= 0 || space == ColorSpace.LAB || space == ColorSpace.OKLAB) return null;
        List<ComponentValue> rest = body.subList(1, body.size());
        if (origin != null) bindKeywords(parser, origin, space, true);

        List<List<ComponentValue>> parts = parser.split(rest, false);
        if (parts == null) return null;
        Double c0 = parser.read(parts.get(0), Channel.VALUE, 1);
        Double c1 = parser.read(parts.get(1), Channel.VALUE, 1);
        Double c2 = parser.read(parts.get(2), Channel.VALUE, 1);
        Double a = parser.read(parts.get(3), Channel.ALPHA, 1);
        if (c0 == null || c1 == null || c2 == null || a == null) return null;
        return new ColorValue(space, c0, c1, c2, a);
    }

    /**
     * 相対色なら {@code from <color>} を読み、残りを返して成分の名前（{@code r} / {@code h} など）を
     * パーサに束ねる。相対色でなければ引数の全体を返す。構文が壊れていれば null。
     */
    static List<ComponentValue> prepareBody(CssSyntax.Function f, ChannelParser parser, ColorSpace space) {
        List<ComponentValue> body = new ArrayList<>(CssSyntax.trim(f.args()));
        if (!body.isEmpty() && CssSyntax.tokenOf(body.getFirst()) != null
                && CssSyntax.tokenOf(body.getFirst()).isIdent("from")) {
            int[] used = {1};
            ColorValue origin = readOrigin(body, used);
            if (origin == null) return null;
            bindKeywords(parser, origin, space, false);
            return new ArrayList<>(body.subList(used[0], body.size()));
        }
        return body;
    }

    /** {@code from} の次にある色（1 つのコンポーネント値）を読む。{@code used[0]} は読み終えた位置。 */
    static ColorValue readOrigin(List<ComponentValue> body, int[] used) {
        int i = used[0];
        while (i < body.size() && CssSyntax.isWhitespace(body.get(i))) i++;
        if (i >= body.size()) return null;
        ComponentValue v = body.get(i);
        ColorValue color;
        if (v instanceof CssSyntax.Function fn) {
            color = parseFunction(fn);
        } else {
            long parsed = ColorParser.parseValue(v);
            color = parsed == ColorParser.INVALID ? null : ColorValue.fromArgb((int) parsed);
        }
        used[0] = i + 1;
        return color;
    }

    /** 相対色の成分の名前に、元の色をその関数の空間へ変換した値を束ねる。 */
    static void bindKeywords(ChannelParser parser, ColorValue origin, ColorSpace target, boolean colorFunction) {
        ColorValue c = ColorSpaces.convert(origin.withoutMissing(), target);
        String[] names = switch (target) {
            case HSL -> new String[]{"h", "s", "l"};
            case HWB -> new String[]{"h", "w", "b"};
            case LAB, OKLAB -> new String[]{"l", "a", "b"};
            case LCH, OKLCH -> new String[]{"l", "c", "h"};
            case XYZ_D50, XYZ_D65 -> new String[]{"x", "y", "z"};
            default -> new String[]{"r", "g", "b"};
        };
        double scale = target == ColorSpace.SRGB && !colorFunction ? 255.0 : 1.0;
        for (int i = 0; i < 3; i++) {
            parser.keywords.put(names[i], c.component(i) * (i < 3 && target == ColorSpace.SRGB && !colorFunction ? scale : 1.0));
        }
        parser.keywords.put("alpha", Double.isNaN(origin.alpha()) ? 0 : origin.alpha());
    }

    // ---- color-mix()

    /** 補間の空間と、極座標の空間での色相の補間方法。 */
    public record Interpolation(ColorSpace space, String hueMethod) {
        /** 既定の補間（新しい書き方の色。CSS Color 4 §12.1）。 */
        public static final Interpolation OKLAB = new Interpolation(ColorSpace.OKLAB, "shorter");

        /** {@code oklch longer hue} のような {@code in} の後ろの書き方を読む。読めなければ null。 */
        static Interpolation parse(String text) {
            return parse(CssSyntax.splitOnWhitespace(CssSyntax.parseComponentValues(text)));
        }

        /** {@link #parse(String)} の、空白で区切った語 {@code words} の版。 */
        public static Interpolation parse(List<List<ComponentValue>> words) {
            if (words.isEmpty()) return null;
            Token first = CssSyntax.tokenOf(words.getFirst().getFirst());
            if (first == null || first.type() != Type.IDENT) return null;
            ColorSpace space = ColorSpace.of(first.value());
            if (space == null) return null;
            String method = "shorter";
            if (words.size() > 1) {
                if (space.hueIndex() < 0 || words.size() != 3) return null;
                Token m = CssSyntax.tokenOf(words.get(1).getFirst());
                Token hue = CssSyntax.tokenOf(words.get(2).getFirst());
                if (m == null || hue == null || !hue.isIdent("hue")) return null;
                method = m.value().toLowerCase(Locale.ROOT);
                if (!List.of("shorter", "longer", "increasing", "decreasing").contains(method)) return null;
            }
            return new Interpolation(space, method);
        }
    }

    /** {@code color-mix(in <space> [<hue> hue]?, <color> <pct>?, <color> <pct>?)}。 */
    static ColorValue parseColorMix(CssSyntax.Function f) {
        List<List<ComponentValue>> args = CssSyntax.split(f.args(), Type.COMMA);
        if (args.size() != 3) return null;
        List<List<ComponentValue>> head = CssSyntax.splitOnWhitespace(args.get(0));
        if (head.size() < 2 || CssSyntax.tokenOf(head.getFirst().getFirst()) == null
                || !CssSyntax.tokenOf(head.getFirst().getFirst()).isIdent("in")) {
            return null;
        }
        StringBuilder spec = new StringBuilder();
        for (int i = 1; i < head.size(); i++) spec.append(CssSyntax.serialize(head.get(i))).append(' ');
        Interpolation interpolation = Interpolation.parse(spec.toString().trim());
        if (interpolation == null) return null;

        ColorValue[] colors = new ColorValue[2];
        double[] percents = {Double.NaN, Double.NaN};
        for (int i = 0; i < 2; i++) {
            List<List<ComponentValue>> parts = CssSyntax.splitOnWhitespace(args.get(i + 1));
            List<ComponentValue> colorPart = null;
            for (List<ComponentValue> part : parts) {
                double percent = part.size() == 1 ? NumericValues.percent(part.getFirst()) : Double.NaN;
                if (!Double.isNaN(percent)) {
                    if (!Double.isNaN(percents[i])) return null;
                    percents[i] = NumericValues.isMath(part.getFirst()) ? Math.clamp(percent, 0, 100) : percent;
                } else if (colorPart == null) {
                    colorPart = part;
                } else {
                    return null;
                }
            }
            if (colorPart == null) return null;
            colors[i] = parseColorArgument(colorPart);
            if (colors[i] == null || percents[i] < 0 || percents[i] > 100) return null;
        }

        double p1 = percents[0];
        double p2 = percents[1];
        if (Double.isNaN(p1) && Double.isNaN(p2)) {
            p1 = 50;
            p2 = 50;
        } else if (Double.isNaN(p1)) {
            p1 = 100 - p2;
        } else if (Double.isNaN(p2)) {
            p2 = 100 - p1;
        }
        double sum = p1 + p2;
        if (sum <= 0) return null;
        // 合計が 100% を超えれば正規化し、満たなければ残りを透明として足す（アルファを掛ける）
        double alphaMultiplier = sum < 100 ? sum / 100.0 : 1.0;
        return mix(colors[0], colors[1], p1 / sum, p2 / sum, interpolation, alphaMultiplier);
    }

    /**
     * 2 色を補間空間で混ぜる（CSS ColorValue 4 §12）。アルファを掛けた値（premultiplied）で補間し、
     * 欠けた成分は相手の値を使い、色相は {@code hueMethod} に従って寄せる。
     *
     * @param w1 色 1 の重み、{@param w2} は色 2 の重み（合計 1）
     */
    static ColorValue mix(ColorValue a, ColorValue b, double w1, double w2, Interpolation interpolation, double alphaMultiplier) {
        ColorSpace space = interpolation.space();
        ColorValue ca = ColorSpaces.convertKeepingMissing(a, space);
        ColorValue cb = ColorSpaces.convertKeepingMissing(b, space);

        double alphaA = ca.alpha();
        double alphaB = cb.alpha();
        double alpha;
        if (Double.isNaN(alphaA) && Double.isNaN(alphaB)) alpha = Double.NaN;
        else {
            double aa = Double.isNaN(alphaA) ? alphaB : alphaA;
            double ab = Double.isNaN(alphaB) ? alphaA : alphaB;
            alpha = aa * w1 + ab * w2;
            alphaA = aa;
            alphaB = ab;
        }

        double[] out = new double[3];
        int hueIndex = space.hueIndex();
        double hueA = hueIndex >= 0 ? ca.component(hueIndex) : Double.NaN;
        double hueB = hueIndex >= 0 ? cb.component(hueIndex) : Double.NaN;
        // 欠けた色相は、寄せる前に相手の値で補う（CSS Color 4 §12.2。longer なら同じ色相の間を 1 周する）
        double[] hues = hueIndex >= 0 ? fixHues(Double.isNaN(hueA) ? hueB : hueA, Double.isNaN(hueB) ? hueA : hueB, interpolation.hueMethod()) : null;

        double premultiplyA = Double.isNaN(alphaA) ? 1 : alphaA;
        double premultiplyB = Double.isNaN(alphaB) ? 1 : alphaB;
        for (int i = 0; i < 3; i++) {
            double va = ca.component(i);
            double vb = cb.component(i);
            if (i == hueIndex) {
                out[i] = Double.isNaN(va) && Double.isNaN(vb) ? Double.NaN : hues[0] * w1 + hues[1] * w2;
                continue;
            }
            if (Double.isNaN(va) && Double.isNaN(vb)) {
                out[i] = Double.NaN;
            } else if (Double.isNaN(va)) {
                out[i] = vb;
            } else if (Double.isNaN(vb)) {
                out[i] = va;
            } else {
                double mixed = va * premultiplyA * w1 + vb * premultiplyB * w2;
                double a2 = Double.isNaN(alpha) ? 1 : alpha;
                out[i] = a2 == 0 ? mixed : mixed / a2;
            }
        }
        double resultAlpha = Double.isNaN(alpha) ? Double.NaN : alpha * alphaMultiplier;
        return new ColorValue(space, out[0], out[1], out[2], resultAlpha);
    }

    /** 色相 2 つを、補間方法に応じて 360° 以内に寄せる（CSS ColorValue 4 §12.4）。両方が欠けた色相は 0。 */
    static double[] fixHues(double h1, double h2, String method) {
        if (Double.isNaN(h1) || Double.isNaN(h2)) return new double[]{ColorValue.zero(h1), ColorValue.zero(h2)};
        h1 = ((h1 % 360) + 360) % 360;
        h2 = ((h2 % 360) + 360) % 360;
        double delta = h2 - h1;
        switch (method) {
            case "shorter" -> {
                if (delta > 180) h1 += 360;
                else if (delta < -180) h2 += 360;
            }
            case "longer" -> {
                if (delta > 0 && delta < 180) h1 += 360;
                else if (delta > -180 && delta <= 0) h2 += 360;
            }
            case "increasing" -> {
                if (delta < 0) h2 += 360;
            }
            case "decreasing" -> {
                if (delta > 0) h1 += 360;
            }
            default -> {
            }
        }
        return new double[]{h1, h2};
    }
}
