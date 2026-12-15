package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Token;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;
import com.nishiyu.enderframelib.core.css.LengthResolver.CompiledLength;
import com.nishiyu.enderframelib.core.kernel.style.CssUnits;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 背景・マスクの層のグラデーション（CSS Images 3 / 4 の {@code linear-gradient()}・{@code radial-gradient()}・{@code conic-gradient()} と
 * {@code repeating-*}、色の補間のヒント、{@code in <色空間>}）を、宣言を読むときに 1 回だけ型にした値（M9-3B ②。{@link ImageLayers} が層ごとに持つ）。
 * 停止点の位置・放射の大きさは {@link CompiledLength}（{@code calc()} も 1 つの値。円錐の角度は 360° を 100% にした割合）、中心は
 * {@link LayerPositions.Position}、色は ARGB と素の {@code currentcolor} の印（色の関数の中の {@code currentcolor} は算出で置き換えてから来る。
 * M7-6）、補間空間は混ぜる関数まで作って持つ。描画は箱の寸法で位置を解くだけで、字句を読まない。
 *
 * <p>何が壊れていたか: 以前は描画が層の書き方を {@code currentcolor} を要素の色に置き換えた文字列にしてから読み（プロセスに 1 つの表
 * {@code Gradients#PARSE_CACHE} に覚えた）、停止点の位置・半径・中心を描くたびに文字列から {@code parseDim} で読み直していた。要素の色が
 * 違えば同じ宣言も別の鍵になり、表を溢れさせた。</p>
 */
public final class CssGradient {

    private CssGradient() {}

    /**
     * 色の停止点 1 つ。{@code position2} は {@code red 10% 20%} の形のとき。{@code hint} は色の補間のヒント（色を持たず、{@code position} が 2 つの
     * 停止点の間の中間点）。{@code currentColor} なら色は要素の {@code color}（{@link #color(int)}）。
     */
    public record ColorStop(int argb, boolean currentColor, CompiledLength position, CompiledLength position2, boolean hint) {
        /** 要素の色 {@code current} の下での色。 */
        public int color(int current) {
            return currentColor ? current : argb;
        }

        /** 1 つ目（{@code second} なら 2 つ目）の位置が書かれているか。 */
        public boolean has(boolean second) {
            return (second ? position2 : position) != null;
        }

        /**
         * 1 つ目（{@code second} なら 2 つ目）の位置を線上の割合にする。% はそのまま、円錐の角度は読んだときに割合にしてあり、長さは線の長さ
         * {@code length} で割る（0 以下なら 0）。
         */
        public float fraction(boolean second, float length, float vw, float vh, float fontPx, float rootFontPx) {
            CompiledLength p = second ? position2 : position;
            if (p.unit() == LengthResolver.Unit.PERCENT) return p.value() / 100f;
            if (length <= 0) return 0;
            return p.paintPx(length, vw, vh, fontPx, rootFontPx) / length;
        }
    }

    /** {@code in <space>} の補間空間（{@code "oklch longer hue"} など）と、それで 2 色を混ぜる関数。 */
    public record Interpolation(String text, ColorParser.ColorMixer mixer) {
        /** 書き方が同じなら等しい（関数は書き方から決まる）。 */
        @Override
        public boolean equals(Object o) {
            return o instanceof Interpolation i && text.equals(i.text);
        }

        @Override
        public int hashCode() {
            return text.hashCode();
        }
    }

    /** グラデーションの共通の持ち物。 */
    public sealed interface Gradient permits LinearGradient, RadialGradient, ConicGradient {
        List<ColorStop> stops();

        /** {@code repeating-*} か。 */
        boolean repeating();

        /** 補間空間。書かれていなければ null（乗算済みアルファの sRGB）。 */
        Interpolation space();

        /** 補間空間の書き方。書かれていなければ null。 */
        default String colorSpace() {
            return space() == null ? null : space().text();
        }

        /** 補間空間で混ぜる関数。書かれていなければ null。 */
        default ColorParser.ColorMixer mixer() {
            return space() == null ? null : space().mixer();
        }
    }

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
        public float[] radii(float w, float h, float vw, float vh, float fontPx, float rootFontPx) {
            float rx = radiusX.paintPx(w, vw, vh, fontPx, rootFontPx);
            return new float[]{rx, circle ? rx : radiusY.paintPx(h, vw, vh, fontPx, rootFontPx)};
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
            int i = 0;
            Token lead = tokenOfWord(head.get(0));
            if (lead != null && lead.isIdent("to")) {
                int sx = 0, sy = 0;
                for (i = 1; i < head.size(); i++) {
                    Token side = tokenOfWord(head.get(i));
                    if (side == null || side.type() != Type.IDENT) return null;
                    String word = side.value().toLowerCase(Locale.ROOT);
                    if (word.equals("in")) break;
                    switch (word) {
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
            } else if (lead != null && lead.type() != Type.IDENT) {
                Double a = angleOf(lead);
                if (a == null) return null;
                angle = a;
                i = 1;
            }
            if (i < head.size()) {
                space = interpolation(head, i);
                if (space == null) return null;
            }
        }
        List<ColorStop> stops = parseStops(args.subList(first, args.size()), false);
        return stops == null ? null : new LinearGradient(angle, cornerX, cornerY, stops, repeating, space);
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
            List<CompiledLength> lengths = new ArrayList<>();
            for (int i = 0; i < head.size(); i++) {
                Token t = tokenOfWord(head.get(i));
                String word = t != null && t.type() == Type.IDENT ? t.value().toLowerCase(Locale.ROOT) : null;
                if ("in".equals(word)) {
                    space = interpolation(head, i);
                    if (space == null) return null;
                    break;
                } else if ("at".equals(word)) {
                    int end = positionEnd(head, i + 1);
                    if (end == i + 1) return null;
                    center = LayerPositions.position(head.subList(i + 1, end));
                    if (end < head.size()) {
                        space = interpolation(head, end);
                        if (space == null) return null;
                    }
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
                        lengths.size() > 1 ? lengths.get(1) : null, center, stops, repeating, space);
            }
        }
        List<ColorStop> stops = parseStops(args.subList(first, args.size()), false);
        return stops == null ? null : new RadialGradient(circle, extent, null, null, center, stops, repeating, space);
    }

    private static ConicGradient parseConic(List<List<ComponentValue>> args, boolean repeating) {
        double from = 0;
        LayerPositions.Position center = LayerPositions.CENTERED;
        Interpolation space = null;
        int first = 0;
        List<List<ComponentValue>> head = CssSyntax.splitOnWhitespace(args.getFirst());
        if (!head.isEmpty() && !isColorStop(args.getFirst())) {
            first = 1;
            for (int i = 0; i < head.size(); i++) {
                Token t = tokenOfWord(head.get(i));
                String word = t != null && t.type() == Type.IDENT ? t.value().toLowerCase(Locale.ROOT) : null;
                if ("from".equals(word)) {
                    if (i + 1 >= head.size()) return null;
                    Double a = angleOf(tokenOfWord(head.get(++i)));
                    if (a == null) return null;
                    from = a;
                } else if ("at".equals(word)) {
                    int end = positionEnd(head, i + 1);
                    if (end == i + 1) return null;
                    center = LayerPositions.position(head.subList(i + 1, end));
                    if (end < head.size()) {
                        space = interpolation(head, end);
                        if (space == null) return null;
                    }
                    break;
                } else if ("in".equals(word)) {
                    space = interpolation(head, i);
                    if (space == null) return null;
                    break;
                } else {
                    return null;
                }
            }
        }
        List<ColorStop> stops = parseStops(args.subList(first, args.size()), true);
        return stops == null ? null : new ConicGradient(from, center, stops, repeating, space);
    }

    /** {@code at} の後ろの位置の語の終わり（{@code in} の手前か末尾）。 */
    private static int positionEnd(List<List<ComponentValue>> head, int from) {
        int i = from;
        while (i < head.size()) {
            Token p = tokenOfWord(head.get(i));
            if (p != null && p.isIdent("in")) break;
            i++;
        }
        return i;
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
        Token in = tokenOfWord(head.get(inIndex));
        if (in == null || !in.isIdent("in") || inIndex + 1 >= head.size()) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = inIndex + 1; i < head.size(); i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(CssSyntax.serialize(head.get(i)));
        }
        String text = sb.toString();
        // 空間の名前が読めるか（読めなければグラデーションごと無効）
        ColorParser.ColorMixer mixer = ColorParser.mixer(text);
        try {
            mixer.mix(0xFF000000, 0xFFFFFFFF, 0.5);
        } catch (RuntimeException e) {
            return null;
        }
        return new Interpolation(text, mixer);
    }

    private static Token tokenOfWord(List<ComponentValue> word) {
        return word.size() == 1 ? CssSyntax.tokenOf(word.getFirst()) : null;
    }

    /** 角度（{@code 45deg} / {@code 0.5turn} / {@code 0}）を度にする。角度でなければ null。 */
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
            if (word.size() == 1 && ColorParser.isColor(CssSyntax.serialize(word))) return true;
        }
        return false;
    }

    /**
     * 色の停止点のリスト。1 つの引数は {@code <color> [<position> [<position>]]} か、補間のヒント（位置だけ）。
     * 色が 2 つ未満・ヒントが両端や連続にある・読めない語があれば null。
     */
    private static List<ColorStop> parseStops(List<List<ComponentValue>> args, boolean angular) {
        List<ColorStop> stops = new ArrayList<>();
        boolean previousWasHint = true; // 先頭のヒントは無効
        int colors = 0;
        for (List<ComponentValue> arg : args) {
            List<List<ComponentValue>> words = CssSyntax.splitOnWhitespace(arg);
            if (words.isEmpty()) return null;
            Integer color = null;
            boolean current = false;
            List<CompiledLength> positions = new ArrayList<>(2);
            for (List<ComponentValue> word : words) {
                String text = CssSyntax.serialize(word);
                if (isPosition(word, angular)) {
                    positions.add(angular ? angle(word, text) : LengthResolver.compile(text, word));
                } else if (color == null && word.size() == 1 && ColorParser.isColor(text)) {
                    Token t = CssSyntax.tokenOf(word.getFirst());
                    current = t != null && t.type() == Type.IDENT && t.value().equalsIgnoreCase("currentcolor");
                    color = current ? 0 : ColorParser.parseColor(text, word);
                } else {
                    return null;
                }
            }
            if (color == null) {
                // 位置だけの項は色の間のヒント
                if (positions.size() != 1 || previousWasHint) return null;
                stops.add(new ColorStop(0, false, positions.getFirst(), null, true));
                previousWasHint = true;
                continue;
            }
            if (positions.size() > 2) return null;
            stops.add(new ColorStop(color, current, positions.isEmpty() ? null : positions.get(0),
                    positions.size() > 1 ? positions.get(1) : null, false));
            previousWasHint = false;
            colors++;
        }
        if (colors < 2 || previousWasHint) return null; // 末尾のヒントも無効
        return List.copyOf(stops);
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
            LengthResolver.Quantity q = CssMath.evaluate(f, LengthResolver.Metrics.of(1, 0, 0, 16, 16));
            if (q != null && q.dimension() == LengthResolver.Dimension.ANGLE) return percent((float) (q.value() / 3.6), text);
            if (q != null && q.dimension() == LengthResolver.Dimension.PERCENT) return percent((float) q.value(), text);
        }
        return percent(0, text);
    }

    private static CompiledLength percent(float p, String raw) {
        return new CompiledLength(LengthResolver.Unit.PERCENT, p, raw);
    }
}
