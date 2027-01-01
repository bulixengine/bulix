package io.github.bulixengine.host.view_frames;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.ElementHandle;
import io.github.bulixengine.host.FrameSnapshot;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.DOMRect;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 描かない要素（{@code View#render} の 3 つ目の引数。BX-365B）: 要素が自分で塗るものだけを省き、子・兄弟・レイアウト・当たりは変えない。
 * 同じ指定なら描き直さず、指定が変われば全面を描き直す。公開 API だけを使う。
 */
class ViewRenderHiddenTest {
    private static final int RED = 0xFFFF0000, GREEN = 0xFF00FF00, BLUE = 0xFF0000FF, WHITE = 0xFFFFFFFF;

    private static final String HTML = "<html><body style='margin:0;background:#fff'>"
            + "<div id='m' style='position:absolute;left:10px;top:10px;width:80px;height:60px;background:rgb(255,0,0)'>"
            + "<div id='c' style='position:absolute;left:20px;top:20px;width:20px;height:20px;background:rgb(0,255,0)'></div></div>"
            + "<div id='s' style='position:absolute;left:120px;top:10px;width:40px;height:40px;background:rgb(0,0,255)'></div>"
            + "</body></html>";

    private static View view() {
        return BulixEngine.html(HTML).size(200, 100).manualTime().build();
    }

    private static int pixel(View v, int x, int y) {
        return v.pixels()[y * v.pixelWidth() + x];
    }

    private static ElementHandle handle(View v, String id) {
        return v.elements().handle(v.window().getDocument().getElementById(id));
    }

    @Test
    void aHiddenElementPaintsNothingOfItsOwnButItsChildrenAndSiblingsStay() {
        try (View v = view()) {
            v.stepLogic(0);
            FrameSnapshot c = v.frames().committed().orElseThrow();
            ElementHandle m = handle(v, "m");
            assertTrue(v.render(c, 0, Set.of(m)));
            assertEquals(WHITE, pixel(v, 15, 15), "描かない要素の背景は無い");
            assertEquals(GREEN, pixel(v, 35, 35), "子は親の原点の上に描く");
            assertEquals(BLUE, pixel(v, 130, 20), "兄弟は描く");
            assertEquals(m, c.hitTest(15, 15).orElseThrow().element(), "当たりは変えない");
        }
    }

    @Test
    void theSameHiddenSetDoesNotRedrawAndAChangeRedrawsInFull() {
        try (View v = view()) {
            v.stepLogic(0);
            FrameSnapshot c = v.frames().committed().orElseThrow();
            ElementHandle m = handle(v, "m");
            assertTrue(v.render(c, 0, List.of(m)));
            assertFalse(v.render(c, 0, Set.of(m)), "同じフレームを同じ指定で描き直さない（集まりの種類は問わない）");
            assertTrue(v.render(c, 0), "指定をやめたら同じフレームでも描き直す");
            assertEquals(RED, pixel(v, 15, 15));
            assertEquals(List.of(new DOMRect(0, 0, 200, 100)), v.frames().drawn().orElseThrow().damage(), "指定が変われば全面");
            assertTrue(v.render(c, 0, Set.of(handle(v, "s"))));
            assertEquals(WHITE, pixel(v, 130, 20));
            assertEquals(RED, pixel(v, 15, 15));
        }
    }

    @Test
    void handlesOfAnotherViewAreRejectedAndOldDocumentsAreIgnored() {
        try (View v = view(); View other = view()) {
            v.stepLogic(0);
            other.stepLogic(0);
            FrameSnapshot c = v.frames().committed().orElseThrow();
            ElementHandle foreign = handle(other, "m");
            assertThrows(IllegalArgumentException.class, () -> v.render(c, 0, Set.of(foreign)));
            ElementHandle old = handle(v, "m");
            v.load(HTML);
            v.stepLogic(16);
            FrameSnapshot next = v.frames().committed().orElseThrow();
            assertTrue(v.render(next, 16, Set.of(old)), "前の文書のハンドルは無視して描く");
            assertEquals(RED, pixel(v, 15, 15));
        }
    }
}
