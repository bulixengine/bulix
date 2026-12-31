package io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Type;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssMath;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver.CompiledLength;
import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;

import io.github.bulixengine.core.l2_document.css.property_values.color.ColorFunctions;
import io.github.bulixengine.core.l2_document.css.property_values.color.ColorValue;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleFunction;
import java.util.function.DoubleToIntFunction;

/**
 * 背景・マスクの層のグラデーション（CSS Images 3 / 4 の {@code linear-gradient()}・{@code radial-gradient()}・{@code conic-gradient()} と
 * {@code repeating-*}、色の補間のヒント、{@code in <色空間>}）を、宣言を読むときに 1 回だけ型にした値（BX-323B ②。{@link ImageLayers} が層ごとに持つ）。
 * 停止点の位置・放射の大きさは {@link CompiledLength}（{@code calc()} も 1 つの値。円錐の角度は 360° を 100% にした割合）、中心は
 * {@link LayerPositions.Position}、色は書いた色空間のままの値（{@code none} の成分も残す。BX-323B の 5）と素の {@code currentcolor} の印（色の関数の中の
 * {@code currentcolor} は算出で置き換えてから来る。BX-328）。描画は箱の寸法で位置を解くだけで、字句を読まない。
 *
 * <p>何が壊れていたか: 以前は描画が層の書き方を {@code currentcolor} を要素の色に置き換えた文字列にしてから読み（プロセスに 1 つの表
 * {@code Gradients#PARSE_CACHE} に覚えた）、停止点の位置・半径・中心を描くたびに文字列から {@code parseDim} で読み直していた。要素の色が
 * 違えば同じ宣言も別の鍵になり、表を溢れさせた。</p>
 */
public final class CssGradient {

    private CssGradient() {}

    /**
     * 色の停止点 1 つ。{@code position2} は {@code red 10% 20%} の形のとき。{@code hint} は色の補間のヒント（色を持たず、{@code position} が 2 つの
     * 停止点の間の中間点）。色 {@code value} は書いた色空間のままで、{@code currentcolor} とヒントは null（{@code currentcolor} の色は要素の
     * {@code color}。{@link #color(int)}）。
     */
    public record ColorStop(ColorValue value, CompiledLength position, CompiledLength position2, boolean hint) {
        /** 素の {@code currentcolor} の停止点か。 */
        public boolean currentColor() {
            return value == null && !hint;
        }

        /** 要素の色 {@code current} の下での色（ARGB）。 */
        public int color(int current) {
            return value == null ? current : value.toArgb();
        }

        private ColorValue value(int current) {
            return value == null ? ColorValue.fromArgb(current) : value;
        }

        /** 1 つ目（{@code second} なら 2 つ目）の位置が書かれているか。 */
        public boolean has(boolean second) {
            return (second ? position2 : position) != null;
        }

        /**
         * 1 つ目（{@code second} なら 2 つ目）の位置を線上の割合にする。% はそのまま、円錐の角度は読んだときに割合にしてあり、長さは線の長さ
         * {@code length} で割る（0 以下なら 0）。
         */
        public float fraction(boolean second, float length) {
            CompiledLength p = second ? position2 : position;
            if (p.unit() == LengthResolver.Unit.PERCENT) return p.value() / 100f;
            if (length <= 0) return 0;
            return p.resolve(length) / length;
        }
    }

    /** 補間空間（{@code in} の後ろの書き方 {@code "oklch longer hue"} など）。 */
    public record Interpolation(String text, ColorFunctions.Interpolation in) {
        /** 停止点 {@code a} と {@code b} の間の色（ARGB。端の 2 色はここで 1 度だけ補間空間へ移す）。{@code current} は要素の {@code color}。 */
        public DoubleToIntFunction between(ColorStop a, ColorStop b, int current) {
            DoubleFunction<ColorValue> mix = ColorFunctions.between(a.value(current), b.value(current), in);
            return t -> mix.apply(t).toArgb();
        }
    }

    /** 新しい書き方の色を含む勾配の、書かれていない補間空間（CSS Images 4 §3.1・CSS Color 4 §12.1）。 */
    private static final Interpolation OKLAB = new Interpolation("oklab", ColorFunctions.Interpolation.OKLAB);

