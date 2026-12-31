package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssMath;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;

import java.util.Locale;
import java.util.function.UnaryOperator;

/**
 * SVG の要素の変換（BX-323B ②。{@link SvgRenderer} と {@link SvgClipPaths} が同じ入口 {@link #of} を使う）。字句は 2 つある:
 * <ul>
 *   <li>{@code transform}・{@code transform-origin} の属性（と {@code gradientTransform}）は SVG の字句: {@code transform} の引数は単位の無い数だけで、
 *   単位のある値（{@code translate(10px)}・{@code skewX(45deg)}）は誤りとして変換しない（WPT の {@code svg-*-with-units}）。{@code transform-origin}
 *   の属性は提示属性なので単位の無い数を px として読む（WPT の {@code svg-origin-relative-length-*}）。</li>
 *   <li>CSS の {@code transform}・{@code transform-origin}・{@code translate}・{@code rotate}・{@code scale}（{@code style} 属性・規則）は CSS Transforms
 *   1・2 の字句: 移動は長さ（{@code px}・絶対単位。0 は単位を省ける）か参照の箱に対する割合、回転と傾きは角度、拡大と {@code matrix} は数。読めない
 *   {@code transform}・{@code transform-origin} は宣言ごと無効で、属性へ戻る（WPT の {@code svg-inline-styles-*}）。</li>
 * </ul>
 *
 * <p>参照の箱は {@code transform-box}（CSS Transforms 1 §6.2）: 既定の {@code view-box} は最も近いビューポートの {@code viewBox} の大きさの箱を利用者
 * 空間の原点に置き、{@code fill-box}・{@code stroke-box} は要素の境界の箱（{@link SvgBounds}）。CSS の箱の無い SVG の要素では {@code content-box} を
 * {@code fill-box}、{@code border-box} を {@code stroke-box} として読む。{@code transform-origin} の既定は {@code 0 0}（UA の規則）で、原点は箱の
 * 左上から測る。変換の行列は CSS Transforms 2 §9 の順（原点へ移す・{@code translate}・{@code rotate}・{@code scale}・{@code transform}・原点を戻す）。
 * 以前は {@code transform-origin}・{@code transform-box}・割合の移動・個別の変形プロパティを読まず、原点を常に利用者空間の 0 0 に置いた
 * （WPT の {@code svg-origin-*}・{@code transform-box/*}・{@code clip-path-svg-child-transform-origin}）。3D の値（z の移動・軸の回転）は読まない。</p>
 */
final class SvgTransforms {

    /** 参照の箱の種類（{@code transform-box}。CSS の箱を持たない要素の読み替えの後）。 */
    enum BoxKind { FILL, STROKE, VIEW }

    /** 要素の参照の箱を求める口。{@code {x0, y0, x1, y1}}（形が無ければ null）。 */
    interface Boxes {
        double[] box(BoxKind kind);
    }

    /** 引数の種類。 */
    private enum Arg {
        NUMBER(LengthResolver.Dimension.NUMBER), LENGTH(LengthResolver.Dimension.LENGTH), ANGLE(LengthResolver.Dimension.ANGLE);

        /** 数式の答えの次元。 */
        final LengthResolver.Dimension dimension;

        Arg(LengthResolver.Dimension dimension) {
            this.dimension = dimension;
        }
    }

    private SvgTransforms() {}

    /**
     * 要素 {@code el} の変換。{@code css} は CSS の宣言（{@code style} 属性・規則。提示属性を含まない。長さの単位は要素の基準で px。
     * {@link SvgUnits}）を名前で引く口、{@code boxes} は参照の箱。
     * 変換しなければ null。
     */
    static Matrix2D of(HtmlNode el, UnaryOperator<String> css, Boxes boxes) {
        String transform = css.apply("transform"), attribute = el.getAttribute("transform");
        String translate = css.apply("translate"), rotate = css.apply("rotate"), scale = css.apply("scale");
        if (blank(transform) && blank(attribute) && blank(translate) && blank(rotate) && blank(scale)) return null;
        double[] box = boxes.box(kind(css.apply("transform-box")));
        if (box == null) box = new double[4];
        double w = box[2] - box[0], h = box[3] - box[1];
        Matrix2D m = Matrix2D.IDENTITY;
        boolean any = false;
        for (Matrix2D t : new Matrix2D[]{translateProperty(translate, w, h), rotateProperty(rotate), scaleProperty(scale),
                transform(transform, attribute, w, h)}) {
            if (t == null) continue;
            m = m.multiply(t);
            any = true;
        }
        if (!any) return null;
        double[] o = origin(css.apply("transform-origin"), true, w, h);
        if (o == null) o = origin(el.getAttribute("transform-origin"), false, w, h);
        double ox = box[0] + (o == null ? 0 : o[0]), oy = box[1] + (o == null ? 0 : o[1]);
        return ox == 0 && oy == 0 ? m : Matrix2D.translate(ox, oy).multiply(m).multiply(Matrix2D.translate(-ox, -oy));
    }

