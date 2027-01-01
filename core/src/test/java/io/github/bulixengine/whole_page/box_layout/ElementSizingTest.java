package io.github.bulixengine.whole_page.box_layout;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** BX-130: ネイティブ部品・埋め込みの固有寸法（{@code ElementSizing}）を、実際のレイアウト経由で固定する。 */
class ElementSizingTest {

    private static TestBoxes.Box layout(String html) {
        Document doc = DocumentLoader.parseDocument(
                "<html><head><style>body { margin: 0; } * { padding: 0; border: 0; }</style></head><body>" + html + "</body></html>",
                "", 400, 300);
        return TestBoxes.root(FrameRender.document(doc, 400, 300, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene());
    }

    private static TestBoxes.Box find(TestBoxes.Box box, String id) {
        if (box.node != null && id.equals(box.node.getAttribute("id"))) return box;
        for (TestBoxes.Box c : TestBoxes.elements(box)) {
            TestBoxes.Box hit = find(c, id);
            if (hit != null) return hit;
        }
        return null;
    }

    private static TestBoxes.Box box(String html, String id) {
        TestBoxes.Box b = find(layout(html), id);
        assertNotNull(b, id);
        return b;
    }

    @Test
    void progressSizeComesFromUserAgentStyle() {
        TestBoxes.Box p = box("<progress id=p></progress>", "p");
        assertEquals(16f, p.h(), 0.01f, "UA スタイルの高さ（寸法の既定 12 + 装飾より優先）");
        assertEquals(160f, p.w(), 0.01f, "UA スタイルの幅");
    }

    @Test
    void inputWidthFollowsSizeAttributeAndCheckable() {
        assertEquals(90f, box("<input id=i>", "i").w(), 0.01f);
        assertEquals(8f * 20, box("<input id=i size=20>", "i").w(), 0.01f);
        assertEquals(90f, box("<input id=i size=oops>", "i").w(), 0.01f, "数値でない size は既定のまま");
        float check = box("<input id=i type=checkbox>", "i").w();
        assertTrue(check > 0 && check < 40, "チェック類は小さな固定寸法: " + check);
        assertEquals(check, box("<input id=i type=radio>", "i").w(), 0.01f);
    }

    @Test
    void inputAndSelectHeightsDifferFromCheckable() {
        float text = box("<input id=i>", "i").h();
        float select = box("<select id=s><option>a</option></select>", "s").h();
        float check = box("<input id=i type=checkbox>", "i").h();
        assertTrue(text > 0 && select > 0 && check > 0);
        assertTrue(check <= text, "チェック類の高さは文字入力以下");
    }

    @Test
    void selectWidthIsLongestOption() {
        float shortW = box("<select id=s><option>a</option></select>", "s").w();
        float longW = box("<select id=s><option>a</option><optgroup><option>a much longer label</option></optgroup></select>", "s").w();
        assertTrue(longW > shortW, shortW + " < " + longW);
    }

    @Test
    void canvasUsesAttributesAndDefaults() {
        TestBoxes.Box def = box("<canvas id=c></canvas>", "c");
        assertEquals(300f, def.w(), 0.01f);
        assertEquals(150f, def.h(), 0.01f);
        TestBoxes.Box sized = box("<canvas id=c width=120 height=40></canvas>", "c");
        assertEquals(120f, sized.w(), 0.01f);
        assertEquals(40f, sized.h(), 0.01f);
        TestBoxes.Box bad = box("<canvas id=c width=99999 height=x></canvas>", "c");
        assertEquals(300f, bad.w(), 0.01f, "範囲外・不正は既定値");
        assertEquals(150f, bad.h(), 0.01f);
    }

    @Test
    void inlineSvgUsesWidthHeightOrDefaults() {
        TestBoxes.Box s = box("<svg id=s width=80 height=60></svg>", "s");
        assertEquals(80f, s.w(), 0.01f);
        assertEquals(60f, s.h(), 0.01f);
        TestBoxes.Box d = box("<svg id=s></svg>", "s");
        assertEquals(300f, d.w(), 0.01f);
        assertEquals(150f, d.h(), 0.01f);
    }
}
