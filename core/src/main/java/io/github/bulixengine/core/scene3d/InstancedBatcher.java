package io.github.bulixengine.core.scene3d;

import io.github.bulixengine.core.kernel.gpu.PersistentVramBuffer;

import java.util.Arrays;

/**
 * フラスタムカリング、プリミティブソート、128B/インスタンスの TBO パッキング、
 * {@code (meshId, blendMode, doubleSided)} ごとのバッチ化を行う。
 */
public final class InstancedBatcher {
    public static final int INSTANCE_STRIDE_BYTES = 128;
    private static final int SLOT_FLOATS = INSTANCE_STRIDE_BYTES / Float.BYTES;
    public static final int FLAG_DOUBLE_SIDED = 1 << 0;
    public static final int FLAG_UNLIT = 1 << 1;
    /** ベースカラー画像を掛ける。 */
    public static final int FLAG_TEXTURED = 1 << 2;
    /** 画像の UV を {@code fract} で繰り返す。 */
    public static final int FLAG_REPEAT = 1 << 3;
    /** 画像が線形の事前乗算（文書の部分木を貼った板。{@link Texture3D#linearPremultiplied}）。 */
    public static final int FLAG_PREMULTIPLIED = 1 << 4;

    /** 主ライトの影を受ける。 */
    public static final int FLAG_RECEIVES_SHADOW = 1 << 5;

    private final PoseSlots poses = new PoseSlots();
    /** 骨の姿勢を置いた最初のスロット（{@link #writePoses}）。 */
    private int poseSlot;
    private long[] sortKeys = new long[256];
    private int[] sortNodes = new int[256];

    /**
     * 写し {@code s} の描きうるノードを、カメラ {@code camera}（描画の側の作業用。描く範囲の縦横比を入れたもの）でカリングし、
     * 描く順に並べて、まとめ描きに分ける。不透明とマスクは {@code (blendMode, doubleSided, meshId, materialId)} の順（状態の切り替えを減らす）、
     * 半透明はその後ろに奥から手前の順（合成の結果が順に依る。CPU の描画器と同じ {@link CameraSpec#sortDepth}。同じ奥行きは番号の順）。
     * 計画の番号は写しのノードの番号。
     */
    public void preparePlan(Scene3DSnapshot s, CameraSpec camera, Scene3DUploadPlan plan) {
        poses.clear();
        plan(s, camera, plan, false);
    }

    /** 影のカメラ {@code light} に写る、影を落とす物の計画（{@link #preparePlan} の後に呼ぶ。骨の姿勢は同じ置き場所を使う）。 */
    public void prepareShadowPlan(Scene3DSnapshot s, CameraSpec light, Scene3DUploadPlan plan) { plan(s, light, plan, true); }

    private void plan(Scene3DSnapshot s, CameraSpec camera, Scene3DUploadPlan plan, boolean shadow) {
        int n = s.count();
        plan.reset(n);
        if (sortKeys.length < n) {
            int nextCap = Math.max(n, sortKeys.length * 2);
            sortKeys = new long[nextCap];
            sortNodes = new int[nextCap];
        }
        int visible = 0;
        int culled = 0;
        for (int i = s.next(0); i >= 0; i = s.next(i + 1)) {
            if (shadow && !s.castsShadow(i)) continue;
            if (!camera.intersectsAabb(s.bound(i, 0), s.bound(i, 1), s.bound(i, 2), s.bound(i, 3), s.bound(i, 4), s.bound(i, 5))) {
                culled++;
                continue;
            }
            MaterialDesc mat = s.material(i);
            long key = mat.blendMode() == BlendMode3D.TRANSPARENT ? farFirst(camera, s, i) : (((long) mat.blendMode().code() & 0x3L) << 60)
                    | ((mat.doubleSided() ? 1L : 0L) << 59)
                    | (((long) s.meshId(i) & 0x7FFFFFFL) << 32)
                    | ((long) mat.materialId() & 0xFFFFFFFFL);
            sortKeys[visible] = key;
            sortNodes[visible] = i;
            visible++;
            float[] pose = s.pose(i);
            if (pose != null) poses.add(pose);
        }

        if (visible > 1) {
            quicksort(sortKeys, sortNodes, 0, visible - 1);
        }

        int[] dstNodes = plan.sortedNodesArray();
        System.arraycopy(sortNodes, 0, dstNodes, 0, visible);
        plan.setCounts(visible, culled, n);

        int i = 0;
        while (i < visible) {
            int first = dstNodes[i];
            int meshId = s.meshId(first);
            MaterialDesc look = s.material(first);

            int j = i + 1;
            while (j < visible) {
                int node = dstNodes[j];
                MaterialDesc nextMat = s.material(node);
                if (s.meshId(node) != meshId || nextMat.blendMode() != look.blendMode() || nextMat.doubleSided() != look.doubleSided()
                        || nextMat.baseColorMap() != look.baseColorMap()) {
                    break;
                }
                j++;
            }
            plan.addBatch(meshId, i, j - i, look);
            i = j;
        }
    }