    /** SVG の属性の字句の変換（{@code gradientTransform} など、原点を持たない変換）。null・空・誤りは null（変換しない）。 */
    static Matrix2D attribute(String s) {
        return blank(s) ? null : parse(s, false, 0, 0);
    }

    /** {@code transform-box} の値を CSS の箱の無い要素の種類へ（CSS Transforms 1 §6.2）。読めない値・無しは {@code view-box}。 */
    static BoxKind kind(String v) {
        if (v == null) return BoxKind.VIEW;
        return switch (v.trim().toLowerCase(Locale.ROOT)) {
            case "fill-box", "content-box" -> BoxKind.FILL;
            case "stroke-box", "border-box" -> BoxKind.STROKE;
            default -> BoxKind.VIEW;
        };
    }

    /** CSS の {@code transform} が読めればそれ（{@code none} は変換しない）、でなければ属性の変換。 */
    private static Matrix2D transform(String css, String attribute, double w, double h) {
        if (!blank(css)) {
            String v = css.trim();
            if (v.equalsIgnoreCase("none")) return null;
            Matrix2D m = parse(v, true, w, h);
            if (m != null) return m;
        }
        return attribute(attribute);
    }

    // ------------------------------------------------------------------ 個別の変形プロパティ（CSS Transforms 2 §5）

    /** {@code translate: <length-percentage> [<length-percentage> <length>?]?}。z は 2D では使わない。 */
    private static Matrix2D translateProperty(String v, double w, double h) {
        String[] p = tokens(v);
        if (p == null || p.length > 3) return null;
        double x = value(p[0], Arg.LENGTH, true, w);
        double y = p.length > 1 ? value(p[1], Arg.LENGTH, true, h) : 0;
        if (p.length > 2 && Double.isNaN(value(p[2], Arg.LENGTH, true, Double.NaN))) return null;
        return Double.isNaN(x) || Double.isNaN(y) ? null : Matrix2D.translate(x, y);
    }

    /** {@code rotate: <angle> | z <angle>}（軸が z のものだけ。ほかの軸は 3D）。 */
    private static Matrix2D rotateProperty(String v) {
        String[] p = tokens(v);
        if (p == null) return null;
        String angle;
        if (p.length == 1) angle = p[0];
        else if (p.length == 2 && p[0].equals("z")) angle = p[1];
        else if (p.length == 2 && p[1].equals("z")) angle = p[0];
        else if (p.length == 4 && number(p[0]) == 0 && number(p[1]) == 0 && number(p[2]) > 0) angle = p[3];
        else return null;
        double deg = value(angle, Arg.ANGLE, true, 0);
        return Double.isNaN(deg) ? null : Matrix2D.rotate(Math.toRadians(deg));
    }

    /** {@code scale: [<number> | <percentage>]{1,3}}（z の拡大は 2D では使わない）。 */
    private static Matrix2D scaleProperty(String v) {
        String[] p = tokens(v);
        if (p == null || p.length > 3) return null;
        double sx = factor(p[0]);
        double sy = p.length > 1 ? factor(p[1]) : sx;
        if (p.length > 2 && Double.isNaN(factor(p[2]))) return null;
        return Double.isNaN(sx) || Double.isNaN(sy) ? null : Matrix2D.scale(sx, sy);
    }

    private static double factor(String p) {
        return CssUnits.ratio(p);
    }

    /** 空白で区切った小文字の字句。{@code none}・空・null は null。 */
    private static String[] tokens(String v) {
        if (blank(v)) return null;
        String t = v.trim().toLowerCase(Locale.ROOT);
        return t.equals("none") ? null : SvgUnits.split(t, false).toArray(String[]::new);
    }

    // ------------------------------------------------------------------ transform-origin

