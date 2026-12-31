package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;
import io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasGradient;
import io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasPattern;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.canvas_2d.Paint;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasRenderingContext2D;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/**
 * SVG の塗り（{@code fill}・{@code stroke}。{@link SvgRenderer} の委譲。BX-323B の 5）: 色と、{@code url(#id)} が指す塗りの口 —
 * {@code linearGradient} / {@code radialGradient}（{@code gradientUnits} / {@code gradientTransform} / {@code spreadMethod}）と {@code pattern}
 * （{@code patternUnits} / {@code patternContentUnits} / {@code patternTransform} / {@code viewBox}）。属性と中身は {@code href} の先から継ぐ。
 *
 * <p>何が壊れていたか: {@code <pattern>} を読まず、それを塗りにした図形を描かなかった（WPT {@code css-transforms/matrix/svg-matrix-*} の 69 件）。</p>
 */
final class SvgPaintServers {
    /** タイルの辺の画素数の上限（大きく拡大したタイルは、この画素数から引き伸ばす）。 */
    private static final int MAX_TILE = 4096;

    private final SvgRenderer r;
    /** 中身を描いている途中の {@code <pattern>}（自分を塗りに使う循環を断つ）。 */
    private final Set<HtmlNode> active = new HashSet<>();

    SvgPaintServers(SvgRenderer r) {
        this.r = r;
    }

    /** {@code fill}・{@code stroke} の値の塗り。{@code null} は塗らない。{@code bbox} は塗る形の外接の矩形（線の太さを含まない。無ければ null）。 */
    Paint of(String value, SvgStyle st, double[] bbox, double opacity) {
        if (value == null) return null;
        String v = value.trim();
        if (v.isEmpty() || v.equalsIgnoreCase("none")) return null;
        double alpha = SvgUnits.clamp01(opacity);
        if (v.regionMatches(true, 0, "url(", 0, 4)) {
            int close = v.indexOf(')');
            if (close < 0) return null;
            String ref = v.substring(4, close).trim();
            if (ref.length() >= 2 && (ref.startsWith("\"") || ref.startsWith("'"))) ref = ref.substring(1, ref.length() - 1);
            String fallback = v.substring(close + 1).trim();
            HtmlNode server = ref.startsWith("#") ? r.ids.get(ref.substring(1)) : null;
            Paint g = server != null && server.tag.equals("pattern") ? patternFor(server, bbox, alpha) : gradientFor(server, bbox, alpha);
            if (g != null) return g;
            return fallback.isEmpty() ? null : of(fallback, st, bbox, opacity);
        }
        if (v.equalsIgnoreCase("currentcolor")) v = st.get("color") == null ? "black" : st.get("color");
        if (!ColorParser.isColor(v)) return null;
        int argb = ColorParser.parseColor(v);
        return Paint.solid(withAlpha(argb, alpha));
    }