    /**
     * {@code linear-gradient()}。{@code angle} は度（0 = 上へ、90 = 右へ。時計回り）。{@code to <角>} は箱の縦横比で角度が決まるので
     * {@code cornerX} / {@code cornerY}（−1 / 1、辺なら 0）で持つ。
     */
    public record LinearGradient(double angle, int cornerX, int cornerY, List<ColorStop> stops,
                                 boolean repeating, Interpolation space) implements Gradient {
        /** 箱の大きさで決まる角度（度）。 */
        public double angleFor(float w, float h) {
            if (cornerX == 0 || cornerY == 0) return angle;
            // 50% の線が残りの 2 つの角を結ぶ向き（§3.1.1）
            return Math.toDegrees(Math.atan2(cornerX * h, -cornerY * w));
        }
    }

    /** 放射の終点の大きさのキーワード（CSS Images 3 §3.2.2）。 */
    public enum Extent { CLOSEST_SIDE, CLOSEST_CORNER, FARTHEST_SIDE, FARTHEST_CORNER }

    /**
     * {@code radial-gradient()}。{@code circle} か楕円か、大きさはキーワード {@code extent} か明示した半径 {@code radiusX} / {@code radiusY}（円は
     * {@code radiusX} だけ。% は箱の幅・高さに対する）。
     */
    public record RadialGradient(boolean circle, Extent extent, CompiledLength radiusX, CompiledLength radiusY,
                                 LayerPositions.Position center, List<ColorStop> stops, boolean repeating,
                                 Interpolation space) implements Gradient {
        /** 明示した半径（横は幅 {@code w}、縦は高さ {@code h} に対する %）の px。円は横だけ。 */
        public float[] radii(float w, float h) {
            float rx = radiusX.resolve(w);
            return new float[]{rx, circle ? rx : radiusY.resolve(h)};
        }
    }

    /** {@code conic-gradient()}。{@code from} は開始角（度）。停止点の位置は 360° を 100% にした割合。 */
    public record ConicGradient(double from, LayerPositions.Position center, List<ColorStop> stops, boolean repeating,
                                Interpolation space) implements Gradient {}

    // ==========================================
    // 読む
    // ==========================================

    /** 層の書き方 1 つを読む（試験と、層を持たない入口）。グラデーションでなければ null。 */
    public static Gradient parse(String image) {
        if (image == null) return null;
        List<ComponentValue> values = CssSyntax.trim(CssSyntax.parseComponentValues(image));
        return values.size() == 1 && values.getFirst() instanceof CssSyntax.Function f ? parse(f) : null;
    }

    /** グラデーションの関数（{@code *-gradient()}）を読む。読めなければ null。 */
    static Gradient parse(CssSyntax.Function f) {
        String name = f.name().toLowerCase(Locale.ROOT);
        boolean repeating = name.startsWith("repeating-");
        String kind = repeating ? name.substring("repeating-".length()) : name;
        List<List<ComponentValue>> args = CssSyntax.split(f.args(), Type.COMMA);
        if (args.isEmpty()) return null;
        return switch (kind) {
            case "linear-gradient" -> parseLinear(args, repeating);
            case "radial-gradient" -> parseRadial(args, repeating);
            case "conic-gradient" -> parseConic(args, repeating);
            default -> null;
        };
    }

    private static LinearGradient parseLinear(List<List<ComponentValue>> args, boolean repeating) {
        double angle = 180;
        int cornerX = 0, cornerY = 0;
        Interpolation space = null;
        int first = 0;
        List<List<ComponentValue>> head = CssSyntax.splitOnWhitespace(args.getFirst());
        if (!head.isEmpty() && !isColorStop(args.getFirst())) {
            first = 1;
            int in = interpolationStart(head);
            if (in >= 0) {
                space = interpolation(head, in);
                if (space == null) return null;
                head = withoutInterpolation(head, in);
            }
            Token lead = head.isEmpty() ? null : CssSyntax.soleToken(head.get(0));
            if (lead != null && lead.isIdent("to")) {
                int sx = 0, sy = 0;
                for (int i = 1; i < head.size(); i++) {
                    Token side = CssSyntax.soleToken(head.get(i));
                    if (side == null || side.type() != Type.IDENT) return null;
                    switch (side.value().toLowerCase(Locale.ROOT)) {
                        case "left" -> sx = -1;
                        case "right" -> sx = 1;
                        case "top" -> sy = -1;
                        case "bottom" -> sy = 1;
                        default -> { return null; }
                    }
                }
                if (sx == 0 && sy == 0) return null;
                if (sx != 0 && sy != 0) {
                    cornerX = sx;
                    cornerY = sy;
                } else {
                    angle = sx > 0 ? 90 : sx < 0 ? 270 : sy < 0 ? 0 : 180;
                }
            } else if (!head.isEmpty()) {
                Double a = head.size() == 1 ? angleOf(head.get(0)) : null;
                if (a == null) return null;
                angle = a;
            }
        }
        List<ColorStop> stops = parseStops(args.subList(first, args.size()), false);
        return stops == null ? null : new LinearGradient(angle, cornerX, cornerY, stops, repeating, space(space, args, first));
    }

