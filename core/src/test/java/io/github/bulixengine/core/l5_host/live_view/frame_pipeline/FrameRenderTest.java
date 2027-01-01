package io.github.bulixengine.core.l5_host.live_view.frame_pipeline;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssProperty;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 1 回だけのフレーム（{@link FrameRender}。BX-188 で旧 {@code RenderPipeline.layoutDocument} / {@code renderDocument} /
 * {@code layoutSubtree} を置き換えた）: ビューと同じ組み立て（{@code V3Frame}）で、ビューが描く結果と同じになること。
 */
class FrameRenderTest {
    private static final String HTML = "<style>body{margin:0} .card{width:120px;padding:4px;background:#123;color:#fff}"
            + " .card:hover{background:#456}</style><div class=card id=c>hello <b id=b>world</b></div><p id=p>tail</p>";

    @Test
    void documentFrameMatchesTheView() {
        Document doc = DocumentLoader.parseDocument(HTML, "", 320, 200);
        FrameRender.Frame f = FrameRender.document(doc, 320, 200, FontResolver.FALLBACK);
        try (StandaloneHost view = new StandaloneHost(HTML, 320, 200, FontResolver.FALLBACK)) {
            for (String id : new String[]{"c", "b", "p"}) {
                TestBoxes.Box a = TestBoxes.find(TestBoxes.root(f), id), v = TestBoxes.find(TestBoxes.root(view.ui()), id);
                assertNotNull(a, id);
                assertEquals(v.x(), a.x(), 0f, id + " x");
                assertEquals(v.y(), a.y(), 0f, id + " y");
                assertEquals(v.w(), a.w(), 0f, id + " w");
                assertEquals(v.h(), a.h(), 0f, id + " h");
            }
            assertEquals(TestItems.of(view.ui()), TestItems.of(f), "表示リストもビューの最初のフレームと同じ");
        }
    }

    @Test
    void documentFrameReadsTheGivenStateAndBindsItsComputedStyles() {
        Document doc = DocumentLoader.parseDocument(HTML, "", 320, 200);
        InteractionState state = new InteractionState();
        state.setHoveredNode(doc.root.getElementById("c"));
        FrameRender.Frame f = FrameRender.document(doc, 320, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, state);
        assertEquals("#445566", TestBoxes.find(TestBoxes.root(f), "c").style().get(CssProperty.BACKGROUND_COLOR), ":hover は渡した状態から読む");
        assertEquals("#445566", state.computedStyleOf(doc.root.getElementById("c")).get(CssProperty.BACKGROUND_COLOR),
                "算出スタイルの読み口はこのフレームの箱の木に結ばれる");
    }

    @Test
    void subtreeLaysOutOneElementAsTheRoot() {
        Document doc = DocumentLoader.parseDocument(HTML, "", 320, 200);
        HtmlNode card = doc.root.getElementById("c");
        FrameRender.Frame f = FrameRender.subtree(card, doc.sheet, 1000, 1000, null, FontResolver.FALLBACK);
        TestBoxes.Box root = TestBoxes.root(f);
        assertEquals(card, root.node, "根は渡した要素");
        assertEquals(128f, root.w(), 0.01f, "幅は要素の指定（120px + padding 4px × 2）");
        assertTrue(root.h() > 0);
        List<TestItem> items = TestItems.of(f);
        assertTrue(items.stream().anyMatch(i -> i.type() == ElementType.TEXT && "world".equals(i.text())), "子孫の文字も描く");
        assertTrue(items.stream().anyMatch(i -> (i.bgColor() & 0xFFFFFF) == 0x112233), "要素の背景を描く");
        // 幅が auto の要素は使える幅いっぱい（旧 layoutSubtree と同じ。文書の根と違い、指定のある幅はビューポートに固定しない）
        FrameRender.Frame p = FrameRender.subtree(doc.root.getElementById("p"), doc.sheet, 1000, 1000, null, FontResolver.FALLBACK);
        assertEquals(1000f, TestBoxes.root(p).w(), 0.01f);
    }
}
