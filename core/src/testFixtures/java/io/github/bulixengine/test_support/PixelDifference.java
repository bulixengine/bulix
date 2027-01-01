package io.github.bulixengine.test_support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.raster.Pixmap;

/**
 * 同じ大きさの 2 枚の絵の違い。画素の差は、赤・緑・青・不透明度の差のうち最も大きいもの。
 *
 * @param over 差が許す量を超えた画素の数
 * @param max  最も大きい差
 * @param x    最も差の大きい画素の横の位置（違いが無ければ -1）
 * @param y    その縦の位置
 */
public record PixelDifference(int over, int max, int x, int y) {
    /** {@code allowed} を超える差を数える。 */
    public static PixelDifference of(Pixmap a, Pixmap b, int allowed) {
        assertEquals(a.width() + "x" + a.height(), b.width() + "x" + b.height(), "絵の大きさ");
        int over = 0, max = 0, ax = -1, ay = -1;
        for (int y = 0; y < a.height(); y++) {
            for (int x = 0; x < a.width(); x++) {
                int d = channel(a.get(x, y), b.get(x, y));
                if (d > allowed) over++;
                if (d > max) {
                    max = d;
                    ax = x;
                    ay = y;
                }
            }
        }
        return new PixelDifference(over, max, ax, ay);
    }

    /** 2 つの画素の差。 */
    public static int channel(int p, int q) {
        int d = 0;
        if (p != q) for (int s = 0; s <= 24; s += 8) d = Math.max(d, Math.abs((p >>> s & 0xFF) - (q >>> s & 0xFF)));
        return d;
    }

    /** {@code allowed} を超える画素が {@code pixels} 個までであること。{@code what} は何を比べたか。 */
    public static void assertClose(Pixmap got, Pixmap want, int allowed, int pixels, String what) {
        PixelDifference d = of(got, want, allowed);
        assertTrue(d.over <= pixels, () -> what + ": " + allowed + " を超えて違う画素 " + d.over + "（許すのは " + pixels + "）。最大の差 " + d.max + " は ("
                + d.x + ", " + d.y + ") の " + Integer.toHexString(got.get(d.x, d.y)) + " と " + Integer.toHexString(want.get(d.x, d.y)));
    }
}
