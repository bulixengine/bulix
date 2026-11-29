package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.common.Document;
import com.nishiyu.enderframelib.common.TestItem;
import com.nishiyu.enderframelib.common.TestItems;
import com.nishiyu.enderframelib.core.layout.model.ScrollState;
import com.nishiyu.enderframelib.core.paint.model.ClipChainPart;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 描画項目へクリップの連鎖（祖先の切り抜きと、その持ち主）が載ること。 */
public class ClipChainTest {

    private static List<TestItem> render(String html) {
        var compiler = new com.nishiyu.enderframelib.common.UiDocumentCompiler();
        Document doc = compiler.parseDocument(html, "", 500, 400);
        ScrollState ss = new ScrollState();
        return TestItems.of(com.nishiyu.enderframelib.common.FrameRender.document(doc, 500, 400, java.util.Map.of(), ss, FontResolver.FALLBACK, new com.nishiyu.enderframelib.core.dom.InteractionState()));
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
        assertEquals("outer", clip.chain().get(0).ownerId());
        assertEquals("inner", clip.chain().get(1).ownerId());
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
            assertTrue(!"clipper".equals(p.ownerId()), "木の親（clipper）の overflow は掛からない");
        }
    }
}