    /** 半透明のノードの並べ替えの鍵: 不透明より後ろで、奥のものほど小さい（負でない float のビットは大きさの順）。下位は番号。 */
    private static long farFirst(CameraSpec camera, Scene3DSnapshot s, int i) {
        int depth = Float.floatToIntBits(s.sortDepth(camera, i));
        return ((long) BlendMode3D.TRANSPARENT.code() & 0x3L) << 60 | (0x7FFFFFFFL - (depth & 0x7FFFFFFFL)) << 28 | i & 0xFFFFFFFL;
    }

    /** 計画した物の骨の姿勢を置くスロットの数。 */
    public int poseSlots() { return (poses.floats() + SLOT_FLOATS - 1) / SLOT_FLOATS; }

    /** 計画した物の骨の姿勢を {@code firstSlot} 番目のスロットから書く（{@link #writeInstances} の前に呼ぶ）。 */
    public void writePoses(PersistentVramBuffer instanceBuffer, int firstSlot) {
        poseSlot = firstSlot;
        if (poses.floats() == 0) return;
        reserve(instanceBuffer, firstSlot + poseSlots());
        for (int i = 0; i < poses.capacity(); i++) {
            float[] pose = poses.pose(i);
            if (pose == null) continue;
            for (int k = 0, at = poses.start(i); k < pose.length; k++, at++) {
                instanceBuffer.putFloat(firstSlot + at / SLOT_FLOATS, at % SLOT_FLOATS * Float.BYTES, pose[k]);
            }
        }
    }

    private static void reserve(PersistentVramBuffer buffer, int end) {
        while (buffer.highWater() < end) if (buffer.allocate() < 0) return;
    }

