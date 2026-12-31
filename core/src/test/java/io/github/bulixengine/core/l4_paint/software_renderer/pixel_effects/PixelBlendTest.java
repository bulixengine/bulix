package io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects;

import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.BlendFormula;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.BlendMode;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link PixelBlend}（BX-302 ①）が仕様の浮動小数点の式（{@link BlendFormula}）と全ての混合で 1 以内に一致し、画素ごとに確保しない。
 * 比べる相手は仕様の式をそのまま書いた参照で、以前の描画器の経路ではない（運用ルール 6）。
 */
class PixelBlendTest {

    /** 仕様の式で重ねた事前乗算の ARGB（0〜1 の浮動小数点で解いて丸める）。 */
    static int reference(BlendMode mode, int src, int dst) {
        float as = (src >>> 24) / 255f, ab = (dst >>> 24) / 255f;
        if (as <= 0f) return dst;
        float[] cs = straight(src, as), cb = ab > 0f ? straight(dst, ab) : new float[3];
        float[] o = BlendFormula.composite(mode, cb, ab, cs, as);
        int a = Math.round(Math.min(1f, o[3]) * 255f);
        int r = Math.round(Math.min(1f, Math.max(0f, o[0])) * 255f);
        int g = Math.round(Math.min(1f, Math.max(0f, o[1])) * 255f);
        int b = Math.round(Math.min(1f, Math.max(0f, o[2])) * 255f);
        return (a << 24) | (Math.min(r, a) << 16) | (Math.min(g, a) << 8) | Math.min(b, a);
    }

    private static float[] straight(int pm, float a) {
        return new float[]{((pm >> 16) & 0xFF) / 255f / a, ((pm >> 8) & 0xFF) / 255f / a, (pm & 0xFF) / 255f / a};
    }

    /** 正しい事前乗算の色（色の各成分がアルファ以下）。 */
    private static int premul(Random rnd, boolean opaque) {
        int a = opaque ? 255 : rnd.nextInt(5) == 0 ? (rnd.nextBoolean() ? 0 : 255) : rnd.nextInt(256);
        return (a << 24) | (rnd.nextInt(a + 1) << 16) | (rnd.nextInt(a + 1) << 8) | rnd.nextInt(a + 1);
    }

    private static int maxDiff(int x, int y) {
        int d = 0;
        for (int s = 0; s <= 24; s += 8) d = Math.max(d, Math.abs(((x >>> s) & 0xFF) - ((y >>> s) & 0xFF)));
        return d;
    }

    @Test
    void everyModeMatchesTheSpecFormulaWithinOne() {
        Random rnd = new Random(20261207);
        for (BlendMode mode : BlendMode.values()) {
            int worst = 0;
            long sum = 0, n = 0;
            for (int i = 0; i < 200_000; i++) {
                int src = premul(rnd, i % 7 == 0), dst = premul(rnd, i % 5 == 0);
                int want = reference(mode, src, dst), got = PixelBlend.blend(mode, src, dst);
                int d = maxDiff(want, got);
                if (d > worst) worst = d;
                sum += d;
                n++;
                assertTrue(d <= 1, mode + " src=" + Integer.toHexString(src) + " dst=" + Integer.toHexString(dst)
                        + " want=" + Integer.toHexString(want) + " got=" + Integer.toHexString(got));
            }
            assertTrue(sum / (double) n < 0.5, mode + " の平均の誤差 " + sum / (double) n);
        }
    }

    @Test
    void identitiesHoldExactly() {
        int dst = 0xFF336699;
        for (BlendMode mode : BlendMode.values()) {
            assertEquals(dst, PixelBlend.blend(mode, 0, dst), mode + ": 前景が透明なら背景のまま");
            int src = 0x80402010;
            assertEquals(src, PixelBlend.blend(mode, src, 0), mode + ": 背景が透明なら前景のまま");
        }
        assertEquals(dst, PixelBlend.blend(BlendMode.MULTIPLY, 0xFFFFFFFF, dst), "不透明な白との乗算は背景のまま");
        assertEquals(0xFFFFFFFF, PixelBlend.blend(BlendMode.SCREEN, 0xFFFFFFFF, dst), "白のスクリーンは白");
        assertEquals(0xFF000000, PixelBlend.blend(BlendMode.DIFFERENCE, dst, dst), "同じ色の差は黒");
        assertEquals(0xFFFFFFFF, PixelBlend.blend(BlendMode.PLUS_LIGHTER, 0xFFFFFFFF, dst), "足して 1 で切る");
    }

    /** 混合は画素ごとに確保しない（以前は 1 画素に {@code float[]} 4 つ。C2 の逃避解析に頼らず、解釈実行でも 0）。 */
    @Test
    void blendingAllocatesNothing() {
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().getId();
        BlendMode[] modes = BlendMode.values();
        int acc = 0;
        for (int i = 0; i < 20_000; i++) acc += PixelBlend.blend(modes[i % modes.length], 0x80402010 + i, 0xC0603020 + (i << 8));
        long a0 = mx.getThreadAllocatedBytes(tid);
        for (int i = 0; i < 200_000; i++) acc += PixelBlend.blend(modes[i % modes.length], 0x80402010 + i, 0xC0603020 + (i << 8));
        long bytes = mx.getThreadAllocatedBytes(tid) - a0;
        assertTrue(acc != 1, "最適化で消されない");
        assertTrue(bytes < 4_096, "20 万画素の混合で " + bytes + " B を確保した");
    }
}
