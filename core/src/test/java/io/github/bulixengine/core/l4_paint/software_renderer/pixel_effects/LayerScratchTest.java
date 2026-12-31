package io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import org.junit.jupiter.api.Test;

/**
 * 保つ層の作業用の画素（BX-301。{@link LayerScratch}）: 返した画素は 2 フレームの間持ち越して同じ大きさの層に使い回し（:hover の往復で層の大きさが
 * 2 つの値を行き来しても確保し直さない）、それより長く借りなかった画素は放す。
 */
class LayerScratchTest {
    @Test
    void alternatingSizesReuseTheirPixelsAndUnusedOnesAreReleased() {
        LayerScratch s = new LayerScratch();
        Pixmap a = s.take(40, 30);
        s.give(a);
        s.endFrame();
        Pixmap b = s.take(42, 31); // 次のフレームは別の大きさ
        s.give(b);
        s.endFrame();
        assertSame(a, s.take(40, 30), "1 フレーム借りなかった画素も使い回す");
        assertSame(b, s.take(42, 31));
        s.give(a);
        s.give(b);
        s.endFrame();
        s.endFrame();
        assertEquals(4L * (40 * 30 + 42 * 31), s.bytes(), "返した後 1 フレーム借りなくても持ち越す");
        s.endFrame(); // 返した後の 2 フレームとも借りない
        assertEquals(0L, s.bytes(), "借りなかった画素は放す");
        assertNotSame(a, s.take(40, 30));
    }

    @Test
    void theNewestOfTheSameSizeIsTakenFirst() {
        LayerScratch s = new LayerScratch();
        Pixmap old = new Pixmap(8, 8), fresh = new Pixmap(8, 8);
        s.give(old);
        s.endFrame();
        s.give(fresh);
        assertSame(fresh, s.take(8, 8));
        assertSame(old, s.take(8, 8));
        assertEquals(0L, s.bytes());
    }
}