    /**
     * {@code transform-origin} の箱の左上からの位置 {@code {x, y}}（{@code w × h} は参照の箱の大きさ）。読めなければ null。{@code css} でなければ
     * 提示属性の字句（単位の無い数を px として読む）。3 つ目の値（z）は長さであることだけを確かめる。
     */
    static double[] origin(String v, boolean css, double w, double h) {
        if (blank(v)) return null;
        String[] p = SvgUnits.split(v.toLowerCase(Locale.ROOT), false).toArray(String[]::new);
        if (p.length > 3) return null;
        if (p.length == 3 && (isKeyword(p[2]) || Double.isNaN(value(p[2], Arg.LENGTH, css, Double.NaN)))) return null;
        String a = p[0], b = p.length > 1 ? p[1] : "center";
        if (p.length == 1 && (a.equals("top") || a.equals("bottom"))) {
            b = a;
            a = "center";
        } else if (a.equals("top") || a.equals("bottom") || b.equals("left") || b.equals("right")) {
            if (!isKeyword(a) || !isKeyword(b)) return null; // 順を入れ替えられるのは語の組だけ（top 50% は誤り）
            String s = a;
            a = b;
            b = s;
        }
        double x = position(a, css, w, "left", "right"), y = position(b, css, h, "top", "bottom");
        return Double.isNaN(x) || Double.isNaN(y) ? null : new double[]{x, y};
    }

    private static boolean isKeyword(String s) {
        return switch (s) {
            case "left", "right", "top", "bottom", "center" -> true;
            default -> false;
        };
    }

    /** 1 軸の位置（{@code start}・{@code end} はその軸の語。他の軸の語は NaN）。 */
    private static double position(String s, boolean css, double size, String start, String end) {
        if (s.equals(start)) return 0;
        if (s.equals("center")) return size / 2;
        if (s.equals(end)) return size;
        if (isKeyword(s)) return Double.NaN;
        return value(s, Arg.LENGTH, css, size);
    }

    // ------------------------------------------------------------------ 変換の関数の並び

    /** 関数の並びを読む（{@code w × h} は割合の基準）。読めなければ null。 */
    private static Matrix2D parse(String s, boolean css, double w, double h) {
        Matrix2D m = Matrix2D.IDENTITY;
        int i = 0;
        int n = s.length();
        boolean any = false;
        while (i < n) {
            while (i < n && (Character.isWhitespace(s.charAt(i)) || !css && s.charAt(i) == ',')) i++;
            if (i >= n) break;
            int nameStart = i;
            while (i < n && Character.isLetterOrDigit(s.charAt(i))) i++;
            if (nameStart == i) return null;
            String name = s.substring(nameStart, i).toLowerCase(Locale.ROOT);
            while (i < n && Character.isWhitespace(s.charAt(i))) i++;
            if (i >= n || s.charAt(i) != '(') return null;
            int close = closing(s, i);
            if (close < 0) return null;
            String[] raw = split(s.substring(i + 1, close), css);
            i = close + 1;
            Matrix2D t = raw == null ? null : function(name, raw, css, w, h);
            if (t == null) return null;
            m = m.multiply(t);
            any = true;
        }
        return any ? m : null;
    }

    /** 位置 {@code open} の {@code (} を閉じる {@code )} の位置。無ければ -1。 */
    private static int closing(String s, int open) {
        for (int i = open, depth = 0; i < s.length(); i++) {
            if (s.charAt(i) == '(') depth++;
            else if (s.charAt(i) == ')' && --depth == 0) return i;
        }
        return -1;
    }

    /** 引数を区切る（CSS は数式の外のカンマ、SVG は空白かカンマ）。空の引数は null。 */
    private static String[] split(String args, boolean css) {
        String t = args.trim();
        if (t.isEmpty()) return new String[0];
        if (t.charAt(t.length() - 1) == ',') return null; // split は末尾の空の引数を捨てる（rotate(90,) は誤り）
        String[] parts = css ? CssParser.CssTokenizer.splitTopLevel(t, ',').stream().map(String::trim).toArray(String[]::new) : t.split("[\\s,]+");
        for (String p : parts) if (p.isEmpty()) return null;
        return parts;
    }

