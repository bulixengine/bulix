package io.github.bulixengine.core.l2_document.box_tree.generated_content;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_types.ViewImages;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 生成内容の画像と、読めない画像（BX-345 ⑪）。{@code content} の {@code url()} は {@code ::before}・{@code ::after}・{@code ::marker} の中の
 * 匿名の置換要素（画像の固有の大きさ）で、以前は捨てていた（WPT CSS2/generated-content の content-004・before-after-display-types-001・
 * -floated-001・-positioned-001、css-pseudo/marker-content-012）。読めない画像は描かず（before-after-images-001）、読めない
 * {@code list-style-image} は {@code list-style-type} の記号にする（CSS2/lists の list-style-image-004・-007。CSS Lists 3 §3.2）。
 * マーカーは項目の {@code text-indent} を継がない（css-pseudo/marker-content-023）。
 */
class GeneratedContentImageTest {
    /** 手元にある画像は {@code ok.png}（32 x 16）だけ。それ以外は読めない画像。 */
    private static final ViewImages IMAGES = ViewImages.of(src -> src.endsWith("ok.png") ? new int[]{32, 16} : null, src -> null, src -> null);

    private static SpikeView view(String css, String body) {
        SpikeView v = new SpikeView("<html><head><style>body{margin:0}" + css + "</style></head><body>" + body + "</body></html>", 600, 400);
        v.compiler.images(IMAGES);
        v.frame();
        return v;
    }

    private static BoxNode find(BoxNode b, HtmlNode n) {
        if (b.node == n && b.pseudo == BoxNode.Pseudo.NONE) return b;
        for (int i = 0; i < b.children.size(); i++) {
            BoxNode r = find(b.children.get(i), n);
            if (r != null) return r;
        }
        return null;
    }

    private static BoxNode box(SpikeView v, String id) {
        BoxNode b = find(v.boxRoot(), v.byId(id));
        assertNotNull(b, id);
        return b;
    }

    @Test
    void contentUrlIsAnImageBoxBetweenTheTextsWithTheNaturalSize() {
        SpikeView v = view("#a::before{content:'x' url(ok.png) \"y\"} #b::after{content:url('ok.png')}", "<p id=a>t</p><p id=b>t</p>");
        BoxNode before = box(v, "a").pseudoChild(BoxNode.Pseudo.BEFORE);
        assertNotNull(before);
        assertEquals(3, before.children.size());
        assertEquals("x", before.children.get(0).text);
        BoxNode img = before.children.get(1);
        assertEquals(BoxKind.INLINE_BLOCK, img.kind);
        assertNotNull(img.replaced());
        assertEquals(32f, img.replaced().width());
        assertEquals(16f, img.replaced().height());
        assertEquals("ok.png", img.node.getAttribute("src"));
        assertTrue(img.virtualNode(), "DOM に無い使い捨ての節");
        assertEquals("y", before.children.get(2).text);
        BoxNode after = box(v, "b").pseudoChild(BoxNode.Pseudo.AFTER);
        assertEquals(1, after.children.size());
        assertNotNull(after.children.get(0).replaced());
    }

    @Test
    void unchangedImageContentKeepsThePreviousBoxes() {
        SpikeView v = view("#a::before{content:'x' url(ok.png)}", "<p id=a>t</p><p id=b>u</p>");
        BoxNode before = box(v, "a").pseudoChild(BoxNode.Pseudo.BEFORE);
        v.byId("b").setAttribute("class", "c"); // 別の要素の変化
        v.frame();
        assertSame(before, box(v, "a").pseudoChild(BoxNode.Pseudo.BEFORE));
    }

    @Test
    void brokenContentImageIsNotDrawn() {
        SpikeView v = view("#a::before{content:url(missing.png)} #b::before{content:'x' url(missing.png) 'y'}", "<p id=a>t</p><p id=b>t</p>");
        BoxNode a = box(v, "a").pseudoChild(BoxNode.Pseudo.BEFORE);
        assertEquals(1, a.children.size());
        assertEquals("", a.children.get(0).text);
        BoxNode b = box(v, "b").pseudoChild(BoxNode.Pseudo.BEFORE);
        assertEquals(1, b.children.size(), "描く画像が無ければ文字をつないだ節 1 つ");
        assertEquals("xy", b.children.get(0).text);
        assertNull(b.children.get(0).replaced());
    }

    @Test
    void brokenListStyleImageFallsBackToTheListStyleType() {
        SpikeView v = view(".no{list-style-image:url(missing.png)} .ok{list-style-image:url(ok.png)}",
                "<ol><li id=a>a<li id=b class=no>b<li id=c class=ok>c</ol>");
        assertEquals("2. ", box(v, "b").marker().children.get(0).text);
        BoxNode ok = box(v, "c").marker();
        assertNotNull(ok.children.get(0).replaced());
    }

    @Test
    void markerContentImageIsDrawn() {
        SpikeView v = view("#a::marker{content:url(ok.png) ' '} #b::marker{content:url(missing.png)}", "<ul><li id=a>a<li id=b>b</ul>");
        BoxNode m = box(v, "a").marker();
        assertNotNull(m);
        assertNotNull(m.children.get(0).replaced());
        assertEquals(" ", m.children.get(1).text);
        assertNull(box(v, "b").marker(), "読めない画像だけの content は描く物が無い");
    }

    @Test
    void markerDoesNotInheritTheItemsTextIndent() {
        SpikeView v = view("li{text-indent:100px} #b::marker{content:'4. ';text-indent:100px}", "<ol><li id=a>a<li id=b>b</ol>");
        for (String id : new String[]{"a", "b"}) {
            String indent = box(v, id).marker().style.cssProperty("text-indent");
            assertFalse(indent != null && indent.contains("100"), id + ": " + indent);
        }
    }
}
