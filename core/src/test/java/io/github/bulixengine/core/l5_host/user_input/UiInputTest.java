package io.github.bulixengine.core.l5_host.user_input;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.Keys;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.InvalidationLevel;
import io.github.bulixengine.core.l5_host.live_view.ViewHost;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Minecraft なしの {@link EngineView} + {@link UiInput} だけで、ポインタ・クリック・スクロール・キーが動くことの確認。 */
class UiInputTest {

    private static final String HTML = "<html><head><style>"
            + "#a{position:absolute;left:10px;top:10px;width:100px;height:50px;background:#f00}"
            + "#a:hover{background:#00f}"
            + "#cb{position:absolute;left:150px;top:10px;width:20px;height:20px}"
            + "#box{position:absolute;left:0;top:100px;width:200px;height:60px;overflow:auto}"
            + "#tall{height:400px}"
            + "</style></head><body>"
            + "<div id=\"a\" onclick=\"go\"></div><input id=\"cb\" type=\"checkbox\">"
            + "<div id=\"box\"><div id=\"tall\"></div></div></body></html>";

    private static EngineView view() {
        EngineView v = new EngineView("in");
        v.loadLocalHtml(HTML, 320, 240);
        return v;
    }

    private static boolean checked(EngineView v, HtmlNode n) {
        return v.interactionState().stateOf(n).checked();
    }

    @Test
    void hoverSetsInteractionStateAndRestyles() {
        try (EngineView v = view()) {
            UiInput in = new UiInput(v);
            assertTrue(in.hover(20, 20));
            assertEquals("a", v.interactionState().hoveredNode().getId());
            assertEquals(InvalidationLevel.RESTYLE, v.invalidationLevel());
            assertFalse(in.hover(300, 230));
            assertEquals(null, v.interactionState().hoveredNode());
        }
    }

    @Test
    void clickRunsTheInlineActionThroughTheHook() {
        List<String> actions = new ArrayList<>();
        try (EngineView v = new EngineView("in", new ViewHost() {
            @Override
            public void runInlineAction(HtmlNode node, Event event, String action) {
                actions.add(node.getId() + ":" + event.getType() + ":" + action);
            }
        })) {
            v.loadLocalHtml(HTML, 320, 240);
            UiInput in = new UiInput(v);
            in.press(20, 20, 0, UiInput.Host.NONE);
            assertEquals("a", v.activePressedId());
            in.release(20, 20, 0, true, UiInput.ClickSink.NONE);
            assertEquals("", v.activePressedId());
            assertTrue(actions.contains("a:click:go"), actions.toString());
        }
    }

    @Test
    void clickingACheckboxTogglesIt() {
        try (EngineView v = view()) {
            UiInput in = new UiInput(v);
            HtmlNode cb = v.findNode("cb");
            assertFalse(checked(v, cb));
            in.press(160, 20, 0, UiInput.Host.NONE);
            in.release(160, 20, 0, true, UiInput.ClickSink.NONE);
            assertTrue(checked(v, cb));
        }
    }

    @Test
    void wheelScrollsThroughTheInput() {
        try (EngineView v = view()) {
            UiInput in = new UiInput(v);
            HtmlNode box = v.findNode("box");
            in.scrolling().wheel(10, 110, 0, -1);
            assertTrue(v.scrollState().getScrollY(box) > 0f);
        }
    }

    @Test
    void mouseEventsReachTheDocumentListeners() {
        try (EngineView v = view()) {
            UiInput in = new UiInput(v);
            List<String> seen = new ArrayList<>();
            HtmlNode a = v.findNode("a");
            for (String type : new String[]{"mousedown", "mouseup", "click", "pointermove"}) {
                a.addEventListener(type, e -> seen.add(type));
            }
            in.hover(20, 20);
            in.press(20, 20, 0, UiInput.Host.NONE);
            in.release(20, 20, 0, true, UiInput.ClickSink.NONE);
            assertTrue(seen.containsAll(List.of("mousedown", "mouseup", "click")), seen.toString());
        }
    }

    @Test
    void rangeRatioAndKeyNames() {
        assertEquals(0f, ControlInput.rangeRatio(8, 129), 1e-6);
        assertEquals(1f, ControlInput.rangeRatio(121, 129), 1e-6);
        assertEquals(0.5f, ControlInput.rangeRatio(64.5, 129), 1e-6);
        assertEquals("Enter", Keys.domKey(GLFW.GLFW_KEY_ENTER, code -> null));
        assertEquals("ArrowLeft", Keys.domCode(GLFW.GLFW_KEY_LEFT));
        assertEquals("deleteWordBackward",
                UiInput.editingInputType(GLFW.GLFW_KEY_BACKSPACE, GLFW.GLFW_MOD_CONTROL, false));
    }

    @Test
    void closeClearsInputState() {
        EngineView v = view();
        UiInput in = new UiInput(v);
        in.press(20, 20, 0, UiInput.Host.NONE);
        assertNotNull(v.inputState().pressedHit);
        v.close();
        assertNull(v.inputState().pressedHit);
    }
}
