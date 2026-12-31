package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import io.github.bulixengine.core.l1_base.primitives.offheap_memory.OffHeapFloatColumn;

/**
 * ノードをワールド座標で置く・向ける（ノードの姿勢は親から見た値なので、親のワールドの姿勢を打ち消して書く）。変形は解いてあること
 * （{@link Scene3DWorld#solve}）。親の拡大が向きごとに違うときは、回転だけを取り出して打ち消す。
 */
public final class NodeAim {
    private NodeAim() {}

    /** ノード {@code id} をワールドの点 {@code (x, y, z)} へ動かす。親がつぶれて（行列式 0）いれば何もしない。 */
    public static void moveTo(Scene3DArena arena, int id, float x, float y, float z) {
        int parent = arena.parentOf(id);
        if (parent == Scene3DArena.NULL_NODE) {
            arena.setPosition(id, x, y, z);
            return;
        }
        OffHeapFloatColumn w = arena.worldMat();
        int b = parent * Scene3DArena.MAT_STRIDE;
        double m0 = w.get(b), m1 = w.get(b + 1), m2 = w.get(b + 2), m4 = w.get(b + 4), m5 = w.get(b + 5), m6 = w.get(b + 6);
        double m8 = w.get(b + 8), m9 = w.get(b + 9), m10 = w.get(b + 10);
        double c0 = m5 * m10 - m9 * m6, c1 = m9 * m2 - m1 * m10, c2 = m1 * m6 - m5 * m2, det = m0 * c0 + m4 * c1 + m8 * c2;
        if (Math.abs(det) < 1e-30) return;
        double rx = x - w.get(b + 12), ry = y - w.get(b + 13), rz = z - w.get(b + 14);
        arena.setPosition(id, (float) ((c0 * rx + (m8 * m6 - m4 * m10) * ry + (m4 * m9 - m8 * m5) * rz) / det),
                (float) ((c1 * rx + (m0 * m10 - m8 * m2) * ry + (m8 * m1 - m0 * m9) * rz) / det),
                (float) ((c2 * rx + (m4 * m2 - m0 * m6) * ry + (m0 * m5 - m4 * m1) * rz) / det));
    }

    /**
     * 点 {@code (x, y, z)} にあるノード {@code id} を、ワールドの点 {@code (tx, ty, tz)} へ向ける。{@code backwards} なら -Z（カメラ・ライト）、
     * そうでなければ +Z（ほかの物）を向ける。上はワールドの +Y（真上・真下を向くときだけ +Z）。
     */
    public static void lookAt(Scene3DArena arena, int id, float x, float y, float z, float tx, float ty, float tz, boolean backwards) {
        double zx = tx - x, zy = ty - y, zz = tz - z, len = Math.sqrt(zx * zx + zy * zy + zz * zz);
        if (len < 1e-12) return;
        double s = backwards ? -1 / len : 1 / len;
        zx *= s;
        zy *= s;
        zz *= s;
        // x = up × z、up は +Y。平行なら +Z を上にする
        double xx = zz, xy = 0, xz = -zx, xl = Math.sqrt(xx * xx + xz * xz);
        if (xl < 1e-6) {
            xx = -zy;
            xy = zx;
            xz = 0;
            xl = Math.sqrt(xx * xx + xy * xy);
        }
        xx /= xl;
        xy /= xl;
        xz /= xl;
        double yx = zy * xz - zz * xy, yy = zz * xx - zx * xz, yz = zx * xy - zy * xx;
        double[] q = rotation(xx, xy, xz, yx, yy, yz, zx, zy, zz);
        int parent = arena.parentOf(id);
        if (parent != Scene3DArena.NULL_NODE) {
            double[] p = worldRotation(arena, parent);
            // conj(p) · q
            double px = -p[0], py = -p[1], pz = -p[2], pw = p[3];
            q = new double[] {pw * q[0] + px * q[3] + py * q[2] - pz * q[1], pw * q[1] - px * q[2] + py * q[3] + pz * q[0],
                    pw * q[2] + px * q[1] - py * q[0] + pz * q[3], pw * q[3] - px * q[0] - py * q[1] - pz * q[2]};
        }
        arena.setRotationQuat(id, (float) q[0], (float) q[1], (float) q[2], (float) q[3]);
    }

    /** ノード {@code id} のワールドの回転 {@code {x, y, z, w}}（拡大を除く。裏返す拡大は Z の向きの裏返しとみなす）。 */
    static double[] worldRotation(Scene3DArena arena, int id) {
        OffHeapFloatColumn w = arena.worldMat();
        int b = id * Scene3DArena.MAT_STRIDE;
        double[] m = new double[9];
        for (int c = 0; c < 3; c++) {
            double x = w.get(b + c * 4), y = w.get(b + c * 4 + 1), z = w.get(b + c * 4 + 2), len = Math.sqrt(x * x + y * y + z * z);
            double inv = len > 1e-20 ? 1 / len : 0;
            m[c * 3] = x * inv;
            m[c * 3 + 1] = y * inv;
            m[c * 3 + 2] = z * inv;
        }
        double det = m[0] * (m[4] * m[8] - m[5] * m[7]) + m[3] * (m[7] * m[2] - m[1] * m[8]) + m[6] * (m[1] * m[5] - m[4] * m[2]);
        double s = det < 0 ? -1 : 1;
        return rotation(m[0], m[1], m[2], m[3], m[4], m[5], m[6] * s, m[7] * s, m[8] * s);
    }

    /** 直交する 3 軸（列）の回転のクォータニオン {@code {x, y, z, w}}。 */
    private static double[] rotation(double m00, double m10, double m20, double m01, double m11, double m21, double m02, double m12, double m22) {
        double trace = m00 + m11 + m22;
        if (trace > 0) {
            double s = 0.5 / Math.sqrt(trace + 1);
            return new double[] {(m21 - m12) * s, (m02 - m20) * s, (m10 - m01) * s, 0.25 / s};
        }
        if (m00 > m11 && m00 > m22) {
            double s = 2 * Math.sqrt(1 + m00 - m11 - m22);
            return new double[] {0.25 * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s};
        }
        if (m11 > m22) {
            double s = 2 * Math.sqrt(1 + m11 - m00 - m22);
            return new double[] {(m01 + m10) / s, 0.25 * s, (m12 + m21) / s, (m02 - m20) / s};
        }
        double s = 2 * Math.sqrt(1 + m22 - m00 - m11);
        return new double[] {(m02 + m20) / s, (m12 + m21) / s, 0.25 * s, (m10 - m01) / s};
    }
}