    /**
     * {@code <pattern>}（SVG 2 §14.3）: タイル 1 枚の中身を、画面での大きさの画素に描いて敷き詰める塗りにする。タイルの位置と大きさは
     * {@code patternUnits}（既定は形の箱）、中身の座標はタイルの左上が原点で、{@code viewBox}（あれば）か {@code patternContentUnits} の単位。
     * 大きさ 0・中身の無いタイル・自分を塗りに使う循環は塗らない（null）。
     */
    private Paint patternFor(HtmlNode p, double[] bbox, double alpha) {
        boolean box = !"userspaceonuse".equals(lower(inherited(p, "patternunits")));
        boolean contentBox = "objectboundingbox".equals(lower(inherited(p, "patterncontentunits")));
        HtmlNode framed = carrier(p, n -> n.getAttribute("viewbox") != null), content = carrier(p, SvgPaintServers::hasElements);
        double[] vb = framed == null ? null : SvgSize.viewBox(framed);
        if (content == null || framed != null && SvgSize.viewBoxDisablesRendering(framed)) return null;
        double bw = bbox == null ? 0 : bbox[2] - bbox[0], bh = bbox == null ? 0 : bbox[3] - bbox[1];
        if ((box || contentBox && vb == null) && !(bw > 0 && bh > 0)) return null;
        double refW = box ? 1 : r.vpW, refH = box ? 1 : r.vpH;
        SvgStyle own = r.root.child(p);
        double x = own.length(inherited(p, "x"), 0, refW), y = own.length(inherited(p, "y"), 0, refH);
        double w = own.length(inherited(p, "width"), 0, refW), h = own.length(inherited(p, "height"), 0, refH);
        if (box) {
            x = bbox[0] + x * bw;
            y = bbox[1] + y * bh;
            w *= bw;
            h *= bh;
        }
        if (!(w > 0) || !(h > 0) || !active.add(p)) return null;
        try {
            Matrix2D place = Matrix2D.translate(x, y), pt = SvgTransforms.attribute(inherited(p, "patterntransform"));
            if (pt != null) place = pt.multiply(place);
            Matrix2D device = r.ctx.getTransform().multiply(place);
            int pw = pixels(w * Math.hypot(device.a(), device.b())), ph = pixels(h * Math.hypot(device.c(), device.d()));
            Matrix2D toPixels = Matrix2D.scale(pw / w, ph / h);
            if (vb != null) toPixels = toPixels.multiply(SvgSize.viewBoxTransform(vb, vb[2], vb[3], w, h, inherited(p, "preserveaspectratio")));
            else if (contentBox) toPixels = toPixels.multiply(Matrix2D.scale(bw, bh));
            CanvasRenderingContext2D tile = new CanvasRenderingContext2D(pw, ph);
            if (r.fonts() != null) tile.fonts(r.fonts());
            SvgStyle st = r.root.child(content);
            r.paintInto(tile, toPixels, false, vb != null ? vb[2] : contentBox ? 1 : r.vpW, vb != null ? vb[3] : contentBox ? 1 : r.vpH,
                    () -> r.renderChildren(content, st, active.size()));
            Pixmap bits = tile.bitmap();
            if (alpha < 1) {
                int[] px = bits.pixels();
                for (int i = 0; i < px.length; i++) if (px[i] != 0) px[i] = faded(px[i], alpha);
            }
            return new CanvasPattern(bits, "repeat").setTransform(place.multiply(Matrix2D.scale(w / pw, h / ph)));
        } finally {
            active.remove(p);
        }
    }

    /** タイルの辺の画素数（1 〜 {@link #MAX_TILE}。画面での大きさを画素へ丸める）。 */
    private static int pixels(double size) {
        return (int) Math.max(1, Math.min(MAX_TILE, Math.round(size)));
    }