    /** 関数 1 つ。引数の数・種類が合わない・知らない関数は null。移動の割合は {@code w}（x）・{@code h}（y）に対して。 */
    private static Matrix2D function(String name, String[] raw, boolean css, double w, double h) {
        Arg kind = switch (name) {
            case "translate", "translatex", "translatey" -> Arg.LENGTH;
            case "rotate", "skewx", "skewy", "skew" -> Arg.ANGLE;
            default -> Arg.NUMBER;
        };
        double[] a = new double[raw.length];
        for (int i = 0; i < raw.length; i++) {
            double ref = name.equals("translatey") || name.equals("translate") && i == 1 ? h : w;
            // SVG の rotate(a cx cy) の中心は数。CSS の rotate は引数 1 つ
            a[i] = value(raw[i].toLowerCase(Locale.ROOT), css ? kind : Arg.NUMBER, css, ref);
            if (Double.isNaN(a[i])) return null;
        }
        return switch (name) {
            case "matrix" -> a.length == 6 ? new Matrix2D(a[0], a[1], a[2], a[3], a[4], a[5]) : null;
            case "translate" -> a.length == 1 || a.length == 2 ? Matrix2D.translate(a[0], a.length > 1 ? a[1] : 0) : null;
            case "translatex" -> css && a.length == 1 ? Matrix2D.translate(a[0], 0) : null;
            case "translatey" -> css && a.length == 1 ? Matrix2D.translate(0, a[0]) : null;
            case "scale" -> a.length == 1 || a.length == 2 ? Matrix2D.scale(a[0], a.length > 1 ? a[1] : a[0]) : null;
            case "scalex" -> css && a.length == 1 ? Matrix2D.scale(a[0], 1) : null;
            case "scaley" -> css && a.length == 1 ? Matrix2D.scale(1, a[0]) : null;
            case "rotate" -> {
                if (a.length != 1 && (css || a.length != 3)) yield null;
                Matrix2D r = Matrix2D.rotate(Math.toRadians(a[0]));
                yield a.length == 3 ? Matrix2D.translate(a[1], a[2]).multiply(r).multiply(Matrix2D.translate(-a[1], -a[2])) : r;
            }
            case "skewx" -> a.length == 1 ? new Matrix2D(1, 0, Math.tan(Math.toRadians(a[0])), 1, 0, 0) : null;
            case "skewy" -> a.length == 1 ? new Matrix2D(1, Math.tan(Math.toRadians(a[0])), 0, 1, 0, 0) : null;
            case "skew" -> css && (a.length == 1 || a.length == 2)
                    ? new Matrix2D(1, Math.tan(Math.toRadians(a.length > 1 ? a[1] : 0)), Math.tan(Math.toRadians(a[0])), 1, 0, 0) : null;
            default -> null;
        };
    }

    /**
     * 値 1 つ（長さは px、角度は度に揃える。単位は {@link CssUnits} で読む）。{@code css} でなければ単位の無い数だけ（長さの提示属性は px の数も
     * 読む）。CSS の長さと角度は単位が要る（0 は省ける）。長さの割合は {@code ref} に対して（NaN なら割合を読まない）。CSS は数式も読む
     * （BX-399B）。読めなければ NaN。
     */
    private static double value(String p, Arg kind, boolean css, double ref) {
        if (css && p.endsWith(")")) {
            LengthResolver.Quantity q = LengthResolver.evaluateMath(p, CssMath.Env.computed((float) ref));
            return q != null && q.dimension() == kind.dimension ? q.value() : Double.NaN;
        }
        double percent = CssUnits.percent(p);
        if (!Double.isNaN(percent)) return kind == Arg.LENGTH ? percent / 100 * ref : Double.NaN; // 割合を読まない所は ref が NaN
        int at = CssUnits.unitStart(p);
        double v = number(p.substring(0, at));
        if (Double.isNaN(v)) return Double.NaN;
        if (at == p.length()) return kind == Arg.NUMBER || v == 0 || !css && kind == Arg.LENGTH ? v : Double.NaN;
        String unit = p.substring(at);
        return switch (kind) {
            case LENGTH -> SvgUnits.absolute(v, unit); // CSS の宣言の相対の単位は呼び手が px にしてある。属性の相対の単位は読まない
            case ANGLE -> {
                Double deg = css ? CssUnits.degrees(v, unit) : null;
                yield deg == null ? Double.NaN : deg;
            }
            case NUMBER -> Double.NaN;
        };
    }

    private static double number(String s) {
        if (s.isEmpty() || s.indexOf('%') >= 0) return Double.NaN;
        try {
            double v = Double.parseDouble(s);
            return Double.isFinite(v) ? v : Double.NaN;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
