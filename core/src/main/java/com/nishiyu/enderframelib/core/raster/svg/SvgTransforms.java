package com.nishiyu.enderframelib.core.raster.svg;

import com.nishiyu.enderframelib.core.kernel.style.CssUnits;
import com.nishiyu.enderframelib.core.raster.Matrix2D;

import java.util.Locale;

/**
 * SVG の要素の変換（M9-3B ②。{@link SvgRenderer} から分けた）。字句は 2 つある:
 * <ul>
 *   <li>{@code transform} 属性（と {@code gradientTransform}）は SVG 1.1 §7.6 の字句: 引数は単位の無い数だけ。単位のある値（{@code translate(10px)}・
 *   {@code skewX(45deg)}）は誤りで、変換しない（WPT の {@code svg-*-with-units}）。</li>
 *   <li>CSS の {@code transform} プロパティ（{@code style} 属性・規則）は CSS Transforms 1 の字句: 移動は長さ（{@code px}・絶対単位。0 は単位を省ける）、
 *   回転と傾きは角度（{@code deg}・{@code rad}・{@code grad}・{@code turn}）、拡大と {@code matrix} は数。読めない値は宣言ごと無効で、属性へ戻る
 *   （{@link #of}。WPT の {@code svg-inline-styles-*}）。</li>
 * </ul>
 * SVG の要素の {@code transform-origin} の既定は {@code 0 0}（CSS の箱の無い要素）なので、原点は動かさない。割合の移動（参照の箱に対する）は
 * 読まない（CSS の値は無効にする）。以前は属性だけを読み、{@code <clipPath style="transform: scale(10)">} の変換を落とした
 * （WPT の {@code clip-path-css-transform-*}）。
 */
final class SvgTransforms {

    /** 引数の種類。 */
    private enum Arg { NUMBER, LENGTH, ANGLE }

    private SvgTransforms() {}

    /** CSS の値 {@code css}（無ければ null）が読めればその変換、でなければ属性 {@code attribute} の変換。変換しなければ null。 */
    static Matrix2D of(String css, String attribute) {
        if (css != null && !css.isBlank()) {
            String v = css.trim();
            if (v.equalsIgnoreCase("none")) return null;
            Matrix2D m = parse(v, true);
            if (m != null) return m;
        }
        return attribute(attribute);
    }

    /** SVG の属性の字句の変換。null・空・誤りは null（変換しない）。 */
    static Matrix2D attribute(String s) {
        return s == null || s.isBlank() ? null : parse(s, false);
    }

    /** 関数の並びを読む。読めなければ null。 */
    private static Matrix2D parse(String s, boolean css) {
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
            int close = s.indexOf(')', i);
            if (close < 0) return null;
            String[] raw = split(s.substring(i + 1, close), css);
            i = close + 1;
            Matrix2D t = raw == null ? null : function(name, raw, css);
            if (t == null) return null;
            m = m.multiply(t);
            any = true;
        }
        return any ? m : null;
    }

    /** 引数を区切る（CSS はカンマ、SVG は空白かカンマ）。空の引数は null。 */
    private static String[] split(String args, boolean css) {
        String t = args.trim();
        if (t.isEmpty()) return new String[0];
        String[] parts = t.split(css ? "\\s*,\\s*" : "[\\s,]+");
        for (String p : parts) if (p.isEmpty()) return null;
        return parts;
    }

    /** 関数 1 つ。引数の数・種類が合わない・知らない関数は null。 */
    private static Matrix2D function(String name, String[] raw, boolean css) {
        Arg kind = switch (name) {
            case "translate", "translatex", "translatey" -> Arg.LENGTH;
            case "rotate", "skewx", "skewy", "skew" -> Arg.ANGLE;
            default -> Arg.NUMBER;
        };
        double[] a = new double[raw.length];
        for (int i = 0; i < raw.length; i++) {
            // SVG の rotate(a cx cy) の中心は数。CSS の rotate は引数 1 つ
            a[i] = value(raw[i].toLowerCase(Locale.ROOT), css ? kind : Arg.NUMBER, css);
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
     * 引数 1 つ（長さは px、角度は度に揃える。単位は {@link CssUnits} で読む）。SVG の字句は単位の無い数だけ。CSS の長さと角度は単位が要る
     * （0 は省ける）。読めなければ NaN。
     */
    private static double value(String p, Arg kind, boolean css) {
        int at = CssUnits.unitStart(p);
        double v;
        try {
            v = Double.parseDouble(p.substring(0, at));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
        if (!Double.isFinite(v)) return Double.NaN;
        if (at == p.length()) return kind == Arg.NUMBER || v == 0 ? v : Double.NaN;
        if (!css) return Double.NaN;
        String unit = p.substring(at);
        return switch (kind) {
            case LENGTH -> CssUnits.absolutePx(v, unit); // 字・ビューポートに依る長さは読まない
            case ANGLE -> {
                Double deg = CssUnits.degrees(v, unit);
                yield deg == null ? Double.NaN : deg;
            }
            case NUMBER -> Double.NaN;
        };
    }
}