    private static RadialGradient parseRadial(List<List<ComponentValue>> args, boolean repeating) {
        boolean circle = false;
        boolean shapeGiven = false;
        Extent extent = Extent.FARTHEST_CORNER;
        LayerPositions.Position center = LayerPositions.CENTERED;
        Interpolation space = null;
        int first = 0;

        List<List<ComponentValue>> head = CssSyntax.splitOnWhitespace(args.getFirst());
        if (!head.isEmpty() && !isColorStop(args.getFirst())) {
            first = 1;
            int in = interpolationStart(head);
            if (in >= 0) {
                space = interpolation(head, in);
                if (space == null) return null;
                head = withoutInterpolation(head, in);
            }
            List<CompiledLength> lengths = new ArrayList<>();
            for (int i = 0; i < head.size(); i++) {
                Token t = CssSyntax.soleToken(head.get(i));
                String word = t != null && t.type() == Type.IDENT ? t.value().toLowerCase(Locale.ROOT) : null;
                if ("at".equals(word)) {
                    if (i + 1 == head.size()) return null;
                    center = LayerPositions.position(head.subList(i + 1, head.size()));
                    break;
                } else if ("circle".equals(word)) {
                    circle = true;
                    shapeGiven = true;
                } else if ("ellipse".equals(word)) {
                    circle = false;
                    shapeGiven = true;
                } else if (word != null && extentOf(word) != null) {
                    extent = extentOf(word);
                } else if (word == null && t != null || head.get(i).getFirst() instanceof CssSyntax.Function) {
                    lengths.add(LengthResolver.compile(CssSyntax.serialize(head.get(i)), head.get(i)));
                } else {
                    return null;
                }
            }
            if (!lengths.isEmpty()) {
                // 明示した大きさ: 円は長さ 1 つ、楕円は 2 つ（円で 2 つ・楕円で 1 つは無効）
                if (lengths.size() > 2 || (circle && lengths.size() != 1) || (!circle && shapeGiven && lengths.size() != 2)) {
                    return null;
                }
                if (!shapeGiven) circle = lengths.size() == 1;
                if (!circle && lengths.size() != 2) return null;
                List<ColorStop> stops = parseStops(args.subList(first, args.size()), false);
                return stops == null ? null : new RadialGradient(circle, null, lengths.get(0),
                        lengths.size() > 1 ? lengths.get(1) : null, center, stops, repeating, space(space, args, first));
            }
        }
        List<ColorStop> stops = parseStops(args.subList(first, args.size()), false);
        return stops == null ? null : new RadialGradient(circle, extent, null, null, center, stops, repeating, space(space, args, first));
    }

    private static ConicGradient parseConic(List<List<ComponentValue>> args, boolean repeating) {
        double from = 0;
        LayerPositions.Position center = LayerPositions.CENTERED;
        Interpolation space = null;
        int first = 0;
        List<List<ComponentValue>> head = CssSyntax.splitOnWhitespace(args.getFirst());
        if (!head.isEmpty() && !isColorStop(args.getFirst())) {
            first = 1;
            int in = interpolationStart(head);
            if (in >= 0) {
                space = interpolation(head, in);
                if (space == null) return null;
                head = withoutInterpolation(head, in);
            }
            for (int i = 0; i < head.size(); i++) {
                Token t = CssSyntax.soleToken(head.get(i));
                String word = t != null && t.type() == Type.IDENT ? t.value().toLowerCase(Locale.ROOT) : null;
                if ("from".equals(word)) {
                    if (i + 1 >= head.size()) return null;
                    Double a = angleOf(head.get(++i));
                    if (a == null) return null;
                    from = a;
                } else if ("at".equals(word)) {
                    if (i + 1 == head.size()) return null;
                    center = LayerPositions.position(head.subList(i + 1, head.size()));
                    break;
                } else {
                    return null;
                }
            }
        }
        List<ColorStop> stops = parseStops(args.subList(first, args.size()), true);
        return stops == null ? null : new ConicGradient(from, center, stops, repeating, space(space, args, first));
    }

