package com.nishiyu.enderframelib.core.raster.svg;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.NodeType;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import com.nishiyu.enderframelib.core.raster.Path2D;

/**
 * SVG の要素の境界の箱（SVG 2 §8.10 の {@code fill-box}・{@code stroke-box}。M9-3B ②）: 切り抜き・マスクの {@code objectBoundingBox} と、基本図形の
 * {@code clip-path} の参照の箱。座標は要素の利用者空間（要素自身の {@code transform} は含まない。子の {@code transform} は含む）。
 *
 * <p>容器（{@code g}・{@code a}・{@code switch}）は描く子の箱の和、{@code use} は参照先の箱を {@code x}・{@code y} だけ動かした箱、入れ子の
 * {@code svg} と {@code image} はそのビューポートの矩形、文字は {@link SvgRenderer#textBounds} の近似（描くときのグラデーションの箱と同じ）。{@code stroke-box} は
 * 線を描く図形の箱を線の太さの半分だけ広げる（端と結合の形は見ない。制約）。</p>
 */
final class SvgBounds {
    private static final int MAX_DEPTH = 32;

    private SvgBounds() {}

    /** 要素 {@code el}（宣言の値 {@code st}）の箱 {@code {x0, y0, x1, y1}}。形が無ければ null。 */
    static double[] of(SvgRenderer r, HtmlNode el, SvgRenderer.Style st, boolean stroke) {
        return of(r, el, st, stroke, 0);
    }

    private static double[] of(SvgRenderer r, HtmlNode el, SvgRenderer.Style st, boolean stroke, int depth) {
        if (depth > MAX_DEPTH) return null;
        return switch (el.tag) {
            case "rect", "circle", "ellipse", "line", "polyline", "polygon", "path" -> shape(r, el, st, stroke);
            case "text" -> r.textBounds(el, st);
            case "image" -> SvgImageElement.box(r, el, st, r.images);
            case "g", "a", "switch", "symbol" -> children(r, el, st, stroke, depth);
            case "svg" -> {
                SvgSize.Size s = SvgSize.of(el);
                double x = SvgSize.length(el.getAttribute("x"), 0, r.vpW, 16), y = SvgSize.length(el.getAttribute("y"), 0, r.vpH, 16);
                double w = Double.isNaN(s.width()) ? r.vpW : s.width(), h = Double.isNaN(s.height()) ? r.vpH : s.height();
                yield w > 0 && h > 0 ? new double[]{x, y, x + w, y + h} : null;
            }
            case "use" -> {
                HtmlNode target = r.useTarget(el);
                if (target == null) yield null;
                double[] b = of(r, target, r.styleFor(target, st), stroke, depth + 1);
                Matrix2D m = Matrix2D.translate(SvgSize.length(el.getAttribute("x"), 0, r.vpW, 16),
                        SvgSize.length(el.getAttribute("y"), 0, r.vpH, 16));
                if (!target.tag.equals("symbol")) {
                    Matrix2D t = r.transformOf(target, r.styleFor(target, st));
                    if (t != null) m = m.multiply(t);
                }
                yield b == null ? null : transform(b, m);
            }
            default -> null;
        };
    }

    private static double[] shape(SvgRenderer r, HtmlNode el, SvgRenderer.Style st, boolean stroke) {
        Path2D p = SvgShapes.path(el, st::local, r.vpW, r.vpH);
        double[] b = p == null ? null : p.bounds(Matrix2D.IDENTITY);
        if (b == null || !stroke) return b;
        String paint = st.get("stroke");
        if (paint == null || paint.equalsIgnoreCase("none")) return b;
        double half = r.strokeWidth(st) / 2;
        return new double[]{b[0] - half, b[1] - half, b[2] + half, b[3] + half};
    }

    /** 描く子の箱の和（{@code display: none} と描かない要素は除く）。 */
    private static double[] children(SvgRenderer r, HtmlNode el, SvgRenderer.Style st, boolean stroke, int depth) {
        double[] out = null;
        for (HtmlNode c : el.children()) {
            if (c.nodeType != NodeType.ELEMENT || SvgRenderer.NON_RENDERED.contains(c.tag)) continue;
            SvgRenderer.Style cs = r.styleFor(c, st);
            if ("none".equals(cs.local("display"))) continue;
            double[] b = of(r, c, cs, stroke, depth + 1);
            if (b == null) continue;
            Matrix2D t = r.transformOf(c, cs);
            if (t != null) b = transform(b, t);
            out = out == null ? b : new double[]{Math.min(out[0], b[0]), Math.min(out[1], b[1]), Math.max(out[2], b[2]), Math.max(out[3], b[3])};
        }
        return out;
    }

    /** 箱の 4 隅を {@code m} で写した外接矩形。 */
    static double[] transform(double[] b, Matrix2D m) {
        double x0 = Double.POSITIVE_INFINITY, y0 = Double.POSITIVE_INFINITY, x1 = Double.NEGATIVE_INFINITY, y1 = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 4; i++) {
            double x = (i & 1) == 0 ? b[0] : b[2], y = (i & 2) == 0 ? b[1] : b[3];
            double tx = m.applyX(x, y), ty = m.applyY(x, y);
            x0 = Math.min(x0, tx);
            y0 = Math.min(y0, ty);
            x1 = Math.max(x1, tx);
            y1 = Math.max(y1, ty);
        }
        return new double[]{x0, y0, x1, y1};
    }
}
