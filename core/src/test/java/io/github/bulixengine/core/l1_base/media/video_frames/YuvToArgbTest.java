package io.github.bulixengine.core.l1_base.media.video_frames;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

/**
 * YUV 4:2:0 → ARGB（{@link YuvToArgb}）を、別に導いた浮動小数点の式（輝度の式 Y = Kr R + Kg G + Kb B を G について解く形）と比べる
 * （計画書 §3.8 BX-216 ②）。表の固定小数点の丸めの差は 1 段まで。行列 2 つ × 範囲 2 つ × 面の並び 2 つ、詰め物のある行・奇数の幅・
 * 1088 行の面・行の範囲で分けた呼び出しを見る。
 */
class YuvToArgbTest {

    private static int[] oracle(int y, int u, int v, YuvToArgb.Matrix m, boolean full) {
        double kr = m == YuvToArgb.Matrix.BT601 ? 0.299 : 0.2126, kb = m == YuvToArgb.Matrix.BT601 ? 0.114 : 0.0722, kg = 1 - kr - kb;
        double yn = full ? y / 255.0 : (y - 16) / 219.0;
        double pb = full ? (u - 128) / 255.0 : (u - 128) / 224.0, pr = full ? (v - 128) / 255.0 : (v - 128) / 224.0;
        double r = yn + 2 * (1 - kr) * pr, b = yn + 2 * (1 - kb) * pb, g = (yn - kr * r - kb * b) / kg;
        return new int[]{clamp(r), clamp(g), clamp(b)};
    }

    private static int clamp(double c) {
        return (int) Math.max(0, Math.min(255, Math.round(c * 255)));
    }

    @Test
    void matchesFloatingPointOracle() {
        SplittableRandom rnd = new SplittableRandom(6);
        int width = 37, height = 21, stride = 48, rows = 24; // 奇数の幅・詰め物のある行・表示より多い行の面
        for (YuvToArgb.Matrix m : YuvToArgb.Matrix.values()) {
            for (boolean full : new boolean[]{false, true}) {
                for (boolean nv12 : new boolean[]{true, false}) {
                    int cStride = nv12 ? stride : stride / 2;
                    YuvToArgb.Planes p = nv12 ? YuvToArgb.Planes.nv12(stride, rows) : YuvToArgb.Planes.i420(stride, cStride, rows);
                    byte[] src = new byte[stride * rows + (nv12 ? stride * rows / 2 : cStride * rows)];
                    for (int i = 0; i < src.length; i++) src[i] = (byte) rnd.nextInt(256);
                    int[] out = new int[width * height];
                    YuvToArgb conv = new YuvToArgb(m, full);
                    conv.convert(src, p, width, height, out, width, 0, 7); // 行の範囲で分けて呼ぶ
                    conv.convert(src, p, width, height, out, width, 7, height);
                    for (int y = 0; y < height; y++) {
                        for (int x = 0; x < width; x++) {
                            int yy = src[p.yOffset() + y * stride + x] & 0xFF;
                            int c = (y / 2) * p.cStride() + (x / 2) * p.cStep();
                            int[] want = oracle(yy, src[p.uOffset() + c] & 0xFF, src[p.vOffset() + c] & 0xFF, m, full);
                            int got = out[y * width + x];
                            String at = m + (full ? " 全範囲" : " 狭い範囲") + (nv12 ? " NV12" : " I420") + " (" + x + "," + y + ")";
                            assertEquals(0xFF, got >>> 24, at + " の不透明度");
                            assertTrue(Math.abs((got >> 16 & 0xFF) - want[0]) <= 1, at + " R " + (got >> 16 & 0xFF) + " ≠ " + want[0]);
                            assertTrue(Math.abs((got >> 8 & 0xFF) - want[1]) <= 1, at + " G " + (got >> 8 & 0xFF) + " ≠ " + want[1]);
                            assertTrue(Math.abs((got & 0xFF) - want[2]) <= 1, at + " B " + (got & 0xFF) + " ≠ " + want[2]);
                        }
                    }
                }
            }
        }
    }

    @Test
    void knownColors() {
        // 狭い範囲の BT.709: (16,128,128) は黒、(235,128,128) は白
        YuvToArgb conv = new YuvToArgb(YuvToArgb.Matrix.BT709, false);
        byte[] src = {16, 16, (byte) 235, (byte) 235, (byte) 128, (byte) 128, (byte) 128, (byte) 128};
        int[] out = new int[4];
        conv.convert(src, YuvToArgb.Planes.nv12(2, 2), 2, 1, out, 2, 0, 1);
        assertEquals(0xFF000000, out[0]);
        conv.convert(new byte[]{(byte) 235, (byte) 235, 0, 0, (byte) 128, (byte) 128}, YuvToArgb.Planes.nv12(2, 2), 2, 1, out, 2, 0, 1);
        assertEquals(0xFFFFFFFF, out[0]);
    }

    @Test
    void shortBuffersAreRejected() {
        YuvToArgb conv = new YuvToArgb(YuvToArgb.Matrix.BT601, false);
        assertThrows(IllegalArgumentException.class,
                () -> conv.convert(new byte[10], YuvToArgb.Planes.nv12(16, 16), 16, 16, new int[256], 16, 0, 16));
        assertThrows(IllegalArgumentException.class,
                () -> conv.convert(new byte[384], YuvToArgb.Planes.nv12(16, 16), 16, 16, new int[100], 16, 0, 16));
    }
}