    /** {@code in <space> [<method> hue]?} の始まりの番号（向き・形・位置の前にも後ろにも書ける。CSS Images 4 §3.1）。無ければ −1。 */
    private static int interpolationStart(List<List<ComponentValue>> head) {
        for (int i = 0; i < head.size(); i++) {
            Token t = CssSyntax.soleToken(head.get(i));
            if (t != null && t.isIdent("in")) return i;
        }
        return -1;
    }

    /** {@code head[in]} から始まる補間空間の語の終わり。 */
    private static int interpolationEnd(List<List<ComponentValue>> head, int in) {
        Token hue = in + 3 < head.size() ? CssSyntax.soleToken(head.get(in + 3)) : null;
        return Math.min(head.size(), hue != null && hue.isIdent("hue") ? in + 4 : in + 2);
    }

    private static List<List<ComponentValue>> withoutInterpolation(List<List<ComponentValue>> head, int in) {
        List<List<ComponentValue>> rest = new ArrayList<>(head.subList(0, in));
        rest.addAll(head.subList(interpolationEnd(head, in), head.size()));
        return rest;
    }

    private static Extent extentOf(String word) {
        return switch (word) {
            case "closest-side" -> Extent.CLOSEST_SIDE;
            case "closest-corner" -> Extent.CLOSEST_CORNER;
            case "farthest-side" -> Extent.FARTHEST_SIDE;
            case "farthest-corner" -> Extent.FARTHEST_CORNER;
            default -> null;
        };
    }

    /** {@code head[inIndex]} が {@code in} の後ろの補間空間（{@code oklch longer hue}）。読めなければ null。 */
    private static Interpolation interpolation(List<List<ComponentValue>> head, int inIndex) {
        List<List<ComponentValue>> words = head.subList(inIndex + 1, interpolationEnd(head, inIndex));
        ColorFunctions.Interpolation read = ColorFunctions.Interpolation.parse(words);
        if (read == null) return null; // 空間の名前が読めなければグラデーションごと無効
        StringBuilder sb = new StringBuilder();
        for (List<ComponentValue> word : words) {
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(CssSyntax.serialize(word));
        }
        return new Interpolation(sb.toString(), read);
    }

    /** 補間空間: 書いてあれば {@code written}、無ければ {@code args} の {@code first} 番目からの停止点の色で決める既定（全部古い書き方なら null）。 */
    private static Interpolation space(Interpolation written, List<List<ComponentValue>> args, int first) {
        if (written != null) return written;
        for (List<ComponentValue> arg : args.subList(first, args.size())) {
            for (ComponentValue v : arg) {
                if (v instanceof CssSyntax.Function f && !LengthResolver.isMathFunction(f.name()) && !ColorFunctions.legacy(v)) return OKLAB;
            }
        }
        return null;
    }

    /** 1 語の角度（{@code 45deg}・{@code calc(1turn / 8)}・{@code 0}）を度にする。無限の式は 0（どの向きでもよい）。角度でなければ null。 */
    private static Double angleOf(List<ComponentValue> word) {
        if (word.size() == 1 && word.getFirst() instanceof CssSyntax.Function f) {
            LengthResolver.Quantity q = CssMath.evaluate(f, CssMath.Env.PERCENT_AS_IS);
            if (q == null || q.dimension() != LengthResolver.Dimension.ANGLE) return null;
            return Double.isFinite(q.value()) ? q.value() : 0;
        }
        return angleOf(CssSyntax.soleToken(word));
    }

    private static Double angleOf(Token t) {
        if (t == null) return null;
        if (t.type() == Type.NUMBER && t.number() == 0) return 0.0;
        if (t.type() != Type.DIMENSION) return null;
        return CssUnits.degrees(t.number(), t.unit());
    }

    // ---- 色の停止点

    /** 引数が色の停止点（色を含む）か、向きなどの設定か。 */
    private static boolean isColorStop(List<ComponentValue> arg) {
        for (List<ComponentValue> word : CssSyntax.splitOnWhitespace(arg)) {
            if (word.size() == 1 && (isCurrentColor(word.getFirst()) || ColorFunctions.color(word.getFirst()) != null)) return true;
        }
        return false;
    }

