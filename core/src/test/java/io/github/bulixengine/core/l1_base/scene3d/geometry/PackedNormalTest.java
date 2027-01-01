package io.github.bulixengine.core.l1_base.scene3d.geometry;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.scene3d.scene_settings.PackedNormal;
import io.github.bulixengine.spi.gpu.description.VertexAttr;
import io.github.bulixengine.spi.gpu.description.VertexLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** BX-405E: 頂点の法線を 4 バイトに詰める形（{@link PackedNormal}）と、詰めた頂点の並び。 */
class PackedNormalTest {
    private final ByteBuffer bytes = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder());

    private float[] through(float x, float y, float z) {
        PackedNormal.write(PackedNormal.pack(x, y, z), bytes, 4);
        float[] out = new float[5];
        PackedNormal.read(bytes, 4, out, 1);
        assertEquals(0f, out[0]);
        assertEquals(0f, out[4]);
        return Arrays.copyOfRange(out, 1, 4);
    }

    /** 2 つの向きの間の角度（度）。 */
    private static double apart(float[] n, double x, double y, double z) {
        double cx = n[1] * z - n[2] * y, cy = n[2] * x - n[0] * z, cz = n[0] * y - n[1] * x;
        return Math.toDegrees(Math.atan2(Math.sqrt(cx * cx + cy * cy + cz * cz), n[0] * x + n[1] * y + n[2] * z));
    }

    @Test
    void directionsAlongTheAxesDoNotChange() {
        for (int axis = 0; axis < 3; axis++) for (float side : new float[] {1, -1, 0.001f, -700}) {
            float[] n = new float[3], want = new float[3];
            n[axis] = side;
            want[axis] = Math.signum(side);
            float[] got = through(n[0], n[1], n[2]);
            for (int k = 0; k < 3; k++) assertEquals(want[k], got[k] + 0f, "軸 " + axis + " の " + side + ": " + Arrays.toString(got));
        }
    }

    @Test
    void everyDirectionStaysWithinTheStatedAngle() {
        Random r = new Random(13);
        double worst = 0;
        for (int i = 0; i < 200_000; i++) {
            // 半分は、折り返しの継ぎ目（z = 0 と、x か y が 0 の所）の近く
            double x = r.nextGaussian(), y = r.nextGaussian(), z = r.nextGaussian(), thin = Math.pow(10, -r.nextInt(8));
            if (i % 6 == 1) z *= thin;
            if (i % 6 == 3) x *= thin;
            if (i % 6 == 5) y *= thin;
            double size = Math.pow(10, r.nextInt(9) - 4);
            float fx = (float) (x * size), fy = (float) (y * size), fz = (float) (z * size);
            float[] n = through(fx, fy, fz);
            assertEquals(1, Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]), 1e-6);
            worst = Math.max(worst, apart(n, fx, fy, fz));
        }
        assertTrue(worst < 0.004, "最も大きいずれ " + worst + " 度");
    }

    @Test
    void aNormalWithoutALengthPointsUpAndHugeOnesWork() {
        assertArrayEquals(new float[] {0, 1, 0}, through(0, 0, 0));
        assertArrayEquals(new float[] {0, 1, 0}, through(-0f, -0f, -0f));
        assertTrue(apart(through(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE), 1, 1, -1) < 0.004);
        assertTrue(apart(through(Float.MIN_VALUE, 0, -Float.MIN_VALUE), 1, 0, -1) < 0.004);
    }

    /** 同じ向きが続くときは詰め直さない: 前の頂点と 1 つの成分だけが違う向きも、書き換えた形の始めの頂点も、自分の向きになる。 */
    @Test
    void everyVertexKeepsItsOwnNormal() {
        GeometryPool pool = new GeometryPool();
        Random r = new Random(4);
        int id = pool.register(MeshShapes.box(1, 1, 1)).meshId(), n = 600;
        for (int round = 0; round < 5; round++) {
            float[] normal = new float[n * 3];
            if (round > 0) normal[r.nextInt(3)] = round % 2 == 0 ? 1 : -1; // 1 回目は、始めの頂点の向きに長さが無い
            for (int v = 1; v < n; v++) {
                System.arraycopy(normal, v * 3 - 3, normal, v * 3, 3);
                if (v % 3 != 0) normal[v * 3 + r.nextInt(3)] = r.nextInt(3) - 1;
            }
            pool.replace(id, new MeshSource(new float[n * 3], normal, null, null, 4, null, null, n, n));
            MeshHandle h = pool.meshOrNull(id);
            float[] got = new float[3];
            for (int v = 0; v < n; v++) {
                PackedNormal.read(h.vertices().data(), h.vertexAt(v) + MeshHandle.NORMAL_AT, got, 0);
                float x = normal[v * 3], y = normal[v * 3 + 1], z = normal[v * 3 + 2];
                if (x == 0 && y == 0 && z == 0) y = 1; // 長さの無い向きは上向き
                assertTrue(apart(got, x, y, z) < 0.004, round + " 回目の頂点 " + v + ": " + Arrays.toString(got) + "、入れた向き " + x + ", " + y + ", " + z);
            }
        }
    }

    /** 書く側（{@link GeometryPool}）と、描画器へ渡す並びが同じ。隙間なく 32 バイトに収まる。 */
    @Test
    void theStoredVertexIsTheOneTheDevicesRead() {
        VertexLayout layout = VertexLayout.SCENE3D;
        assertEquals(32, layout.strideBytes());
        assertEquals(layout.strideBytes(), GeometryPool.VERTEX_STRIDE_BYTES);
        assertArrayEquals(new int[] {0, MeshHandle.NORMAL_AT, MeshHandle.UV_AT, MeshHandle.COLOR_AT, MeshHandle.LIGHT_AT},
                Arrays.stream(layout.attrs()).mapToInt(VertexAttr::offsetBytes).toArray());
        int end = 0;
        for (VertexAttr a : layout.attrs()) {
            assertEquals(end, a.offsetBytes(), a.name());
            end += a.components() * a.format().bytesPerComponent;
        }
        assertEquals(layout.strideBytes() - 2, end, "残りは空きの 2 バイトだけ");
    }
}
