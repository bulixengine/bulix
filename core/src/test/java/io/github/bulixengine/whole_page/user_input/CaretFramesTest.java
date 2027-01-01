package io.github.bulixengine.whole_page.user_input;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import org.junit.jupiter.api.Test;

/** キャレットの点滅とフォーカスの移りが、ほかに変わる物が無くてもフレームを頼むこと（BX-213J）。 */
class CaretFramesTest {
    private final Clock.Manual clock = new Clock.Manual(10_000_000_000L);
    private final SoftwareRenderBackend canvas = new SoftwareRenderBackend(200, 100);
    private static final String PAGE = "<html><body style='margin:0'><input style='outline:none;width:100px;height:24px'></body></html>";
    private double now = 10_000;

    private int caretAfter(StandaloneHost v, long ms) {
        now += ms;
        clock.advanceMillis(ms);
        v.frame(now, canvas, false);
        return v.committedFrame().overlays().count();
    }

    @Test
    void theCaretBlinksAndLeavesWithTheFocus() {
        try (StandaloneHost v = new StandaloneHost(PAGE, 200, 100, FontResolver.FALLBACK)) {
            v.clock(clock);
            caretAfter(v, 16);
            v.mouseMove(20, 12);
            v.mouseButton(true, 0);
            v.mouseButton(false, 0);
            assertEquals(1, caretAfter(v, 16));
            v.mouseMove(150, 80);
            caretAfter(v, 16);
            assertFalse(v.needsFrame(), "点滅の間は眠る");
            assertEquals(0, caretAfter(v, 540), "点滅で消える");
            assertEquals(1, caretAfter(v, 540), "点滅で戻る");
            assertFalse(v.needsFrame());
            v.mouseButton(true, 0);
            v.mouseButton(false, 0);
            assertTrue(v.needsFrame(), "欄を離れたらキャレットを消す");
            assertEquals(0, caretAfter(v, 16));
            assertFalse(v.needsFrame());
            assertEquals(Double.POSITIVE_INFINITY, v.untilWakeMs(), "離れた欄の点滅では起きない");
            try (StandaloneHost fresh = new StandaloneHost(PAGE, 200, 100, FontResolver.FALLBACK)) { // 触っていない頁と同じ絵
                SoftwareRenderBackend other = new SoftwareRenderBackend(200, 100);
                fresh.frame(now, other, true);
                assertArrayEquals(other.pixmap().pixels(), canvas.pixmap().pixels());
            }
        }
    }
}
