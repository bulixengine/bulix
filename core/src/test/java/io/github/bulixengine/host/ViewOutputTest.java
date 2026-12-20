package io.github.bulixengine.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.web.DOMRect;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 別の細かさの追加の出力（{@code View#openOutput}。M6f-7B）と、ホストの書体の差し替えの知らせ（{@code invalidate().fonts()}）。
 * 公開 API だけを使う。
 */
class ViewOutputTest {
    private static final int RED = 0xFFFF0000, BLUE = 0xFF0000FF, WHITE = 0xFFFFFFFF;
    private static final String HTML = "<html><body style='margin:0;background:#fff'>"
            + "<div id='r' style='position:absolute;left:10px;top:10px;width:20px;height:20px;background:rgb(255,0,0)'></div>"
            + "<div id='b' style='position:absolute;left:50px;top:10px;width:20px;height:20px;background:rgb(0,0,255)'></div>"
            + "</body></html>";

    private static View view() {
        return BulixEngine.html(HTML).size(100, 50).manualTime().build();
    }

    private static int pixel(int[] px, int w, int x, int y) {
        return px[y * w + x];
    }

    @Test
    void anOutputDrawsTheCommittedFrameAtItsOwnRatioAndLeavesTheViewAlone() {
        try (View v = view()) {
            v.stepLogic(0);
            FrameSnapshot c = v.frames().committed().orElseThrow();
            ViewOutput out = v.openOutput(2f);
            assertEquals(2f, out.devicePixelRatio());
            assertTrue(out.render(c, 0));
            assertEquals(200, out.pixelWidth());
            assertEquals(100, out.pixelHeight());
            assertEquals(RED, pixel(out.pixels(), 200, 2 * 15, 2 * 15), "CSS px の位置に細かさを掛けた画素");
            assertEquals(BLUE, pixel(out.pixels(), 200, 2 * 55, 2 * 15));
            assertTrue(v.frames().drawn().isEmpty(), "出力の描画はビューの描いたフレームを進めない");
            assertTrue(out.texture().isEmpty(), "CPU の描画先にテクスチャは無い");

            assertFalse(out.render(c, 0), "出力が前に描いたものと同じなら描き直さない");
            assertTrue(v.render(c, 0), "ビューの描画器は自分の前に描いたものと比べる（出力が描いても描く）");
            assertEquals(100, v.pixelWidth());
            assertTrue(out.render(c, 0, Set.of(v.elements().handle(v.window().getDocument().getElementById("r")))), "除く要素が変われば描く");
            assertEquals(WHITE, pixel(out.pixels(), 200, 2 * 15, 2 * 15));
            assertEquals(RED, pixel(v.pixels(), 100, 15, 15), "ビューの画素は変わらない");
        }
    }

    @Test
    void outputsFollowTheViewSizeAndCloseWithIt() {
        View v = view();
        ViewOutput out;
        try {
            out = v.openOutput(1.5f);
            v.resize(60, 40);
            v.stepLogic(0);
            assertTrue(out.render(v.frames().committed().orElseThrow(), 0));
            assertEquals(90, out.pixelWidth(), "大きさはビューに従い、細かさは出力のまま");
            assertEquals(60, out.pixelHeight());
            assertThrows(IllegalArgumentException.class, () -> v.openOutput(0f));
            ViewOutput other = v.openOutput(1f);
            other.close();
            other.close();
            assertTrue(other.isClosed(), "何度閉じてもよい");
            assertFalse(other.render(v.frames().committed().orElseThrow(), 0), "閉じた出力は描かない");
        } finally {
            v.close();
        }
        assertTrue(out.isClosed(), "ビューを閉じれば出力も閉じる");
        assertThrows(IllegalStateException.class, () -> v.openOutput(1f));
    }

    @Test
    void framesOfAnotherViewAreRejected() {
        try (View v = view(); View other = view()) {
            other.stepLogic(0);
            ViewOutput out = v.openOutput(1f);
            FrameSnapshot foreign = other.frames().committed().orElseThrow();
            assertThrows(IllegalArgumentException.class, () -> out.render(foreign, 0));
        }
    }

    @Test
    void aFontSwapRedrawsTheViewAndEveryOutputInFull() {
        try (View v = view()) {
            v.stepLogic(0);
            ViewOutput out = v.openOutput(2f);
            assertTrue(v.render(v.frames().committed().orElseThrow(), 0));
            assertTrue(out.render(v.frames().committed().orElseThrow(), 0));
            v.invalidate().fonts();
            v.stepLogic(16);
            FrameSnapshot c = v.frames().committed().orElseThrow();
            assertTrue(v.render(c, 16), "書体が変われば描き直す");
            assertEquals(List.of(new DOMRect(0, 0, 100, 50)), v.frames().drawn().orElseThrow().damage(), "全面");
            assertTrue(out.render(c, 16), "出力も描き直す");
            assertFalse(out.render(c, 16), "1 度描けば次は描かない");
        }
    }
}
