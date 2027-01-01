package io.github.bulixengine.core.l5_host.user_input.popup_controls;

import io.github.bulixengine.core.l5_host.user_input.popup_controls.ElementInspector;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** F12 の要素インスペクタ：ポインタの下の要素の箱モデルと算出スタイルを検査し、重ねて描く。 */
public class ElementInspectorTest {

    private static final String PAGE = "<html><body style='margin:0;background:#fff'>"
            + "<div id='box' class='card big' style='position:absolute;left:50px;top:40px;width:100px;height:60px;"
            + "margin:10px;padding:8px;border:4px solid #000;background:#ffffff;color:#112233'>hi</div></body></html>";

    private static int[] frame(StandaloneHost view) {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(300, 220, 1f)) {
            view.frame(1000, backend, true);
            return backend.pixmap().pixels().clone();
        }
    }

    @Test
    public void f12TogglesAndInspectsTheElementUnderThePointer() {
        StandaloneHost view = new StandaloneHost(PAGE, 300, 220);
        try {
            assertFalse(view.router().inspectorEnabled());
            assertNull(view.router().inspected(), "閉じていれば何も見ない");
            view.keyDown(KeyCodes.F12, 0);
            assertTrue(view.router().inspectorEnabled());
            view.mouseMove(100, 80);
            ElementInspector.Info info = view.router().inspected();
            assertNotNull(info);
            assertEquals("div#box.card.big", info.selector());
            assertArrayEquals(new float[]{10, 10, 10, 10}, info.margin());
            assertArrayEquals(new float[]{4, 4, 4, 4}, info.border());
            assertArrayEquals(new float[]{8, 8, 8, 8}, info.padding());
            assertEquals(124f, info.w(), 0.5f, "content 100 + padding 16 + border 8");
            assertEquals("#112233", info.style().get("color"));
            assertEquals("hi", info.text());
            view.keyDown(KeyCodes.F12, 0);
            assertFalse(view.router().inspectorEnabled());
            assertNull(view.router().inspected());
        } finally {
            view.close();
        }
    }

    @Test
    public void overlayColoursTheBoxModelRegions() {
        StandaloneHost plain = new StandaloneHost(PAGE, 300, 220);
        StandaloneHost view = new StandaloneHost(PAGE, 300, 220);
        try {
            int[] before = frame(plain);
            view.router().setInspectorEnabled(true);
            view.mouseMove(100, 80);
            int[] after = frame(view);
            ElementInspector.Info info = view.router().inspected();
            int cx = Math.round(info.x() + info.w() / 2), cy = Math.round(info.y() + info.h() / 2);
            assertNotEquals(before[cy * 300 + cx], after[cy * 300 + cx], "content 領域が色づく");
            int mx = Math.round(info.x()) - 5, my = Math.round(info.y() + info.h() / 2);
            assertNotEquals(before[my * 300 + mx], after[my * 300 + mx], "margin 領域が色づく");
            int ox = 290, oy = 215;
            assertEquals(before[oy * 300 + ox], after[oy * 300 + ox], "要素の外は変わらない");
        } finally {
            plain.close();
            view.close();
        }
    }

    @Test
    public void nothingUnderThePointerOrADisplayNoneNodeInspectsToNull() {
        StandaloneHost view = new StandaloneHost("<html><body><p id='h' style='display:none'>x</p></body></html>", 300, 220);
        try {
            assertNull(ElementInspector.inspect(view.ui(), null));
            assertNull(ElementInspector.inspect(view.ui(), view.ui().findNode("h")));
            assertTrue(ElementInspector.overlay(null, 300, 220).isEmpty());
        } finally {
            view.close();
        }
    }
}