    /** 事前乗算の色 {@code c} の {@code alpha} 倍。 */
    private static int faded(int c, double alpha) {
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) out |= (int) Math.round(((c >>> shift) & 0xFF) * alpha) << shift;
        return out;
    }

    private static boolean hasElements(HtmlNode n) {
        for (HtmlNode c : n.children()) if (c.nodeType == NodeType.ELEMENT) return true;
        return false;
    }

    /** {@code href} をたどって {@code has} を満たす最初の要素。無ければ null。 */
    private HtmlNode carrier(HtmlNode g, Predicate<HtmlNode> has) {
        HtmlNode cur = g;
        for (int i = 0; i < 8 && cur != null; i++, cur = hrefTarget(cur)) if (has.test(cur)) return cur;
        return null;
    }

    private Paint gradientFor(HtmlNode g, double[] bbox, double alpha) {
        if (g == null || !(g.tag.equals("lineargradient") || g.tag.equals("radialgradient"))) return null;
        boolean objectBox = !"userspaceonuse".equals(lower(inherited(g, "gradientunits")));
        if (objectBox && (bbox == null || bbox[2] - bbox[0] <= 0 || bbox[3] - bbox[1] <= 0)) return null;
        List<HtmlNode> stops = stopsOf(g);
        if (stops.isEmpty()) return null;
        if (stops.size() == 1) {
            return Paint.solid(withAlpha(stopColor(stops.get(0)), alpha * stopOpacity(stops.get(0))));
        }
        double bw = bbox == null ? 1 : bbox[2] - bbox[0];
        double bh = bbox == null ? 1 : bbox[3] - bbox[1];
        double refW = objectBox ? 1 : r.vpW, refH = objectBox ? 1 : r.vpH;
        CanvasGradient grad;
        SvgStyle own = r.root.child(g);
        if (g.tag.equals("lineargradient")) {
            grad = CanvasGradient.linear(
                    own.length(inherited(g, "x1"), 0, refW), own.length(inherited(g, "y1"), 0, refH),
                    own.length(inherited(g, "x2"), objectBox ? 1 : refW, refW), own.length(inherited(g, "y2"), 0, refH));
        } else {
            double cx = own.length(inherited(g, "cx"), objectBox ? 0.5 : refW / 2, refW);
            double cy = own.length(inherited(g, "cy"), objectBox ? 0.5 : refH / 2, refH);
            double radius = own.length(inherited(g, "r"), objectBox ? 0.5 : Math.min(refW, refH) / 2, Math.min(refW, refH));
            double fx = inherited(g, "fx") == null ? cx : own.length(inherited(g, "fx"), cx, refW);
            double fy = inherited(g, "fy") == null ? cy : own.length(inherited(g, "fy"), cy, refH);
            grad = CanvasGradient.radial(fx, fy, 0, cx, cy, Math.max(0, radius));
        }
        double last = 0;
        for (HtmlNode s : stops) {
            double off = offset(s.getAttribute("offset"));
            off = Math.max(last, Math.min(1, off));
            last = off;
            grad.addColorStop(off, withAlpha(stopColor(s), alpha * stopOpacity(s)));
        }
        grad.spread(switch (String.valueOf(lower(inherited(g, "spreadmethod")))) {
            case "reflect" -> CanvasGradient.Spread.REFLECT;
            case "repeat" -> CanvasGradient.Spread.REPEAT;
            default -> CanvasGradient.Spread.PAD;
        });
        Matrix2D m = Matrix2D.IDENTITY;
        if (objectBox) m = Matrix2D.translate(bbox[0], bbox[1]).multiply(Matrix2D.scale(bw, bh));
        Matrix2D gt = SvgTransforms.attribute(inherited(g, "gradienttransform"));
        if (gt != null) m = m.multiply(gt);
        grad.transform(m);
        return grad;
    }

    private static double offset(String s) {
        if (s == null) return 0;
        double v = CssUnits.ratio(s);
        return Double.isNaN(v) ? 0 : v;
    }

    private int stopColor(HtmlNode stop) {
        SvgStyle st = r.root.child(stop);
        String c = st.local("stop-color");
        if (c == null) return 0xFF000000;
        if (c.equalsIgnoreCase("currentcolor")) c = st.get("color") == null ? "black" : st.get("color");
        return ColorParser.isColor(c) ? ColorParser.parseColor(c) : 0xFF000000;
    }

    private double stopOpacity(HtmlNode stop) {
        return SvgUnits.alpha(r.root.child(stop).local("stop-opacity"));
    }

    /** {@code href} をたどって stop を持つ最初のグラデーションの stop を返す。 */
    private List<HtmlNode> stopsOf(HtmlNode g) {
        HtmlNode cur = g;
        for (int i = 0; i < 8 && cur != null; i++) {
            List<HtmlNode> out = new ArrayList<>();
            for (HtmlNode c : cur.children()) if (c.nodeType == NodeType.ELEMENT && c.tag.equals("stop")) out.add(c);
            if (!out.isEmpty()) return out;
            cur = hrefTarget(cur);
        }
        return List.of();
    }

    private HtmlNode hrefTarget(HtmlNode n) {
        String href = n.getAttributeOr("href", n.getAttribute("xlink:href"));
        return href != null && href.startsWith("#") ? r.ids.get(href.substring(1)) : null;
    }

    /** グラデーションの属性は {@code href} の先から継承する。 */
    private String inherited(HtmlNode g, String attr) {
        HtmlNode cur = g;
        for (int i = 0; i < 8 && cur != null; i++) {
            String v = cur.getAttribute(attr);
            if (v != null) return v;
            cur = hrefTarget(cur);
        }
        return null;
    }

    private static String lower(String s) {
        return s == null ? null : s.trim().toLowerCase(Locale.ROOT);
    }

    private static int withAlpha(int argb, double alpha) {
        int a = (int) Math.round(((argb >>> 24) & 0xFF) * SvgUnits.clamp01(alpha));
        return (a << 24) | (argb & 0x00FFFFFF);
    }
}
