package com.nishiyu.enderframelib.core.raster.svg;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.raster.Path2D;

import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

/**
 * SVG の基本図形（{@code rect}・{@code circle}・{@code ellipse}・{@code line}・{@code polyline}・{@code polygon}・{@code path}）を
 * パスにする（SVG 1.1 §9。{@link SvgRenderer} から分けた。描き方・塗り方は持たない）。長さの割合はビューポート {@code w × h} から読む。
 *
 * <p>SVG 2 の幾何のプロパティ（{@code x}・{@code y}・{@code width}・{@code height}・{@code cx}・{@code cy}・{@code r}・{@code rx}・{@code ry}・{@code d}。
 * SVG 2 §10.4〜）は CSS の宣言（規則と {@code style} 属性）が属性より勝つ（M9-3B ②。以前は属性だけを読み、{@code rect { width: 100px }} の
 * 図形を描かなかった。WPT {@code mask-repeat-*-svg}）。{@code rect} の {@code width}・{@code height} の {@code auto} は 0、{@code rx}・{@code ry} の
 * {@code auto} は他方の値。</p>
 */
final class SvgShapes {

    /** CSS で書ける幾何のプロパティ（{@link SvgRenderer#CSS_ONLY} に入れて規則と {@code style} 属性から読む）。 */
    static final Set<String> GEOMETRY = Set.of("x", "y", "width", "height", "cx", "cy", "r", "rx", "ry", "d");

    private SvgShapes() {}

    /**
     * 図形 {@code el} のパス。{@code css} は要素の CSS の宣言を引く口（幾何のプロパティ。null なら属性だけ）。図形でない・描かない大きさ（幅か
     * 半径が 0 以下・点が足りない）なら null。
     */
    static Path2D path(HtmlNode el, Function<String, String> css, double w, double h) {
        Path2D p = new Path2D();
        double diag = Math.sqrt((w * w + h * h) / 2);
        switch (el.tag) {
            case "rect" -> {
                double x = length(geo(el, css, "x"), 0, w), y = length(geo(el, css, "y"), 0, h);
                double rw = length(zeroIfAuto(geo(el, css, "width")), 0, w), rh = length(zeroIfAuto(geo(el, css, "height")), 0, h);
                if (!(rw > 0) || !(rh > 0)) return null;
                String rxs = nullIfAuto(geo(el, css, "rx")), rys = nullIfAuto(geo(el, css, "ry"));
                double rx = rxs == null ? Double.NaN : length(rxs, 0, w);
                double ry = rys == null ? Double.NaN : length(rys, 0, h);
                if (Double.isNaN(rx) && Double.isNaN(ry)) {
                    p.rect(x, y, rw, rh);
                } else {
                    if (Double.isNaN(rx)) rx = ry;
                    if (Double.isNaN(ry)) ry = rx;
                    rx = Math.min(Math.max(0, rx), rw / 2);
                    ry = Math.min(Math.max(0, ry), rh / 2);
                    roundRect(p, x, y, rw, rh, rx, ry);
                }
            }
            case "circle" -> {
                double r = length(geo(el, css, "r"), 0, diag);
                if (!(r > 0)) return null;
                p.ellipse(length(geo(el, css, "cx"), 0, w), length(geo(el, css, "cy"), 0, h), r, r, 0, 0, Math.PI * 2, false);
                p.closePath();
            }
            case "ellipse" -> {
                String rxs = nullIfAuto(geo(el, css, "rx")), rys = nullIfAuto(geo(el, css, "ry"));
                double rx = length(rxs != null ? rxs : rys, 0, w), ry = length(rys != null ? rys : rxs, 0, h);
                if (!(rx > 0) || !(ry > 0)) return null;
                p.ellipse(length(geo(el, css, "cx"), 0, w), length(geo(el, css, "cy"), 0, h), rx, ry, 0, 0, Math.PI * 2, false);
                p.closePath();
            }
            case "line" -> {
                p.moveTo(length(el.getAttribute("x1"), 0, w), length(el.getAttribute("y1"), 0, h));
                p.lineTo(length(el.getAttribute("x2"), 0, w), length(el.getAttribute("y2"), 0, h));
            }
            case "polyline", "polygon" -> {
                double[] pts = SvgRenderer.numbers(el.getAttribute("points"));
                if (pts.length < 4) return null;
                p.moveTo(pts[0], pts[1]);
                for (int i = 2; i + 1 < pts.length; i += 2) p.lineTo(pts[i], pts[i + 1]);
                if (el.tag.equals("polygon")) p.closePath();
            }
            case "path" -> {
                String d = pathData(geo(el, css, "d"));
                if (d == null) return null;
                return Path2D.fromSvg(d);
            }
            default -> {
                return null;
            }
        }
        return p;
    }

    /** 楕円の角の矩形（{@code rx} と {@code ry} が違ってもよい）。4 つの四分円弧を 3 次ベジェで近似する。 */
    private static void roundRect(Path2D p, double x, double y, double w, double h, double rx, double ry) {
        if (rx <= 0 || ry <= 0) {
            p.rect(x, y, w, h);
            return;
        }
        final double k = 0.5522847498307936;
        double kx = rx * k, ky = ry * k;
        p.moveTo(x + rx, y);
        p.lineTo(x + w - rx, y);
        p.cubicTo(x + w - rx + kx, y, x + w, y + ry - ky, x + w, y + ry);
        p.lineTo(x + w, y + h - ry);
        p.cubicTo(x + w, y + h - ry + ky, x + w - rx + kx, y + h, x + w - rx, y + h);
        p.lineTo(x + rx, y + h);
        p.cubicTo(x + rx - kx, y + h, x, y + h - ry + ky, x, y + h - ry);
        p.lineTo(x, y + ry);
        p.cubicTo(x, y + ry - ky, x + rx - kx, y, x + rx, y);
        p.closePath();
    }

    private static double length(String s, double def, double ref) {
        return SvgSize.length(s, def, ref, 16);
    }

    /** 幾何のプロパティ {@code name} の値: CSS の宣言があればそれ、無ければ属性。 */
    private static String geo(HtmlNode el, Function<String, String> css, String name) {
        String v = css != null ? css.apply(name) : null;
        return v != null ? v : el.getAttribute(name);
    }

    private static String zeroIfAuto(String v) {
        return v != null && v.trim().equalsIgnoreCase("auto") ? "0" : v;
    }

    private static String nullIfAuto(String v) {
        return v == null || v.trim().equalsIgnoreCase("auto") ? null : v;
    }

    /** {@code d} の値（属性のパスの字句か、CSS の {@code path("…")}）のパスの字句。{@code none} は null。 */
    private static String pathData(String v) {
        if (v == null) return null;
        String t = v.trim();
        if (t.equalsIgnoreCase("none")) return null;
        if (t.toLowerCase(Locale.ROOT).startsWith("path(") && t.endsWith(")")) {
            t = t.substring(5, t.length() - 1).trim();
            if (t.length() >= 2 && (t.charAt(0) == '"' || t.charAt(0) == '\'') && t.charAt(t.length() - 1) == t.charAt(0)) t = t.substring(1, t.length() - 1);
        }
        return t;
    }
}