    /**
     * 計画の順に、写し {@code s} のノードの行列・法線行列・材質を {@code instanceBuffer} の {@code firstSlot} 番目のスロットから詰める。
     * 1 フレームに複数のワールドを描くとき、先のワールドの範囲を上書きしないよう後のワールドは後ろへ置く（描画コマンドは書き込みのあとで実行されるため）。
     */
    public int writeInstances(Scene3DSnapshot s, Scene3DUploadPlan plan, PersistentVramBuffer instanceBuffer, int firstSlot) {
        int count = Math.min(plan.instanceCount(), Math.max(0, instanceBuffer.capacity() - firstSlot));
        reserve(instanceBuffer, firstSlot + count);
        int[] nodes = plan.sortedNodesArray();

        for (int i = 0; i < count; i++) {
            int slot = firstSlot + i;
            int id = nodes[i];

            float m0 = s.matrix(id, 0), m1 = s.matrix(id, 1), m2 = s.matrix(id, 2), m3 = s.matrix(id, 3);
            float m4 = s.matrix(id, 4), m5 = s.matrix(id, 5), m6 = s.matrix(id, 6), m7 = s.matrix(id, 7);
            float m8 = s.matrix(id, 8), m9 = s.matrix(id, 9), m10 = s.matrix(id, 10), m11 = s.matrix(id, 11);
            float m12 = s.matrix(id, 12), m13 = s.matrix(id, 13), m14 = s.matrix(id, 14), m15 = s.matrix(id, 15);

            // Texel 0..3: Model 4x4 (64B)
            instanceBuffer.putFloat(slot, 0, m0);
            instanceBuffer.putFloat(slot, 4, m1);
            instanceBuffer.putFloat(slot, 8, m2);
            instanceBuffer.putFloat(slot, 12, m3);
            instanceBuffer.putFloat(slot, 16, m4);
            instanceBuffer.putFloat(slot, 20, m5);
            instanceBuffer.putFloat(slot, 24, m6);
            instanceBuffer.putFloat(slot, 28, m7);
            instanceBuffer.putFloat(slot, 32, m8);
            instanceBuffer.putFloat(slot, 36, m9);
            instanceBuffer.putFloat(slot, 40, m10);
            instanceBuffer.putFloat(slot, 44, m11);
            instanceBuffer.putFloat(slot, 48, m12);
            instanceBuffer.putFloat(slot, 52, m13);
            instanceBuffer.putFloat(slot, 56, m14);
            instanceBuffer.putFloat(slot, 60, m15);

            // Texel 4..6.x: 法線行列 3x3 = (A^-1)^T (36B)
            // 法線行列 = A⁻¹ の転置。列優先で渡すので、各列には A⁻¹ の「行」（= 隣り合う 2 列の外積 / det）を入れる
            float det = m0 * (m5 * m10 - m9 * m6) + m4 * (m9 * m2 - m1 * m10) + m8 * (m1 * m6 - m5 * m2);

            float nm0, nm1, nm2, nm3, nm4, nm5, nm6, nm7, nm8;
            if (Math.abs(det) > 1e-12f) {
                float invDet = 1.0f / det;
                nm0 = (m5 * m10 - m6 * m9) * invDet;
                nm1 = (m6 * m8 - m4 * m10) * invDet;
                nm2 = (m4 * m9 - m5 * m8) * invDet;
                nm3 = (m9 * m2 - m10 * m1) * invDet;
                nm4 = (m10 * m0 - m8 * m2) * invDet;
                nm5 = (m8 * m1 - m9 * m0) * invDet;
                nm6 = (m1 * m6 - m2 * m5) * invDet;
                nm7 = (m2 * m4 - m0 * m6) * invDet;
                nm8 = (m0 * m5 - m1 * m4) * invDet;
            } else {
                nm0 = 1.0f; nm1 = 0.0f; nm2 = 0.0f;
                nm3 = 0.0f; nm4 = 1.0f; nm5 = 0.0f;
                nm6 = 0.0f; nm7 = 0.0f; nm8 = 1.0f;
            }

            instanceBuffer.putFloat(slot, 64, nm0);
            instanceBuffer.putFloat(slot, 68, nm1);
            instanceBuffer.putFloat(slot, 72, nm2);
            instanceBuffer.putFloat(slot, 76, nm3);
            instanceBuffer.putFloat(slot, 80, nm4);
            instanceBuffer.putFloat(slot, 84, nm5);
            instanceBuffer.putFloat(slot, 88, nm6);
            instanceBuffer.putFloat(slot, 92, nm7);
            instanceBuffer.putFloat(slot, 96, nm8);

            // Texel 6.yza & Texel 7: マテリアル・タグ・パック属性 (28B)
            int entityTag = s.entityTag(id);
            MaterialDesc mat = s.material(id);
            int instFlags = (mat.doubleSided() ? FLAG_DOUBLE_SIDED : 0) | (mat.unlit() ? FLAG_UNLIT : 0)
                    | (mat.baseColorMap() != null ? FLAG_TEXTURED : 0) | (mat.mapRepeat() ? FLAG_REPEAT : 0)
                    | (mat.baseColorMap() != null && mat.baseColorMap().panel() != null ? FLAG_PREMULTIPLIED : 0)
                    | (s.receivesShadow(id) ? FLAG_RECEIVES_SHADOW : 0);
            float[] pose = s.pose(id);

            int metalByte = clampByte(mat.metallic() * 255.0f);
            int roughByte = clampByte(mat.roughness() * 255.0f);
            int pbrPacked = (metalByte & 0xFF)
                    | ((roughByte & 0xFF) << 8)
                    | ((mat.blendMode().code() & 0xFF) << 16)
                    | (mat.cutoffByte() << 24);

            int emissiveStrengthByte = clampByte((mat.emissiveStrength() / 4.0f) * 255.0f);
            int emissivePacked = (mat.emissiveRgb() & 0x00FFFFFF) | ((emissiveStrengthByte & 0xFF) << 24);

            instanceBuffer.putInt(slot, 100, mat.materialId());
            instanceBuffer.putInt(slot, 104, entityTag);
            instanceBuffer.putInt(slot, 108, instFlags);
            instanceBuffer.putInt(slot, 112, mat.drawnColorArgb());
            instanceBuffer.putInt(slot, 116, pbrPacked);
            instanceBuffer.putInt(slot, 120, emissivePacked);
            instanceBuffer.putInt(slot, 124, pose == null ? 0 : poseSlot * (SLOT_FLOATS / 4) + poses.at(pose) / 4); // 骨の行列の最初の行（0 なら骨で動かない）
        }
        return count;
    }

    private static int clampByte(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }

    private static void quicksort(long[] keys, int[] vals, int lo, int hi) {
        while (lo < hi) {
            if (hi - lo < 16) {
                for (int i = lo + 1; i <= hi; i++) {
                    long k = keys[i];
                    int v = vals[i];
                    int j = i - 1;
                    while (j >= lo && keys[j] > k) {
                        keys[j + 1] = keys[j];
                        vals[j + 1] = vals[j];
                        j--;
                    }
                    keys[j + 1] = k;
                    vals[j + 1] = v;
                }
                return;
            }
            int mid = (lo + hi) >>> 1;
            long pivot = keys[mid];
            int i = lo;
            int j = hi;
            while (i <= j) {
                while (keys[i] < pivot) i++;
                while (keys[j] > pivot) j--;
                if (i <= j) {
                    long tk = keys[i]; keys[i] = keys[j]; keys[j] = tk;
                    int tv = vals[i]; vals[i] = vals[j]; vals[j] = tv;
                    i++;
                    j--;
                }
            }
            if (j - lo < hi - i) {
                if (lo < j) quicksort(keys, vals, lo, j);
                lo = i;
            } else {
                if (i < hi) quicksort(keys, vals, i, hi);
                hi = j;
            }
        }
    }
}
