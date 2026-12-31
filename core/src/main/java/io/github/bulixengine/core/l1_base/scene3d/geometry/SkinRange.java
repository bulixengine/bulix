package io.github.bulixengine.core.l1_base.scene3d.geometry;

import java.nio.ByteBuffer;

/**
 * 形 {@link MeshHandle} の頂点の、骨の番号と重みの置き場所（{@link GeometryPage} の {@code first} 番目から頂点の数だけ。1 頂点 16 バイト）と、
 * 骨ごとの動かす前の箱。頂点は骨の行列の凸結合で動くので、動かした骨の箱を合わせると、必ず全ての頂点が入る（頂点を読まずに箱が決まる）。
 *
 * @param joints 使う骨の番号の最大 + 1
 * @param boxes  骨ごとの min xyz・max xyz（どの頂点も動かさない骨は空の箱: min が +∞）
 */
public record SkinRange(GeometryPage page, int first, int joints, float[] boxes) {
    /** 頂点 1 つ: 骨の番号 4 つ・重み 4 つ（どちらも符号なし 16 ビット。重みの合計は 65535）。 */
    public static final int STRIDE_BYTES = 16;
    /** 骨の行列 1 つの float の数（上の 3 行を行ごとに）。 */
    public static final int POSE_FLOATS = 12;
    public static final int MAX_JOINTS = 1 << 16;

    /** 頂点 {@code v} の、骨の行列の列 {@code pose} を重みで混ぜた行列（上の 3 行を行ごとに）を {@code out} へ。 */
    public void blend(int v, float[] pose, float[] out) {
        ByteBuffer data = page.data();
        int at = (first + v) * STRIDE_BYTES;
        java.util.Arrays.fill(out, 0, POSE_FLOATS, 0f);
        for (int k = 0; k < 4; k++) {
            float w = (data.getShort(at + 8 + k * 2) & 0xFFFF) / 65535f;
            if (w == 0f) continue;
            int m = (data.getShort(at + k * 2) & 0xFFFF) * POSE_FLOATS;
            for (int i = 0; i < POSE_FLOATS; i++) out[i] += pose[m + i] * w;
        }
    }

    /**
     * 頂点 {@code v} の位置と法線 {@code p}（xyz・xyz）を、姿勢 {@code pose} で動かした値（法線は長さをそろえない）に書き換える。GPU の頂点シェーダ
     * （{@code Scene3DShaderSources}）と同じ式で、変えるときは両方を直す。
     *
     * @param m 作業用（{@link #POSE_FLOATS} 個）
     */
    public void move(int v, float[] pose, float[] m, float[] p) {
        blend(v, pose, m);
        float x = p[0], y = p[1], z = p[2], nx = p[3], ny = p[4], nz = p[5];
        for (int r = 0; r < 3; r++) p[r] = m[r * 4] * x + m[r * 4 + 1] * y + m[r * 4 + 2] * z + m[r * 4 + 3];
        // 法線は余因子の行列（逆転置 × 行列式）で動かし、鏡像なら向きを戻す
        float a0 = m[5] * m[10] - m[6] * m[9], a1 = m[6] * m[8] - m[4] * m[10], a2 = m[4] * m[9] - m[5] * m[8];
        float b0 = m[9] * m[2] - m[10] * m[1], b1 = m[10] * m[0] - m[8] * m[2], b2 = m[8] * m[1] - m[9] * m[0];
        float c0 = m[1] * m[6] - m[2] * m[5], c1 = m[2] * m[4] - m[0] * m[6], c2 = m[0] * m[5] - m[1] * m[4];
        float side = m[0] * a0 + m[1] * a1 + m[2] * a2 < 0f ? -1f : 1f;
        p[3] = side * (a0 * nx + a1 * ny + a2 * nz);
        p[4] = side * (b0 * nx + b1 * ny + b2 * nz);
        p[5] = side * (c0 * nx + c1 * ny + c2 * nz);
    }

    /** 姿勢 {@code pose} の全ての頂点が入る箱を {@code out}（min xyz・max xyz）へ。 */
    public void boundsInto(float[] pose, float[] out) {
        for (int a = 0; a < 3; a++) {
            float lo = Float.POSITIVE_INFINITY, hi = Float.NEGATIVE_INFINITY;
            for (int j = 0; j < joints; j++) {
                int b = j * 6, m = j * POSE_FLOATS + a * 4;
                if (boxes[b] > boxes[b + 3]) continue;
                float min = pose[m + 3], max = min;
                for (int k = 0; k < 3; k++) {
                    float p = pose[m + k] * boxes[b + k], q = pose[m + k] * boxes[b + 3 + k];
                    min += Math.min(p, q);
                    max += Math.max(p, q);
                }
                lo = Math.min(lo, min);
                hi = Math.max(hi, max);
            }
            out[a] = lo;
            out[a + 3] = hi;
        }
    }
}
