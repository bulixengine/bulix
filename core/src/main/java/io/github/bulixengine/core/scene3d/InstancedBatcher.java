package io.github.bulixengine.core.scene3d;

import io.github.bulixengine.core.kernel.gpu.PersistentVramBuffer;
import io.github.bulixengine.platform.gpu.BlendOp;

import java.util.Arrays;

/**
 * フラスタムカリング、プリミティブソート、128B/インスタンスの TBO パッキング、
 * 同じメッシュと描き方（{@link MaterialDesc#drawsWith}）ごとのバッチ化を行う。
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
    /** 画像が計算の値の事前乗算（文書の部分木を貼った板。{@link Texture3D#premultipliedTexel}）。 */
    public static final int FLAG_PREMULTIPLIED = 1 << 4;

    /** 主ライトの影を受ける。 */
    public static final int FLAG_RECEIVES_SHADOW = 1 << 5;
    /** 霧を掛けない。 */
    public static final int FLAG_NO_FOG = 1 << 6;
    /** 描いた色を足す・掛ける（霧で 0・1 へ寄せる）。 */
    public static final int FLAG_ADDITIVE = 1 << 7, FLAG_MULTIPLY = 1 << 8;
    /** 光る色にも頂点の色を掛ける。 */
    public static final int FLAG_EMISSIVE_VERTEX_COLORS = 1 << 9;
    /** 画像に縮小した段がある。 */
    public static final int FLAG_MIPMAPS = 1 << 10;
    /** 頂点の光で {@link MaterialDesc#lightMap} を引く。 */
    public static final int FLAG_LIGHT_MAP = 1 << 11;

    private final PoseSlots poses = new PoseSlots();
    /** 骨の姿勢を置いた最初のスロット（{@link #writePoses}）。 */
    private int poseSlot;
    private long[] sortKeys = new long[256];
    private int[] sortNodes = new int[256];
    private final float[] normal = new float[9];

    /**
     * 写し {@code s} の描きうるノードを、カメラ {@code camera}（描画の側の作業用。描く範囲の縦横比を入れたもの）でカリングし、
     * 描く順（{@link #orderKey}）に並べて、まとめ描きに分ける。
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
            sortKeys[visible] = orderKey(camera, s, i);
            sortNodes[visible] = i;
            visible++;
            float[] pose = s.pose(i);
            if (pose != null) poses.add(pose);
        }

        sort(sortKeys, sortNodes, visible);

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
                if (s.meshId(node) != meshId || !s.material(node).drawsWith(look)) break;
                j++;
            }
            plan.addBatch(meshId, i, j - i, look);
            i = j;
        }
    }

    /**
     * ノード {@code i} を描く順の鍵（小さい方が先。CPU の描画器も同じ鍵で並べる。同じ奥行きに重なる面は、後に描いた物が見える）。組
     * （{@link MaterialDesc#order}）の順で、透けない組の中は（両面・メッシュ・材質）の順（状態の切り替えを減らす）、透ける組は奥のものほど小さい
     * （負でない float のビットは大きさの順）。下位は番号。
     */
    public static long orderKey(CameraSpec camera, Scene3DSnapshot s, int i) {
        MaterialDesc mat = s.material(i);
        long group = (long) mat.order() << 60;
        if (mat.blended()) return group | (0x7FFFFFFFL - (Float.floatToIntBits(s.sortDepth(camera, i)) & 0x7FFFFFFFL)) << 28 | i & 0xFFFFFFFL;
        return group | (mat.doubleSided() ? 1L : 0L) << 59 | ((long) s.meshId(i) & 0x7FFFFFFL) << 32 | mat.materialId() & 0xFFFFFFFFL;
    }

    /** {@code nodes} の先頭 {@code count} 個を {@code keys}（{@link #orderKey}）の小さい順に並べる（鍵も一緒に並べ替わる）。 */
    public static void sort(long[] keys, int[] nodes, int count) { if (count > 1) quicksort(keys, nodes, 0, count - 1); }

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

            s.writePlacement(id, instanceBuffer, slot, normal); // Texel 0..6.x: ワールドの行列（64B）と法線の行列（36B）

            // Texel 6.yza & Texel 7: マテリアル・タグ・パック属性 (28B)
            int entityTag = s.entityTag(id);
            MaterialDesc mat = s.material(id);
            int instFlags = flags(mat) | (s.receivesShadow(id) ? FLAG_RECEIVES_SHADOW : 0);
            float[] pose = s.pose(id);

            int metalByte = clampByte(mat.metallic() * 255.0f);
            int roughByte = clampByte(mat.roughness() * 255.0f);
            int pbrPacked = (metalByte & 0xFF)
                    | ((roughByte & 0xFF) << 8)
                    | ((mat.blended() ? BlendMode3D.TRANSPARENT : mat.blendMode()).code() << 16)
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

    private static int flags(MaterialDesc mat) {
        Texture3D map = mat.baseColorMap();
        BlendOp blend = mat.blend();
        return (mat.doubleSided() ? FLAG_DOUBLE_SIDED : 0) | (mat.unlit() ? FLAG_UNLIT : 0) | (mat.mapRepeat() ? FLAG_REPEAT : 0) | (mat.fog() ? 0 : FLAG_NO_FOG)
                | (map == null ? 0 : FLAG_TEXTURED | (map.panel() != null ? FLAG_PREMULTIPLIED : 0) | (map.levels() > 1 ? FLAG_MIPMAPS : 0))
                | (blend == BlendOp.ADDITIVE ? FLAG_ADDITIVE : blend == BlendOp.MULTIPLY ? FLAG_MULTIPLY : 0)
                | (mat.emissiveVertexColors() ? FLAG_EMISSIVE_VERTEX_COLORS : 0) | (mat.lightMap() == null ? 0 : FLAG_LIGHT_MAP);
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
