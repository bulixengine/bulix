package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.core.scene3d.GeometryPool;
import io.github.bulixengine.core.scene3d.MeshBuffers;
import io.github.bulixengine.core.scene3d.MeshHandle;
import io.github.bulixengine.extension.scene3d.BufferAttribute;
import io.github.bulixengine.extension.scene3d.BufferGeometry;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

/** {@link BufferGeometry} の実装: 固まるまでは入れた値を、固まった後は世界の形の番号だけを持つ（値は聞かれたときに世界から読む）。 */
final class GeometryImpl implements BufferGeometry {
    /** 頂点 1 つの並び（位置 3・法線 3・uv 2・接線 4）の中の始まりと数。 */
    private enum Slot {
        POSITION(0, 3), NORMAL(3, 3), UV(6, 2), TANGENT(8, 4);

        final int at, size;

        Slot(int at, int size) {
            this.at = at;
            this.size = size;
        }

        static Slot of(String name) {
            return switch (name) {
                case "position" -> POSITION;
                case "normal" -> NORMAL;
                case "uv" -> UV;
                case "tangent" -> TANGENT;
                default -> throw new IllegalArgumentException("知らない頂点の値: " + name);
            };
        }
    }

    final GeometryPool owner;
    private Map<Slot, BufferAttribute> attributes = new HashMap<>();
    private int[] index;
    /** 世界の形（固まるまで null）。 */
    private MeshHandle mesh;

    GeometryImpl(GeometryPool owner, MeshHandle mesh) {
        this.owner = owner;
        this.mesh = mesh;
    }

    @Override public boolean isFrozen() { return mesh != null; }

    private void open() {
        if (mesh != null) throw new IllegalStateException("物に使った形は書き換えられない");
    }

    @Override
    public BufferGeometry setAttribute(String name, BufferAttribute attribute) {
        open();
        Slot s = Slot.of(name);
        if (attribute.getItemSize() != s.size) throw new IllegalArgumentException(name + " は " + s.size + " つずつ: " + attribute.getItemSize());
        attributes.put(s, attribute);
        return this;
    }

    @Override
    public BufferAttribute getAttribute(String name) {
        Slot s = Slot.of(name);
        if (mesh == null) return attributes.get(s);
        MeshBuffers all = owner.buffers();
        ByteBuffer v = all.vertices();
        float[] out = new float[mesh.vertexCount() * s.size];
        for (int i = 0; i < mesh.vertexCount(); i++) {
            int from = ((mesh.firstVertex() + i) * GeometryPool.VERTEX_FLOATS + s.at) * Float.BYTES;
            for (int k = 0; k < s.size; k++) out[i * s.size + k] = v.getFloat(from + k * Float.BYTES);
        }
        return new BufferAttribute(out, s.size);
    }

    @Override
    public BufferGeometry setIndex(int... indices) {
        open();
        if (indices.length % 3 != 0) throw new IllegalArgumentException("index は 3 つずつ: " + indices.length);
        index = indices.clone();
        return this;
    }

    @Override
    public int[] getIndex() {
        if (mesh == null) return index == null ? null : index.clone();
        ByteBuffer v = owner.buffers().indices();
        int[] out = new int[mesh.indexCount()];
        for (int i = 0; i < out.length; i++) out[i] = v.getInt((mesh.firstIndex() + i) * GeometryPool.INDEX_STRIDE_BYTES);
        return out;
    }

    /** 世界へ入れて固める（もう入れてあればその番号）。 */
    int register() {
        if (mesh != null) return mesh.meshId();
        BufferAttribute position = attributes.get(Slot.POSITION);
        if (position == null || position.getCount() == 0) throw new IllegalStateException("形に position が無い");
        int n = position.getCount();
        for (Map.Entry<Slot, BufferAttribute> e : attributes.entrySet()) {
            if (e.getValue().getCount() != n) throw new IllegalStateException(e.getKey() + " の頂点の数が position と違う: " + e.getValue().getCount() + " と " + n);
        }
        int[] ix = index;
        if (ix == null) {
            if (n % 3 != 0) throw new IllegalStateException("index の無い形の頂点の数は 3 の倍数: " + n);
            ix = new int[n];
            for (int i = 0; i < n; i++) ix[i] = i;
        }
        if (ix.length == 0) throw new IllegalStateException("形に三角形が無い");
        for (int i : ix) if (i < 0 || i >= n) throw new IllegalStateException("index が頂点の範囲の外: " + i);
        float[] v = new float[n * GeometryPool.VERTEX_FLOATS];
        for (int i = 0; i < n; i++) { // 接線の既定は +X
            v[i * GeometryPool.VERTEX_FLOATS + Slot.TANGENT.at] = 1;
            v[i * GeometryPool.VERTEX_FLOATS + Slot.TANGENT.at + 3] = 1;
        }
        attributes.forEach((s, a) -> {
            for (int i = 0; i < n; i++) for (int k = 0; k < s.size; k++) v[i * GeometryPool.VERTEX_FLOATS + s.at + k] = a.get(i, k);
        });
        if (!attributes.containsKey(Slot.NORMAL)) normals(v, ix);
        mesh = owner.registerMesh(v, ix);
        attributes = null;
        index = null;
        return mesh.meshId();
    }

    /** 面の法線を面積で重み付けて頂点へ足し、長さをそろえる（頂点を共有しない形なら面ごとの法線になる）。 */
    private static void normals(float[] v, int[] index) {
        int stride = GeometryPool.VERTEX_FLOATS, at = Slot.NORMAL.at;
        for (int t = 0; t < index.length; t += 3) {
            int a = index[t] * stride, b = index[t + 1] * stride, c = index[t + 2] * stride;
            float ux = v[b] - v[a], uy = v[b + 1] - v[a + 1], uz = v[b + 2] - v[a + 2];
            float wx = v[c] - v[a], wy = v[c + 1] - v[a + 1], wz = v[c + 2] - v[a + 2];
            float nx = uy * wz - uz * wy, ny = uz * wx - ux * wz, nz = ux * wy - uy * wx;
            for (int p : new int[] {a, b, c}) {
                v[p + at] += nx;
                v[p + at + 1] += ny;
                v[p + at + 2] += nz;
            }
        }
        for (int p = 0; p < v.length; p += stride) {
            float len = (float) Math.sqrt(v[p + at] * v[p + at] + v[p + at + 1] * v[p + at + 1] + v[p + at + 2] * v[p + at + 2]);
            if (len > 0) for (int k = 0; k < 3; k++) v[p + at + k] /= len;
            else v[p + at + 1] = 1; // つぶれた面だけの頂点
        }
    }
}
