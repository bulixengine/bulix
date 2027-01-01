package io.github.bulixengine.demo.voxel;

import io.github.bulixengine.api.scene3d.material.BufferAttribute;
import io.github.bulixengine.api.scene3d.material.BufferGeometry;
import java.util.Arrays;

/**
 * 形を組む作業用の配列（四角の面を 1 枚ずつ足す）。塊では、組むスレッドが書き、論理の側が {@link #commit} で形へ取り込んだら使い回す（同時に
 * 1 つの仕事だけが持つ）。
 */
final class ChunkMesh {
    private float[] position = {}, normal = {}, uv = {}, color = {}, light = {};
    private int[] index = {};
    private int faces;

    void clear() { faces = 0; }

    int faces() { return faces; }

    /** 面を 1 枚足して、その最初の頂点の番号を返す（4 頂点は反時計回り。{@link #vertex} で入れる）。{@code flip} なら三角形の分け目をもう一方の対角にする。 */
    int face(boolean flip) {
        int v = faces * 4, i = faces * 6;
        if (v + 4 > position.length / 3) grow(Math.max(64, faces * 2));
        int first = flip ? 1 : 0;
        index[i] = v + first;
        index[i + 1] = v + first + 1;
        index[i + 2] = v + (first + 2) % 4;
        index[i + 3] = v + first;
        index[i + 4] = v + (first + 2) % 4;
        index[i + 5] = v + (first + 3) % 4;
        faces++;
        return v;
    }

    private void grow(int to) {
        position = Arrays.copyOf(position, to * 12);
        normal = Arrays.copyOf(normal, to * 12);
        uv = Arrays.copyOf(uv, to * 8);
        color = Arrays.copyOf(color, to * 16);
        light = Arrays.copyOf(light, to * 8);
        index = Arrays.copyOf(index, to * 6);
    }

    void vertex(int v, double x, double y, double z, float nx, float ny, float nz, float u, float w, float shade, float sky, float torch) {
        position[v * 3] = (float) x;
        position[v * 3 + 1] = (float) y;
        position[v * 3 + 2] = (float) z;
        normal[v * 3] = nx;
        normal[v * 3 + 1] = ny;
        normal[v * 3 + 2] = nz;
        uv[v * 2] = u;
        uv[v * 2 + 1] = w;
        tint(v, shade, shade, shade, 1);
        light[v * 2] = sky;
        light[v * 2 + 1] = torch;
    }

    /** 頂点の色（sRGB）と不透明さ。 */
    void tint(int v, float r, float g, float b, float a) {
        color[v * 4] = r;
        color[v * 4 + 1] = g;
        color[v * 4 + 2] = b;
        color[v * 4 + 3] = a;
    }

    /** 中身の印（同じ形なら同じ値。空なら 0）。 */
    long print() {
        long h = faces;
        for (int i = 0; i < faces * 12; i++) h = h * 0x100000001B3L ^ Float.floatToRawIntBits(position[i]);
        for (int i = 0; i < faces * 8; i++) h = (h * 0x100000001B3L ^ Float.floatToRawIntBits(uv[i])) * 31 + Float.floatToRawIntBits(light[i]);
        for (int i = 0; i < faces * 16; i++) h = h * 0x100000001B3L ^ Float.floatToRawIntBits(color[i]);
        return h;
    }

    /** 組んだ形を {@code to} へ取り込む（論理の側。戻れば配列は次の仕事に使ってよい）。 */
    void commit(BufferGeometry to) {
        if (position.length == 0) grow(1);
        to.setAttribute("position", new BufferAttribute(position, 3)).setAttribute("normal", new BufferAttribute(normal, 3))
                .setAttribute("uv", new BufferAttribute(uv, 2)).setAttribute("color", new BufferAttribute(color, 4))
                .setAttribute("light", new BufferAttribute(light, 2)).setIndex(index);
        to.update(faces * 4, faces * 6);
    }
}