    private static boolean isCurrentColor(ComponentValue v) {
        Token t = CssSyntax.tokenOf(v);
        return t != null && t.type() == Type.IDENT && t.value().equalsIgnoreCase("currentcolor");
    }

    /**
     * 色の停止点のリスト。1 つの引数は {@code <color> [<position> [<position>]]} か、補間のヒント（位置だけ）。
     * 色が無い・ヒントが両端や連続にある・読めない語があれば null。色が 1 つだけなら単色（CSS Images 4 §3.5.1）。
     */
    private static List<ColorStop> parseStops(List<List<ComponentValue>> args, boolean angular) {
        List<ColorStop> stops = new ArrayList<>();
        boolean previousWasHint = true; // 先頭のヒントは無効
        int colors = 0;
        for (List<ComponentValue> arg : args) {
            List<List<ComponentValue>> words = CssSyntax.splitOnWhitespace(arg);
            if (words.isEmpty()) return null;
            ColorValue color = null;
            boolean current = false;
            List<CompiledLength> positions = new ArrayList<>(2);
            for (List<ComponentValue> word : words) {
                if (isPosition(word, angular)) {
                    String text = CssSyntax.serialize(word);
                    positions.add(angular ? angle(word, text) : LengthResolver.compile(text, word));
                } else if (color == null && !current && word.size() == 1) {
                    current = isCurrentColor(word.getFirst());
                    color = current ? null : ColorFunctions.color(word.getFirst());
                    if (!current && color == null) return null;
                } else {
                    return null;
                }
            }
            if (color == null && !current) {
                // 位置だけの項は色の間のヒント
                if (positions.size() != 1 || previousWasHint) return null;
                stops.add(new ColorStop(null, positions.getFirst(), null, true));
                previousWasHint = true;
                continue;
            }
            if (positions.size() > 2) return null;
            stops.add(new ColorStop(color, positions.isEmpty() ? null : positions.get(0),
                    positions.size() > 1 ? positions.get(1) : null, false));
            previousWasHint = false;
            colors++;
        }
        if (colors < 1 || previousWasHint) return null; // 末尾のヒントも無効
        return List.copyOf(stops);
    }

    /** {@code image(<color>)} の引数 {@code args} の単色（停止点が 1 つの勾配。固有の大きさを持たない画像。CSS Images 4 §2.4）。色でなければ null。 */
    static Gradient solid(List<ComponentValue> args) {
        List<List<ComponentValue>> one = List.of(CssSyntax.trim(args));
        if (one.getFirst().size() != 1) return null;
        List<ColorStop> stops = parseStops(one, false);
        return stops == null ? null : new LinearGradient(180, 0, 0, stops, false, null);
    }

    private static boolean isPosition(List<ComponentValue> word, boolean angular) {
        if (word.size() != 1) return false;
        ComponentValue v = word.getFirst();
        if (v instanceof CssSyntax.Function f) return LengthResolver.isMathFunction(f.name());
        Token t = CssSyntax.tokenOf(v);
        if (t == null) return false;
        return switch (t.type()) {
            case PERCENTAGE -> true;
            case NUMBER -> t.number() == 0;
            case DIMENSION -> angular ? angleOf(t) != null : angleOf(t) == null && LengthResolver.isLengthUnit(t.unit());
            default -> false;
        };
    }

    /**
     * 円錐の停止点の位置: 360° を 100% にした割合。角度の式は読むときに評価する（角度は箱の寸法に依らない）。評価できない式は 0
     * （以前の描画の読み直しと同じ）。
     */
    private static CompiledLength angle(List<ComponentValue> word, String text) {
        ComponentValue v = word.getFirst();
        Token t = CssSyntax.tokenOf(v);
        if (t != null && t.type() == Type.PERCENTAGE) return percent((float) t.number(), text);
        Double degrees = angleOf(t);
        if (degrees != null) return percent((float) (degrees / 3.6), text);
        if (v instanceof CssSyntax.Function f) {
            LengthResolver.Quantity q = CssMath.evaluate(f, CssMath.Env.PERCENT_AS_IS);
            if (q != null && q.dimension() == LengthResolver.Dimension.ANGLE) return percent((float) (q.value() / 3.6), text);
            if (q != null && q.dimension() == LengthResolver.Dimension.PERCENT) return percent((float) q.value(), text);
        }
        return percent(0, text);
    }

    private static CompiledLength percent(float p, String raw) {
        return new CompiledLength(LengthResolver.Unit.PERCENT, p, raw);
    }
}
