package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.paint.scene.SceneHit;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Minecraft なし（フック未上書き）の {@link EngineView} だけで、文書・状態・無効化が動くことの確認。 */
class UiViewTest {

    private static final String HTML = "<html><head><style>"
            + "#a{position:absolute;left:10px;top:10px;width:100px;height:50px;background:#f00}"
            + "#a:hover{background:#00f}"
            + "#box{position:absolute;left:0;top:100px;width:200px;height:60px;overflow:auto}"
            + "#tall{height:400px}"
            + "</style></head><body><div id=\"a\"></div><div id=\"box\"><div id=\"tall\"></div></div></body></html>";

    private static EngineView load() {
        EngineView view = new EngineView("t");
        view.loadLocalHtml(HTML, 320, 240);
        return view;
    }

    private static int[] colors(EngineView view) {
        return TestItems.of(view).stream().mapToInt(i -> i.bgColor() ^ i.color()).toArray();
    }

    @Test
    void loadsDocumentAndBuildsDisplayList() {
        try (EngineView view = load()) {
            assertNotNull(view.document());
            assertNotNull(view.scene());
            assertEquals(320, view.rootW());
            assertEquals(240, view.rootH());
            assertFalse(TestItems.of(view).isEmpty());
            assertNotNull(view.locate("a"));
            assertTrue(view.hasFrame());
            assertNotNull(view.findNode("a"));
        }
    }

    @Test
    void hoverRestylesThroughTheInvalidationQueue() {
        try (EngineView view = load()) {
            int[] beforeColors = colors(view);
            view.edits().hover("a");
            assertEquals(EngineView.InvalidationLevel.RESTYLE, view.invalidationLevel());
            view.flushInvalidation();
            assertEquals(EngineView.InvalidationLevel.NONE, view.invalidationLevel());
            assertFalse(java.util.Arrays.equals(beforeColors, colors(view)), "hover must change a painted color");
            assertEquals("a", view.interactionState().hoveredNode().getId());
        }
    }

    @Test
    void hitTestFindsTheElementUnderThePoint() {
        try (EngineView view = load()) {
            SceneHit hit = view.hitTest(20, 20);
            assertNotNull(hit);
            assertEquals("a", hit.baseId());
        }
    }

    @Test
    void wheelScrollsAScrollContainerAndRepositions() {
        try (EngineView view = load()) {
            HtmlNode box = view.findNode("box");
            assertEquals(0f, view.scrollState().getScrollY(box));
            assertTrue(new UiInput(view).scrolling().wheel(10, 110, 0, -1));
            assertTrue(view.scrollState().getScrollY(box) > 0f);
            assertEquals(EngineView.InvalidationLevel.REPOSITION, view.invalidationLevel());
            view.flushInvalidation();
            assertEquals(EngineView.InvalidationLevel.NONE, view.invalidationLevel());
        }
    }

    @Test
    void domChangesRequestRelayoutAndHooksAreCalled() {
        List<String> calls = new ArrayList<>();
        try (EngineView view = new EngineView("hooks", new ViewHost() { // ホストはビューを継がずにフックを渡す（M4-4a）
            @Override
            public void invalidated() {
                calls.add("invalidated");
            }

            @Override
            public void beforeFrame() {
                calls.add("beforeFrame");
            }

            @Override
            public void tickLocalVariables(HtmlNode root) {
                calls.add("tickLocalVariables");
            }

            @Override
            public void documentAttached(Document document) {
                calls.add("documentAttached");
            }

            @Override
            public void closed() {
                calls.add("closed");
            }
        })) {
            view.loadLocalHtml(HTML, 320, 240);
            assertEquals(List.of("closed", "documentAttached", "tickLocalVariables"), calls.stream()
                    .filter(c -> !c.equals("invalidated")).toList(), "前の文書を捨て、結んでから組む");
            calls.clear();

            view.edits().style("a", "width", "150px");
            assertTrue(calls.contains("invalidated"));
            view.flushInvalidation();
            assertEquals(150f, view.locate("a").w(), 0.5f);

            TestItems.of(view);
            assertTrue(calls.contains("beforeFrame"));
        }
    }

    @Test
    void closeDropsDocumentAndState() {
        EngineView view = load();
        view.inputState().localInputCache.put("x", "1");
        view.close();
        assertNull(view.document());
        assertNull(view.scene());
        assertTrue(TestItems.of(view).isEmpty());
        assertFalse(view.hasFrame(), "閉じたビューには描くフレームが無い");
        assertTrue(view.inputState().localInputCache.isEmpty());
    }
}
