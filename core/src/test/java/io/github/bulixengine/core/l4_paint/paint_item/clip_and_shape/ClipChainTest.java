package io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape;

import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipChainPart;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipRect;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 描画項目へクリップの連鎖（祖先の切り抜きと、その持ち主）が載ること。 */
public class ClipChainTest {

    private static List<TestItem> render(String html) {
        Document doc = DocumentLoader.parseDocument(html, "", 500, 400);
        ScrollState ss = new ScrollState();
        return TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, 500, 400, java.util.Map.of(), ss, FontResolver.FALLBACK, new io.github.bulixengine.core.l2_document.dom.InteractionState()));
    }

    /** 部品の持ち主の節の {@code id}（持ち主は節の錨の鍵で持つ。{@code id} は箱の項目から引く）。 */
    private static String ownerOf(List<TestItem> items, ClipChainPart p) {
        return items.stream().filter(i -> i.key() == p.owner()).map(TestItem::id).findFirst().orElse(null);
    }

    @Test
    void theChainKeepsEveryAncestorClipWithItsOwner() {
        List<TestItem> items = render("<div id=\"outer\" style=\"overflow:hidden;width:200px;height:100px\">"
                + "<div id=\"inner\" style=\"overflow:hidden;width:100px;height:50px\">"
                + "<div id=\"leaf\" style=\"width:300px;height:30px;background:red\"></div></div></div>");
        TestItem leaf = items.stream().filter(i -> i.id().equals("leaf_bg")).findFirst().orElseThrow();
        ClipRect clip = leaf.clipRect();
        assertNotNull(clip);
        assertEquals(2, clip.chain().size());
        assertEquals("outer", ownerOf(items, clip.chain().get(0)));
        assertEquals("inner", ownerOf(items, clip.chain().get(1)));
        // 合成した矩形は内側（100x50）
        assertEquals(100f, clip.maxX() - clip.minX(), 0.5f);
        assertEquals(50f, clip.maxY() - clip.minY(), 0.5f);
        // 連鎖の矩形は、それぞれの箱の大きさ
        assertEquals(200f, clip.chain().get(0).rect()[2] - clip.chain().get(0).rect()[0], 0.5f);
        assertEquals(100f, clip.chain().get(1).rect()[2] - clip.chain().get(1).rect()[0], 0.5f);
    }

    @Test
    void anAbsoluteChildUsesTheChainOfItsContainingBlockNotTheTreeParent() {
        // overflow:hidden の箱（位置指定なし）の中の absolute は、包含ブロック（relative の祖先）の連鎖を使う
        List<TestItem> items = render("<div id=\"cb\" style=\"position:relative;width:300px;height:200px\">"
                + "<div id=\"clipper\" style=\"overflow:hidden;width:50px;height:50px\">"
                + "<div id=\"abs\" style=\"position:absolute;left:10px;top:10px;width:100px;height:100px;background:blue\"></div></div></div>");
        TestItem abs = items.stream().filter(i -> i.id().equals("abs_bg")).findFirst().orElseThrow();
        ClipRect clip = abs.clipRect();
        for (ClipChainPart p : clip == null ? List.<ClipChainPart>of() : clip.chain()) {
            assertTrue(!"clipper".equals(ownerOf(items, p)), "木の親（clipper）の overflow は掛からない");
        }
    }
}
