package io.github.bulixengine.core.l5_host.accessibility;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/** {@code <svg>} の中の読むもの（BX-222A。SVG Accessibility API Mappings）: {@code <title>}・{@code <desc>}・{@code <text>}・役割や名前を付けた図形。 */
final class SvgText {
    private SvgText() {}

    /** 描かないので読まない、SVG の要素。 */
    private static final Set<String> UNSEEN = Set.of("title", "desc", "defs", "metadata", "style", "script", "symbol", "clippath", "mask", "pattern",
            "lineargradient", "radialgradient", "filter", "marker");

    /** 題（{@code <title>}）か名前を付ければ、それだけで 1 つの絵になる図形と、そのまとまり。 */
    private static final Set<String> GRAPHICS = Set.of("circle", "ellipse", "g", "image", "line", "path", "polygon", "polyline", "rect", "use");

    /** 図形か、そのまとまりか。 */
    static boolean graphic(HtmlNode n) {
        return GRAPHICS.contains(n.tag);
    }

    /** 描かない要素か。 */
    static boolean unseen(HtmlNode n) {
        return UNSEEN.contains(n.tag.toLowerCase(java.util.Locale.ROOT));
    }

    /** 中に読むもの（文字・役割か名前を付けた図形・リンク）があるか。無ければ、全体で 1 枚の絵。 */
    static boolean speaks(HtmlNode svg) {
        for (HtmlNode c : svg.children()) {
            if (c.nodeType != NodeType.ELEMENT || unseen(c)) continue;
            if (c.hasAttribute("role") || c.hasAttribute("aria-label") || "a".equals(c.tag) || graphic(c) && child(c, "title") != null) return true;
            if ("text".equals(c.tag) && !c.getTextContent().isBlank() || speaks(c)) return true;
        }
        return false;
    }

    /** {@code <title>}・{@code <desc>} の文字（直の子の最初のもの。無ければ null）。 */
    @Nullable
    static String child(HtmlNode svg, String tag) {
        for (HtmlNode c : svg.children()) if (tag.equals(c.tag)) return c.getTextContent();
        return null;
    }
}
