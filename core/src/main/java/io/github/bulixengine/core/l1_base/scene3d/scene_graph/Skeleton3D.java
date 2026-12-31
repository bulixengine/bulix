package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import io.github.bulixengine.core.l1_base.primitives.offheap_memory.OffHeapFloatColumn;
import io.github.bulixengine.core.l1_base.scene3d.geometry.SkinRange;
import java.util.Arrays;

/**
 * 骨組み: 骨になるノードの列と、骨ごとの「形を作ったときの骨の姿勢の逆行列」。同じ骨組みを何個の物（{@link SkinPart}）で使ってもよい。
 *
 * <p>姿勢 {@link #pose} は骨ごとの {@code ワールド行列 × 逆行列}（{@link SkinRange#POSE_FLOATS} 個ずつ）で、変形を解いた後に
 * {@link SkinnedNodes} が作る。渡した配列は書き換えず、骨が動いたら別の実体になる（写しがそのまま持つ）。</p>
 */
public final class Skeleton3D {
    private final int number;
    private final int[] joints, generations;
    private final float[] inverse;
    private float[] pose;
    /** 最後に姿勢を確かめた回（{@link SkinnedNodes} の数え）。 */
    private int checked;

    /** @param inverse 骨ごとの逆行列（列優先 4×4 を続けて。写す） */
    public Skeleton3D(Scene3DWorld world, int[] joints, float[] inverse) {
        Scene3DArena arena = world.arena();
        if (joints.length == 0 || joints.length > SkinRange.MAX_JOINTS || inverse.length != joints.length * 16) {
            throw new IllegalArgumentException("joints: " + joints.length + ", matrices: " + inverse.length);
        }
        this.joints = joints.clone();
        this.inverse = inverse.clone();
        this.generations = new int[joints.length];
        for (int i = 0; i < joints.length; i++) {
            if (!arena.isAlive(joints[i])) throw new IllegalArgumentException("dead joint: " + joints[i]);
            generations[i] = arena.generation(joints[i]);
        }
        this.number = world.nextSkeleton();
    }

    /** 今の骨の姿勢を、形を作ったときの姿勢とする骨組み。 */
    public static Skeleton3D bind(Scene3DWorld world, int[] joints) {
        world.solve();
        float[] inverse = new float[joints.length * 16], m = new float[16], inv = new float[16];
        for (int i = 0; i < joints.length; i++) {
            if (!world.arena().isAlive(joints[i])) throw new IllegalArgumentException("dead joint: " + joints[i]);
            for (int k = 0; k < 16; k++) m[k] = world.arena().worldMat().get(joints[i] * Scene3DArena.MAT_STRIDE + k);
            if (!invert(m, inv)) throw new IllegalArgumentException("joint " + i + " is scaled to nothing");
            System.arraycopy(inv, 0, inverse, i * 16, 16);
        }
        return new Skeleton3D(world, joints, inverse);
    }

    /** 変形の行列 {@code m}（列優先 4×4。最後の行は 0, 0, 0, 1）の逆を {@code out} へ。つぶれていれば false。 */
    private static boolean invert(float[] m, float[] out) {
        double a = m[0], b = m[4], c = m[8], d = m[1], e = m[5], f = m[9], g = m[2], h = m[6], i = m[10];
        double[] r = {e * i - f * h, f * g - d * i, d * h - e * g, c * h - b * i, a * i - c * g, b * g - a * h, b * f - c * e, c * d - a * f, a * e - b * d}; // 列優先
        double det = a * r[0] + b * r[1] + c * r[2];
        if (Math.abs(det) < 1e-30) return false;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) out[col * 4 + row] = (float) (r[col * 3 + row] / det);
            out[12 + row] = (float) (-(r[row] * m[12] + r[3 + row] * m[13] + r[6 + row] * m[14]) / det);
        }
        out[3] = out[7] = out[11] = 0f;
        out[15] = 1f;
        return true;
    }

    /** 世界の中で 1 度だけ使う番号（1 から）。 */
    public int number() { return number; }

    public int count() { return joints.length; }

    /** {@code i} 番目の骨のノード（捨てていれば {@link Scene3DArena#NULL_NODE}）。 */
    public int joint(Scene3DArena arena, int i) {
        return arena.isAlive(joints[i]) && arena.generation(joints[i]) == generations[i] ? joints[i] : Scene3DArena.NULL_NODE;
    }

    /** 直近に解いた姿勢（書き換えない）。 */
    float[] pose() { return pose; }

    /** 骨が動いていれば姿勢を作り直す（変形は解いてあること。同じ回 {@code pass} の 2 度目は何もしない）。捨てた骨は最後の姿勢に留まる。 */
    void refresh(Scene3DArena arena, int pass) {
        if (checked == pass) return;
        checked = pass;
        boolean moved = pose == null;
        for (int i = 0; !moved && i < joints.length; i++) moved = arena.isStale(joints[i]);
        if (!moved) return;
        float[] next = pose == null ? new float[joints.length * SkinRange.POSE_FLOATS] : pose.clone();
        OffHeapFloatColumn world = arena.worldMat();
        for (int i = 0; i < joints.length; i++) {
            int id = joint(arena, i);
            if (id == Scene3DArena.NULL_NODE) continue;
            int w = id * Scene3DArena.MAT_STRIDE, b = i * 16, o = i * SkinRange.POSE_FLOATS;
            for (int r = 0; r < 3; r++) {
                float w0 = world.get(w + r), w1 = world.get(w + 4 + r), w2 = world.get(w + 8 + r), w3 = world.get(w + 12 + r);
                for (int c = 0; c < 4; c++) {
                    next[o + r * 4 + c] = w0 * inverse[b + c * 4] + w1 * inverse[b + c * 4 + 1] + w2 * inverse[b + c * 4 + 2] + w3 * inverse[b + c * 4 + 3];
                }
            }
        }
        if (!Arrays.equals(next, pose)) pose = next;
    }
}
