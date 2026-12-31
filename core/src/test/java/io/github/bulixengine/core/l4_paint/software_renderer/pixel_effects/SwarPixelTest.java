package io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * 2 色ずつ 1 つの整数の区画で計算する画素の式（SWAR。BX-304。計画書 §1.20 決定 CO ④）が、色ごとに計算する式とビットで一致する: src-over
 * （{@link SoftShapes#over}。255 で割る丸めと 255 での頭打ちを含む）・4 色の双一次（{@link Blur#bilinear}）・不透明度の掛け算
 * （{@link SoftShapes#scale256} と {@link SoftShapes#scalePremul}）・2 色の混ぜ（{@link SoftShapes#mix256} と {@link SoftShapes#joinPremul}）。
 */
class SwarPixelTest {

    @Test
    void overMatchesThePerChannelFormula() {
        Random rnd = new Random(1);
        for (int sa = 0; sa < 256; sa++) {
            for (int i = 0; i < 20_000; i++) {
                int dst = rnd.nextInt();
                // 正しい事前乗算の色と、色が不透明度を越える色（頭打ちの道）の両方
                int src = i % 4 == 0 ? (sa << 24) | (rnd.nextInt() & 0xFFFFFF) : premul(sa, rnd.nextInt());
                assertEquals(perChannelOver(src, dst), SoftShapes.over(src, dst), Integer.toHexString(src) + " over " + Integer.toHexString(dst));
            }
        }
        for (int s : new int[]{0, 0xFFFFFFFF, 0x01FFFFFF, 0x80808080, 0xFE000000}) {
            for (int d : new int[]{0, 0xFFFFFFFF, 0x7F7F7F7F, 0x01010101}) assertEquals(perChannelOver(s, d), SoftShapes.over(s, d));
        }
    }

    @Test
    void bilinearMatchesThePerChannelFormula() {
        Random rnd = new Random(2);
        for (int i = 0; i < 2_000_000; i++) {
            int c00 = rnd.nextInt(), c10 = rnd.nextInt(), c01 = rnd.nextInt(), c11 = rnd.nextInt();
            int wx = i % 7 == 0 ? (i & 1) * 256 : rnd.nextInt(257), wy = i % 11 == 0 ? 256 : rnd.nextInt(257);
            assertEquals(perChannelBilinear(c00, c10, c01, c11, wx, wy), Blur.bilinear(c00, c10, c01, c11, wx, wy));
        }
        assertEquals(0xFFFFFFFF, Blur.bilinear(-1, -1, -1, -1, 255, 255));
    }

    @Test
    void scaleMatchesThePerChannelFormula() {
        Random rnd = new Random(3);
        for (int f = 0; f <= 256; f++) {
            float k = f / 256f;
            for (int i = 0; i < 4_000; i++) {
                int c = i == 0 ? 0xFFFFFFFF : rnd.nextInt();
                int want = perChannelScale(c, f);
                assertEquals(want, SoftShapes.scale256(c, f), "f=" + f + " c=" + Integer.toHexString(c));
                assertEquals(k >= 1f ? c : k <= 0f ? 0 : want, SoftShapes.scalePremul(c, k), "k=" + k + " c=" + Integer.toHexString(c));
            }
        }
    }

    @Test
    void mixMatchesThePerChannelFormula() {
        Random rnd = new Random(4);
        for (int w = 0; w <= 256; w++) {
            for (int i = 0; i < 4_000; i++) {
                int c0 = i == 0 ? 0xFFFFFFFF : rnd.nextInt(), c1 = i == 1 ? 0xFFFFFFFF : rnd.nextInt();
                assertEquals(perChannelMix(c0, c1, w), SoftShapes.mix256(c0, c1, w),
                        "w=" + w + " " + Integer.toHexString(c0) + "/" + Integer.toHexString(c1));
            }
        }
        // 継ぎ目の混ぜ（近い辺の色の重みが 128〜256）
        for (int i = 0; i < 200_000; i++) {
            int near = rnd.nextInt(), far = rnd.nextInt();
            float dist = rnd.nextFloat() * 0.6f, scale = 0.5f + rnd.nextFloat() * 3f;
            float t = 0.5f + dist * scale;
            int want = t >= 1f || near == far ? near : perChannelMix(far, near, Math.round(t * 256f));
            assertEquals(want, SoftShapes.joinPremul(near, far, dist, scale));
        }
    }

    /** 以前の {@link SoftShapes#scalePremul}（色ごとに {@code f / 256} を掛けて切り捨てる）。 */
    private static int perChannelScale(int c, int f) {
        int out = 0;
        for (int s = 24; s >= 0; s -= 8) out |= ((((c >>> s) & 0xFF) * f) >> 8) << s;
        return out;
    }

    /** 以前の {@code GradientRamp.lerp} と {@link SoftShapes#joinPremul}（色ごとに混ぜて丸める）。 */
    private static int perChannelMix(int c0, int c1, int w) {
        int out = 0;
        for (int s = 24; s >= 0; s -= 8) out |= Math.min(255, (((c0 >>> s) & 0xFF) * (256 - w) + ((c1 >>> s) & 0xFF) * w + 128) >> 8) << s;
        return out;
    }

    /** 以前の {@link SoftShapes#over}（色ごとに 255 で割って丸め、255 で頭打ち）。 */
    private static int perChannelOver(int src, int dst) {
        int sa = src >>> 24;
        if (sa == 255) return src;
        if (sa == 0) return dst;
        int inv = 255 - sa;
        int a = sa + div255((dst >>> 24) * inv);
        int r = ((src >> 16) & 0xFF) + div255(((dst >> 16) & 0xFF) * inv);
        int g = ((src >> 8) & 0xFF) + div255(((dst >> 8) & 0xFF) * inv);
        int b = (src & 0xFF) + div255((dst & 0xFF) * inv);
        return (Math.min(a, 255) << 24) | (Math.min(r, 255) << 16) | (Math.min(g, 255) << 8) | Math.min(b, 255);
    }

    private static int div255(int v) {
        return ((v + 128) * 257) >> 16;
    }

    /** 以前の {@link Blur#bilinear}（色ごと）。 */
    private static int perChannelBilinear(int c00, int c10, int c01, int c11, int wx, int wy) {
        int ix = 256 - wx, iy = 256 - wy, out = 0;
        for (int s = 24; s >= 0; s -= 8) {
            int top = ((c00 >>> s) & 0xFF) * ix + ((c10 >>> s) & 0xFF) * wx;
            int bot = ((c01 >>> s) & 0xFF) * ix + ((c11 >>> s) & 0xFF) * wx;
            out |= ((top * iy + bot * wy + 0x8000) >>> 16) << s;
        }
        return out;
    }

    private static int premul(int a, int c) {
        return a << 24 | (((c >>> 16) & 0xFF) * a / 255) << 16 | (((c >>> 8) & 0xFF) * a / 255) << 8 | ((c & 0xFF) * a / 255);
    }
}
