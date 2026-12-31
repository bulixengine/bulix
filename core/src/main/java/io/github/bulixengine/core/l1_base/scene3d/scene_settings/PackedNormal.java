package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

import java.nio.ByteBuffer;

/**
 * 頂点の法線を 4 バイトに詰める形: 向きを八面体へ写して平らに開き、2 つの座標を 0〜65534（中央の 32767 が 0）の 2 バイトずつで持つ。長さは
 * 持たない。軸に沿った向きは 1 ビットも変わらず、ほかの向きのずれは 0.004 度に届かない。符号なしにするのは、符号ありの整数を −1〜1 にする式が
 * OpenGL 4.2 の前後で違うため。
 *
 * <p>読む式は、頂点のシェーダーの {@code efNormal} と同じ。変えるときは両方を直す。</p>
 */
public final class PackedNormal {
    private static final int HALF = 32767;

    private PackedNormal() { }

    /** 向きを詰める（長さは問わない。下の 16 ビットが横）。長さの無い向きは上向き（{@code MeshSource#normalsInto} のつぶれた面と同じ）。 */
    public static int pack(float x, float y, float z) {
        double sum = Math.abs((double) x) + Math.abs((double) y) + Math.abs((double) z), one = 1 / sum;
        double u = x * one, v = y * one;
        if (sum == 0) {
            u = 0;
            v = 1;
        } else if (z < 0f) { // 下の半分は、4 つの角へ折り返す
            double side = Math.copySign(1 - Math.abs(v), u);
            v = Math.copySign(1 - Math.abs(u), v);
            u = side;
        }
        return grid(u) | grid(v) << 16;
    }

    private static int grid(double v) { return (int) (v * HALF + (HALF + 0.5)); }

    public static void write(int packed, ByteBuffer out, int at) { out.putShort(at, (short) packed).putShort(at + 2, (short) (packed >>> 16)); }

    /** {@code from} の {@code at} の向きを、長さ 1 にして {@code out} の {@code to} から 3 つへ書く。 */
    public static void read(ByteBuffer from, int at, float[] out, int to) {
        float x = ((from.getShort(at) & 0xFFFF) - HALF) / (float) HALF, y = ((from.getShort(at + 2) & 0xFFFF) - HALF) / (float) HALF;
        float z = 1f - Math.abs(x) - Math.abs(y), fold = Math.max(-z, 0f);
        x += x >= 0f ? -fold : fold;
        y += y >= 0f ? -fold : fold;
        float len = (float) Math.sqrt(x * x + y * y + z * z);
        out[to] = x / len;
        out[to + 1] = y / len;
        out[to + 2] = z / len;
    }
}
