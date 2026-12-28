package io.github.bulixengine.core.raster.svg;

import io.github.bulixengine.core.css.UnitBasis;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.NodeType;
import io.github.bulixengine.core.raster.Matrix2D;
import io.github.bulixengine.core.raster.Path2D;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * {@code <clipPath>} の中身（CSS Masking 1 §6.1）を図形のパスにする（M9-3B ②。{@link SvgRenderer} の SVG の中の {@code clip-path} と、文書の要素の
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
     * {@code <clipPath>} の要素 {@code cp} の子の形。{@code declared} は規則の提示属性の宣言（{@link SvgCascade#of}）、{@code ids} は {@code <use>} の
     * 参照先を引く表、{@code vpW × vpH} は長さの割合の基準。
     */
    static List<Child> children(HtmlNode cp, Map<HtmlNode, Map<String, String>> declared, Map<String, HtmlNode> ids, double vpW, double vpH) {
        Matrix2D base = transformOf(cp, declared, ids, vpW, vpH);
        if (base == null) base = Matrix2D.IDENTITY;
        boolean inheritedEvenOdd = "evenodd".equals(prop(cp, "clip-rule", declared));
        List<Child> out = new ArrayList<>();
        for (HtmlNode c : cp.children()) {
            if (c.nodeType != NodeType.ELEMENT || hidden(c, declared)) continue;
            Matrix2D m = base;
            Matrix2D ct = transformOf(c, declared, ids, vpW, vpH);
            if (ct != null) m = m.multiply(ct);
            HtmlNode shape = c;
            if (c.tag.equals("use")) { // 図形を直に指す use（SVG 1.1 §14.3.5）
                shape = useTarget(c, ids);
                if (shape == null || hidden(shape, declared)) continue;
                m = m.multiply(Matrix2D.translate(SvgUnits.length(c.getAttribute("x"), 0, vpW), SvgUnits.length(c.getAttribute("y"), 0, vpH)));
                Matrix2D st = transformOf(shape, declared, ids, vpW, vpH);
                if (st != null) m = m.multiply(st);
            }
            if (!SHAPES.contains(shape.tag)) continue;
            HtmlNode geometry = shape;
            Path2D p = SvgShapes.path(shape, name -> css(geometry, name, declared), vpW, vpH);
            if (p == null || p.isEmpty()) continue;
            String rule = prop(shape, "clip-rule", declared);
            if (rule == null && shape != c) rule = prop(c, "clip-rule", declared);
            boolean evenOdd = rule == null ? inheritedEvenOdd : "evenodd".equals(rule);
            out.add(new Child(new Path2D().append(p, m), evenOdd));
        }
        return out;
    }

    /**
     * 要素の変換（{@link SvgTransforms#of}。{@code style} 属性・規則の CSS の値と属性の字句を分けて読む）。{@code fill-box}・{@code stroke-box} の参照の箱は
     * 図形のパスの境界の箱（{@code <use>} は参照先の箱を {@code x}・{@code y} だけ動かした箱。切り抜きは線を描かないので {@code stroke-box} も線を
     * 含めない。制約）、ほかの要素と {@code view-box} は {@code vpW × vpH}。
     */
    private static Matrix2D transformOf(HtmlNode el, Map<HtmlNode, Map<String, String>> declared, Map<String, HtmlNode> ids, double vpW, double vpH) {
        UnitBasis units = SvgUnits.basis(vpW, vpH, SvgUnits.length(css(el, "font-size", declared), SvgUnits.FONT_SIZE, 0));
        return SvgTransforms.of(el, name -> SvgUnits.computed(css(el, name, declared), units), kind -> {
            if (kind != SvgTransforms.BoxKind.VIEW) {
                double[] b = shapeBox(el, declared, ids, vpW, vpH);
                if (b != null) return b;
            }
            return new double[]{0, 0, vpW, vpH};
        });
    }

    /** 図形（か図形を直に指す {@code <use>}）の境界の箱。ほかは null。 */
    private static double[] shapeBox(HtmlNode el, Map<HtmlNode, Map<String, String>> declared, Map<String, HtmlNode> ids, double vpW, double vpH) {
        HtmlNode shape = el;
        double dx = 0, dy = 0;
        if (el.tag.equals("use")) {
            shape = useTarget(el, ids);
            if (shape == null) return null;
            dx = SvgUnits.length(el.getAttribute("x"), 0, vpW);
            dy = SvgUnits.length(el.getAttribute("y"), 0, vpH);
        }
        if (!SHAPES.contains(shape.tag)) return null;
        HtmlNode geometry = shape;
        Path2D p = SvgShapes.path(shape, name -> css(geometry, name, declared), vpW, vpH);
        double[] b = p == null ? null : p.bounds(Matrix2D.IDENTITY);
        return b == null ? null : new double[]{b[0] + dx, b[1] + dy, b[2] + dx, b[3] + dy};
    }

    private static HtmlNode useTarget(HtmlNode use, Map<String, HtmlNode> ids) {
        String href = use.getAttributeOr("href", use.getAttribute("xlink:href"));
        return href != null && href.startsWith("#") ? ids.get(href.substring(1)) : null;
    }

    /** 要素の CSS の宣言（{@code style} 属性 &gt; 規則。提示属性は含まない。{@code !important} は取り除く）。無ければ null。 */
    private static String css(HtmlNode el, String name, Map<HtmlNode, Map<String, String>> declared) {
        String style = el.getAttribute("style");
        if (style != null) {
            String found = null;
            for (String decl : style.split(";")) {
                int colon = decl.indexOf(':');
                if (colon > 0 && decl.substring(0, colon).trim().equalsIgnoreCase(name)) found = decl.substring(colon + 1).replace("!important", "");
            }
            if (found != null) return found;
        }
        Map<String, String> rules = declared.get(el);
        return rules == null ? null : rules.get(name);
    }

    /** 形に入れない子（{@code display: none}・{@code visibility: hidden | collapse}）か。 */
    private static boolean hidden(HtmlNode el, Map<HtmlNode, Map<String, String>> declared) {
        String v = prop(el, "visibility", declared);
        return "none".equals(prop(el, "display", declared)) || "hidden".equals(v) || "collapse".equals(v);
    }

    /** 要素の宣言の値（{@code style} 属性 &gt; 規則 &gt; 提示属性。小文字にして前後の空白を除く）。無ければ null。 */
    static String prop(HtmlNode el, String name, Map<HtmlNode, Map<String, String>> declared) {
        String style = el.getAttribute("style");
        if (style != null) {
            for (String decl : style.split(";")) {
                int colon = decl.indexOf(':');
                if (colon > 0 && decl.substring(0, colon).trim().equalsIgnoreCase(name)) {
                    return lower(decl.substring(colon + 1).replace("!important", ""));
                }
            }
        }
        Map<String, String> rules = declared.get(el);
        String v = rules != null ? rules.get(name) : null;
        return lower(v != null ? v : el.getAttribute(name));
    }

    private static String lower(String s) {
        if (s == null) return null;
        String t = s.trim().toLowerCase(Locale.ROOT);
        return t.isEmpty() ? null : t;
    }
}
