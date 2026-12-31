package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.vector_path.Path2D;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * {@code <clipPath>} の中身（CSS Masking 1 §6.1）を図形のパスにする（BX-323B ②。{@link SvgRenderer} の SVG の中の {@code clip-path} と、文書の要素の
 * {@code clip-path: url(#id)}（{@link SvgReference}）が同じ読み方を使う）。
 *
 * <p>子は基本図形と、図形を直に指す {@code <use>} だけ（{@code <text>} は切る形にしない。制約）。{@code display: none}・{@code visibility: hidden} の子は
 * 形に入れない。子ごとに {@code clip-rule}（無ければ {@code <clipPath>} から継ぐ）を持ち、座標は {@code <clipPath>} と子の {@code transform}（CSS の
 * {@code transform} を含む。{@link SvgTransforms}）を掛けた
 * {@code clipPathUnits} の座標で返す。</p>
 */
final class SvgClipPaths {
    private static final Set<String> SHAPES = Set.of("rect", "circle", "ellipse", "line", "polyline", "polygon", "path");

    private SvgClipPaths() {}

    /** 子 1 つの形と、その塗りの規則が {@code evenodd} か。 */
    record Child(Path2D path, boolean evenOdd) {}

    /**
     * {@code <clipPath>} の要素 {@code cp}（値 {@code own}）の子の形。{@code ids} は {@code <use>} の参照先を引く表、{@code vpW × vpH} は長さの
     * 割合の基準。
     */
    static List<Child> children(HtmlNode cp, SvgStyle own, Map<String, HtmlNode> ids, double vpW, double vpH) {
        Matrix2D base = transformOf(cp, own, ids, vpW, vpH);
        if (base == null) base = Matrix2D.IDENTITY;
        List<Child> out = new ArrayList<>();
        for (HtmlNode c : cp.children()) {
            if (c.nodeType != NodeType.ELEMENT) continue;
            SvgStyle st = own.child(c);
            if (hidden(st)) continue;
            Matrix2D m = base;
            Matrix2D ct = transformOf(c, st, ids, vpW, vpH);
            if (ct != null) m = m.multiply(ct);
            HtmlNode shape = c;
            if (c.tag.equals("use")) { // 図形を直に指す use（SVG 1.1 §14.3.5）
                shape = useTarget(c, ids);
                if (shape == null) continue;
                m = m.multiply(Matrix2D.translate(st.length(c.getAttribute("x"), 0, vpW), st.length(c.getAttribute("y"), 0, vpH)));
                st = st.child(shape);
                if (hidden(st)) continue;
                Matrix2D of = transformOf(shape, st, ids, vpW, vpH);
                if (of != null) m = m.multiply(of);
            }
            if (!SHAPES.contains(shape.tag)) continue;
            Path2D p = SvgShapes.path(shape, st, vpW, vpH);
            if (p == null || p.isEmpty()) continue;
            out.add(new Child(new Path2D().append(p, m), "evenodd".equals(lower(st.get("clip-rule")))));
        }
        return out;
    }

    /**
     * 要素の変換（{@link SvgTransforms#of}。{@code style} 属性・規則の CSS の値と属性の字句を分けて読む）。{@code fill-box}・{@code stroke-box} の参照の箱は
     * 図形のパスの境界の箱（{@code <use>} は参照先の箱を {@code x}・{@code y} だけ動かした箱。切り抜きは線を描かないので {@code stroke-box} も線を
     * 含めない。制約）、ほかの要素と {@code view-box} は {@code vpW × vpH}。
     */
    private static Matrix2D transformOf(HtmlNode el, SvgStyle st, Map<String, HtmlNode> ids, double vpW, double vpH) {
        return SvgTransforms.of(el, name -> st.computed(st.local(name)), kind -> {
            if (kind != SvgTransforms.BoxKind.VIEW) {
                double[] b = shapeBox(el, st, ids, vpW, vpH);
                if (b != null) return b;
            }
            return new double[]{0, 0, vpW, vpH};
        });
    }

    /** 図形（か図形を直に指す {@code <use>}）の境界の箱。ほかは null。 */
    private static double[] shapeBox(HtmlNode el, SvgStyle st, Map<String, HtmlNode> ids, double vpW, double vpH) {
        HtmlNode shape = el;
        SvgStyle own = st;
        double dx = 0, dy = 0;
        if (el.tag.equals("use")) {
            shape = useTarget(el, ids);
            if (shape == null) return null;
            dx = st.length(el.getAttribute("x"), 0, vpW);
            dy = st.length(el.getAttribute("y"), 0, vpH);
            own = st.child(shape);
        }
        if (!SHAPES.contains(shape.tag)) return null;
        Path2D p = SvgShapes.path(shape, own, vpW, vpH);
        double[] b = p == null ? null : p.bounds(Matrix2D.IDENTITY);
        return b == null ? null : new double[]{b[0] + dx, b[1] + dy, b[2] + dx, b[3] + dy};
    }

    private static HtmlNode useTarget(HtmlNode use, Map<String, HtmlNode> ids) {
        String href = use.getAttributeOr("href", use.getAttribute("xlink:href"));
        return href != null && href.startsWith("#") ? ids.get(href.substring(1)) : null;
    }

    /** 形に入れない子（{@code display: none}・{@code visibility: hidden | collapse}）か。 */
    private static boolean hidden(SvgStyle st) {
        String v = lower(st.local("visibility"));
        return "none".equals(lower(st.local("display"))) || "hidden".equals(v) || "collapse".equals(v);
    }

    /** 前後の空白を除いて小文字にした値。null・空は null。 */
    static String lower(String s) {
        if (s == null) return null;
        String t = s.trim().toLowerCase(Locale.ROOT);
        return t.isEmpty() ? null : t;
    }
}
