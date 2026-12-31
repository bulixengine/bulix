package io.github.bulixengine.core.l1_base.scene3d.geometry;

/**
 * 1 つの形の中身（{@link GeometryPool} が写し取る。配列は呼び手のもので、呼び出しの間だけ読む）。頭から {@code vertexCount} 個の頂点と
 * {@code indexCount} 個の添字を使う。{@code position} のほかは null でよい。
 *
 * @param position  xyz
 * @param normal    xyz（無ければ面から求める）
 * @param uv        画像の座標（無ければ 0）
 * @param color     sRGB の赤・緑・青（{@code colorSize} が 4 なら不透明さも。無ければ白）
 * @param light     空の光・ブロックの光の届く割合（無ければ 1・0）
 * @param index     3 つずつの三角形（無ければ頂点を 3 つずつ順に使う）
 * @param joint     頂点を動かす骨の番号（骨組みの中の番号。4 つずつ。無ければ骨で動かない）
 * @param weight    その重み（4 つずつ。合計が 1 になるようにそろえる）
 */
public record MeshSource(float[] position, float[] normal, float[] uv, float[] color, int colorSize, float[] light, int[] index,
                         int vertexCount, int indexCount, float[] joint, float[] weight) {

    /** 骨で動かない形。 */
    public MeshSource(float[] position, float[] normal, float[] uv, float[] color, int colorSize, float[] light, int[] index,
                      int vertexCount, int indexCount) {
        this(position, normal, uv, color, colorSize, light, index, vertexCount, indexCount, null, null);
    }

    /** 配列を全部使う、色と光の無い形。 */
    static MeshSource of(float[] position, float[] normal, float[] uv, int[] index) {
        return new MeshSource(position, normal, uv, null, 3, null, index, position.length / 3, index.length);
    }

    /** {@code i} 番目の添字。 */
    int at(int i) { return index == null ? i : index[i]; }

    /** 数と範囲を確かめる（世界を変える前に呼ぶ）。 */
    public void check() {
        if (vertexCount < 0 || indexCount < 0 || indexCount % 3 != 0) {
            throw new IllegalArgumentException("vertices " + vertexCount + ", indices " + indexCount);
        }
        room(position, 3, "position");
        if (normal != null) room(normal, 3, "normal");
        if (uv != null) room(uv, 2, "uv");
        if (color != null) room(color, colorSize, "color");
        if (light != null) room(light, 2, "light");
        checkSkin();
        if (index != null && index.length < indexCount) throw new IllegalArgumentException("index: " + index.length + " < " + indexCount);
        for (int i = 0; i < indexCount; i++) {
            int v = at(i);
            if (v < 0 || v >= vertexCount) throw new IllegalArgumentException("Index out of vertex range [0," + vertexCount + "): " + v);
        }
    }

    private void checkSkin() {
        if (joint == null && weight == null) return;
        if (joint == null || weight == null) throw new IllegalArgumentException("skinIndex and skinWeight go together");
        room(joint, 4, "skinIndex");
        room(weight, 4, "skinWeight");
        for (int i = 0, n = vertexCount * 4; i < n; i++) {
            if (!(joint[i] >= 0f && joint[i] < SkinRange.MAX_JOINTS) || joint[i] != (int) joint[i]) throw new IllegalArgumentException("skinIndex: " + joint[i]);
            if (weight[i] < 0f) throw new IllegalArgumentException("skinWeight: " + weight[i]);
        }
    }

    private void room(float[] values, int size, String what) {
        if (values.length < (long) vertexCount * size) throw new IllegalArgumentException(what + ": " + values.length + " < " + vertexCount + " * " + size);
        float sum = 0f; // 有限でない値が 1 つでもあれば 0 にならない
        for (int i = 0, n = vertexCount * size; i < n; i++) sum += values[i] * 0f;
        if (sum != 0f) throw new IllegalArgumentException(what + " has a value that is not finite");
    }

    /** 面の法線を面積で重み付けて頂点へ足し、長さをそろえて {@code out} へ書く（頂点を共有しない形なら面ごとの法線になる）。 */
    void normalsInto(float[] out) {
        java.util.Arrays.fill(out, 0, vertexCount * 3, 0f);
        float[] p = position;
        for (int t = 0; t < indexCount; t += 3) {
            int a = at(t) * 3, b = at(t + 1) * 3, c = at(t + 2) * 3;
            float ux = p[b] - p[a], uy = p[b + 1] - p[a + 1], uz = p[b + 2] - p[a + 2];
            float wx = p[c] - p[a], wy = p[c + 1] - p[a + 1], wz = p[c + 2] - p[a + 2];
            float nx = uy * wz - uz * wy, ny = uz * wx - ux * wz, nz = ux * wy - uy * wx;
            for (int k = 0; k < 3; k++) {
                int o = k == 0 ? a : k == 1 ? b : c;
                out[o] += nx;
                out[o + 1] += ny;
                out[o + 2] += nz;
            }
        }
        for (int o = 0, n = vertexCount * 3; o < n; o += 3) {
            float len = (float) Math.sqrt(out[o] * out[o] + out[o + 1] * out[o + 1] + out[o + 2] * out[o + 2]);
            if (len > 1e-20f) {
                out[o] /= len;
                out[o + 1] /= len;
                out[o + 2] /= len;
            } else { // つぶれた面だけの頂点
                out[o] = 0f;
                out[o + 1] = 1f;
                out[o + 2] = 0f;
            }
        }
    }
}
