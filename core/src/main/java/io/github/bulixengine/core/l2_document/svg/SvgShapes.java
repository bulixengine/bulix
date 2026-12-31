package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.raster.vector_path.Path2D;

import java.util.Locale;
import java.util.Set;

/**
 * SVG の基本図形（{@code rect}・{@code circle}・{@code ellipse}・{@code line}・{@code polyline}・{@code polygon}・{@code path}）を
 * パスにする（SVG 1.1 §9。{@link SvgRenderer} から分けた。描き方・塗り方は持たない）。長さの割合はビューポート {@code w × h} から読む。
 *
 * <p>SVG 2 の幾何のプロパティ（{@code x}・{@code y}・{@code width}・{@code height}・{@code cx}・{@code cy}・{@code r}・{@code rx}・{@code ry}・{@code d}。
 * SVG 2 §10.4〜）は CSS の宣言（規則と {@code style} 属性）が属性より勝つ（BX-323B ②。以前は属性だけを読み、{@code rect { width: 100px }} の
 * 図形を描かなかった。WPT {@code mask-repeat-*-svg}）。{@code rect} の {@code width}・{@code height} の {@code auto} は 0、{@code rx}・{@code ry} の
 * {@code auto} は他方の値。</p>
 */
final class SvgShapes {

    /** CSS で書ける幾何のプロパティ（{@link SvgStyle#declarable}。規則と {@code style} 属性から読む）。 */
    static final Set<String> GEOMETRY = Set.of("x", "y", "width", "height", "cx", "cy", "r", "rx", "ry", "d");

    private SvgShapes() {}

    /**
     * 図形 {@code el}（値 {@code st}）のパス。長さの割合は {@code w × h} に対して。図形でない・描かない大きさ（幅か半径が 0 以下・点が
     * 足りない）なら null。
     */
    static Path2D path(HtmlNode el, SvgStyle st, double w, double h) {
        Path2D p = new Path2D();
        double diag = Math.sqrt((w * w + h * h) / 2);
        switch (el.tag) {
            case "rect" -> {
                double x = st.length(st.geometry(el, "x"), 0, w), y = st.length(st.geometry(el, "y"), 0, h);
                double rw = st.length(zeroIfAuto(st.geometry(el, "width")), 0, w), rh = st.length(zeroIfAuto(st.geometry(el, "height")), 0, h);
                if (!(rw > 0) || !(rh > 0)) return null;
                String rxs = nullIfAuto(st.geometry(el, "rx")), rys = nullIfAuto(st.geometry(el, "ry"));
                double rx = rxs == null ? Double.NaN : st.length(rxs, 0, w);
                double ry = rys == null ? Double.NaN : st.length(rys, 0, h);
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
                double r = st.length(st.geometry(el, "r"), 0, diag);
                if (!(r > 0)) return null;
                p.ellipse(st.length(st.geometry(el, "cx"), 0, w), st.length(st.geometry(el, "cy"), 0, h), r, r, 0, 0, Math.PI * 2, false);
                p.closePath();
            }
            case "ellipse" -> {
                String rxs = nullIfAuto(st.geometry(el, "rx")), rys = nullIfAuto(st.geometry(el, "ry"));
                double rx = st.length(rxs != null ? rxs : rys, 0, w), ry = st.length(rys != null ? rys : rxs, 0, h);
                if (!(rx > 0) || !(ry > 0)) return null;
                p.ellipse(st.length(st.geometry(el, "cx"), 0, w), st.length(st.geometry(el, "cy"), 0, h), rx, ry, 0, 0, Math.PI * 2, false);
                p.closePath();
            }
            case "line" -> {
                p.moveTo(st.length(el.getAttribute("x1"), 0, w), st.length(el.getAttribute("y1"), 0, h));
                p.lineTo(st.length(el.getAttribute("x2"), 0, w), st.length(el.getAttribute("y2"), 0, h));
            }
            case "polyline", "polygon" -> {
                double[] pts = SvgRenderer.numbers(el.getAttribute("points"));
                if (pts.length < 4) return null;
                p.moveTo(pts[0], pts[1]);
                for (int i = 2; i + 1 < pts.length; i += 2) p.lineTo(pts[i], pts[i + 1]);
                if (el.tag.equals("polygon")) p.closePath();
            }
            case "path" -> {
                String d = pathData(st.geometry(el, "d"));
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
