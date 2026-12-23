package io.github.bulixengine.demo.voxel;

import io.github.bulixengine.extension.scene3d.BufferGeometry;
import io.github.bulixengine.extension.scene3d.Material;
import io.github.bulixengine.extension.scene3d.Mesh;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.TextureAtlas;
import java.util.HashMap;
import java.util.Map;

/** 地形と同じ絵で作る小さな形: 手に持つ・落ちているブロックと品物、動物の体。論理の側だけが使う。 */
final class Models {
    /** 箱の面（{@link #box} の絵の順）: 上・下・前（+z）・後ろ・右（+x）・左。値は向き・左下の角・右・上・明るさ。 */
    private static final int[][] FACES = {
            {0, 1, 0, 0, 1, 1, 1, 0, 0, 0, 0, -1, 100}, {0, -1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 62}, {0, 0, 1, 0, 0, 1, 1, 0, 0, 0, 1, 0, 88},
            {0, 0, -1, 1, 0, 0, -1, 0, 0, 0, 1, 0, 88}, {1, 0, 0, 1, 0, 1, 0, 0, -1, 0, 1, 0, 76}, {-1, 0, 0, 0, 0, 0, 0, 0, 1, 0, 1, 0, 76}};

    final Scene scene;
    final TextureAtlas atlas;
    private final ChunkMesh work = new ChunkMesh();
    private final Map<Integer, BufferGeometry> items = new HashMap<>();

    Models(Scene scene, TextureAtlas atlas) {
        this.scene = scene;
        this.atlas = atlas;
    }

    /** 1 辺 1 の、真ん中が原点の形（立方体。草花と品物は絵の画素を 1/16 の厚さに押し出した板）。 */
    BufferGeometry item(int kind) {
        return items.computeIfAbsent(kind, k -> {
            Block b = Block.of(k);
            work.clear();
            if (b.shape() == Block.Shape.CUBE || b.shape() == Block.Shape.CUTOUT) add(-0.5, -0.5, -0.5, 0.5, 0.5, 0.5, b.top(), b.bottom(), b.side(), b.side(), b.side(), b.side());
            else thick(b.side());
            return shape();
        });
    }

    /** 箱 {@code (x0, y0, z0)}〜{@code (x1, y1, z1)} の形。絵は {@link #FACES} の順に 6 枚か、全ての面に 1 枚。 */
    BufferGeometry box(double x0, double y0, double z0, double x1, double y1, double z1, int... tiles) {
        work.clear();
        add(x0, y0, z0, x1, y1, z1, tiles);
        return shape();
    }

    Mesh mesh(BufferGeometry shape, Material look, double x, double y, double z) {
        Mesh m = scene.createMesh(shape, look);
        m.setPosition(x, y, z);
        return m;
    }

    private BufferGeometry shape() {
        BufferGeometry out = scene.createBufferGeometry();
        work.commit(out);
        return out;
    }

    private void add(double x0, double y0, double z0, double x1, double y1, double z1, int... tiles) {
        for (int f = 0; f < 6; f++) face(f, x0, y0, z0, x1, y1, z1, tiles[tiles.length == 1 ? 0 : f], 0, 0, 1, 1);
    }

    /** 絵の要らない箱を {@code to} へ足す。 */
    void append(ChunkMesh to, double[] lo, double[] hi) {
        for (int f = 0; f < 6; f++) face(to, f, lo[0], lo[1], lo[2], hi[0], hi[1], hi[2], 0, 0, 0, 1, 1);
    }

    private void face(int f, double x0, double y0, double z0, double x1, double y1, double z1, int tile, double u0, double v0, double u1, double v1) {
        face(work, f, x0, y0, z0, x1, y1, z1, tile, u0, v0, u1, v1);
    }

    private void face(ChunkMesh to, int f, double x0, double y0, double z0, double x1, double y1, double z1, int tile, double u0, double v0, double u1, double v1) {
        int[] way = FACES[f];
        int v = to.face(false);
        for (int c = 0; c < 4; c++) {
            int r = c == 1 || c == 2 ? 1 : 0, u = c >= 2 ? 1 : 0;
            to.vertex(v + c, mix(x0, x1, way[3] + way[6] * r + way[9] * u), mix(y0, y1, way[4] + way[7] * r + way[10] * u),
                    mix(z0, z1, way[5] + way[8] * r + way[11] * u), way[0], way[1], way[2], atlas.u(tile, r == 0 ? u0 : u1), atlas.v(tile, u == 0 ? v1 : v0),
                    way[12] / 100f, 1, 0);
        }
    }

    private static double mix(double a, double b, int t) { return t == 0 ? a : b; }

    private void thick(int tile) {
        int[] px = Tiles.tile(tile);
        double t = 1 / 32.0;
        face(2, -0.5, -0.5, -t, 0.5, 0.5, t, tile, 0, 0, 1, 1);
        face(3, -0.5, -0.5, -t, 0.5, 0.5, t, tile, 1, 0, 0, 1);
        for (int i = 0; i < 256; i++) {
            if (px[i] == 0) continue;
            int x = i % 16, y = i / 16;
            double u = (x + 0.5) / 16, v = (y + 0.5) / 16, x0 = x / 16.0 - 0.5, y0 = 0.5 - (y + 1) / 16.0; // 縁の色はその画素の色
            if (y == 0 || px[i - 16] == 0) face(0, x0, y0, -t, x0 + 1 / 16.0, y0 + 1 / 16.0, t, tile, u, v, u, v);
            if (y == 15 || px[i + 16] == 0) face(1, x0, y0, -t, x0 + 1 / 16.0, y0 + 1 / 16.0, t, tile, u, v, u, v);
            if (x == 15 || px[i + 1] == 0) face(4, x0, y0, -t, x0 + 1 / 16.0, y0 + 1 / 16.0, t, tile, u, v, u, v);
            if (x == 0 || px[i - 1] == 0) face(5, x0, y0, -t, x0 + 1 / 16.0, y0 + 1 / 16.0, t, tile, u, v, u, v);
        }
    }
}
