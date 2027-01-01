package io.github.bulixengine.whole_page.box_layout;

import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l1_base.text.*;
import io.github.bulixengine.core.l1_base.text.text_types.*;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.Viewport;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.LayoutMetrics;

/**
 * 軸 3「幾何は float、丸めは描画の 1 箇所だけ」（BX-007）の検証。
 *
 * <ul>
 *   <li>レイアウトの段では端数を落とさない（以前は length() と各エンジンが int に切り捨てていた）</li>
 *   <li>描画要素にするときは辺を丸めるので、端数の幅が並んでも隙間も重なりも出ない</li>
 * </ul>
 */
public class SubpixelGeometryTest {

    private static final int VIEWPORT_W = 320;
    private static final int VIEWPORT_H = 200;

    private static final String THIRDS = """
            <style>
              body { margin: 0; }
              #row { display: flex; width: 100px; height: 10px; }
              #row div { flex: 1; background: #ff0000; }
            </style>
            <div id="row"><div id="a"></div><div id="b"></div><div id="c"></div></div>
            """;

    @Test
    public void testLayoutKeepsFractionalWidths() {
        TestBoxes.Box root = layout(THIRDS);
        float third = 100f / 3f, unit = 1f / 64f; // 位置と寸法は LayoutUnit（1/64 px）の格子に丸める（Chrome の LayoutNG と同じ）
        assertEquals(third, findById(root, "a").w(), unit);
        assertEquals(third, findById(root, "b").w(), unit);
        assertEquals(third, findById(root, "c").w(), unit);
        assertEquals(2 * third, findById(root, "c").x() - findById(root, "row").x(), 2 * unit);
    }

    @Test
    public void testPercentLengthsAreNotTruncated() {
        TestBoxes.Box root = layout("""
                <style>body { margin: 0; }</style>
                <div id="outer" style="width: 101px;"><div id="half" style="width: 50%; height: 1px;"></div></div>
                """);
        // 以前は 50 に切り捨てていた
        assertEquals(50.5f, findById(root, "half").w(), 0.001f);
    }

    @Test
    public void testRoundedElementsTileWithoutGaps() {
        Document doc = DocumentLoader.parseDocument(THIRDS, "", VIEWPORT_W, VIEWPORT_H);
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, VIEWPORT_W, VIEWPORT_H, Map.of(),
                new ScrollState(), FontResolver.FALLBACK, null).scene());
        List<TestItem> elements = TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, VIEWPORT_W, VIEWPORT_H, java.util.Map.of(), new ScrollState(), FontResolver.FALLBACK, new io.github.bulixengine.core.l2_document.dom.InteractionState()));

        TestItem a = TestItems.absolute(elements, findElement(elements, "a_bg"));
        TestItem b = TestItems.absolute(elements, findElement(elements, "b_bg"));
        TestItem c = TestItems.absolute(elements, findElement(elements, "c_bg"));
        // 幅をそれぞれ丸めると 33 + 33 + 33 で 1px 足りなくなる。辺を丸めれば隣と接し、合計は親の幅に一致する
        assertEquals(a.x() + a.width(), b.x(), "a と b の間に隙間か重なりがある");
        assertEquals(b.x() + b.width(), c.x(), "b と c の間に隙間か重なりがある");
        assertEquals(100, c.x() + c.width() - a.x(), "並べた幅の合計が親の幅と一致しない");
    }

    private static TestBoxes.Box layout(String html) {
        Document doc = DocumentLoader.parseDocument(html, "", VIEWPORT_W, VIEWPORT_H);
        return TestBoxes.root(FrameRender.document(doc, VIEWPORT_W, VIEWPORT_H, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene());
    }

    private static TestBoxes.Box findById(TestBoxes.Box box, String id) {
        if (box.node != null && id.equals(box.node.getId())) return box;
        for (TestBoxes.Box child : box.paintChildren()) {
            TestBoxes.Box hit = findById(child, id);
            if (hit != null) return hit;
        }
        if (box.paintParent() == null) throw new AssertionError(id + " が見つからない");
        return null;
    }

    private static TestItem findElement(List<TestItem> elements, String id) {
        for (TestItem el : elements) {
            if (id.equals(el.id())) return el;
        }
        assertNotNull(null, id + " の描画要素が無い");
        return null;
    }
}