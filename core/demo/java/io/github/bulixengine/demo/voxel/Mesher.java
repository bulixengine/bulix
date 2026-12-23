package io.github.bulixengine.demo.voxel;

import static io.github.bulixengine.demo.voxel.Terrain.HEIGHT;
import static io.github.bulixengine.demo.voxel.Terrain.SIZE;

import io.github.bulixengine.extension.scene3d.TextureAtlas;
import java.util.Arrays;

/**
 * 塊 1 つの形の組み立て。まわり 8 個の塊まで含めた区画（48 × 48）に空の光とブロックの光を 1 段ずつ広げ（15 段で消えるので、この広さで正確）、
 * 真ん中の塊の見える面を、頂点ごとに隣の 4 マスの光と角の陰をならして出す。作業用の配列を持つので、同時に 1 つの仕事だけが使う。
 */
final class Mesher {
    private static final int WIDE = SIZE * 3, FULL = 15;
    /** 区画の中の隣（{@code ±x, ±z, ±y}）への位置の差。 */
    private static final int DX = WIDE * HEIGHT, DZ = HEIGHT;
    /** 面の向き、面の左下（ブロックの角から）・右・上、面の明るさ（百分率）。 */
    private static final int[][] FACES = {
            {0, 1, 0, 0, 1, 1, 1, 0, 0, 0, 0, -1, 100}, {0, -1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 62},
            {0, 0, 1, 0, 0, 1, 1, 0, 0, 0, 1, 0, 88}, {0, 0, -1, 1, 0, 0, -1, 0, 0, 0, 1, 0, 88},
            {1, 0, 0, 1, 0, 1, 0, 0, -1, 0, 1, 0, 76}, {-1, 0, 0, 0, 0, 0, 0, 0, 1, 0, 1, 0, 76}};
    private static final float[] CORNER = {0.55f, 0.72f, 0.87f, 1f};
    /** 光の段の明るさ（線形）。真っ暗な所にも、形が分かるだけ残す。 */
    private static final float[] LEVEL = new float[FULL + 1];

    static {
        for (int i = 0; i <= FULL; i++) LEVEL[i] = (float) (0.05 + 0.95 * Math.pow(0.8, FULL - i));
    }

    /** 地面・空の光の届かない洞窟の面・水。 */
    final ChunkMesh ground = new ChunkMesh(), deep = new ChunkMesh(), water = new ChunkMesh();

    private final byte[] blocks = new byte[WIDE * WIDE * HEIGHT], sky = new byte[blocks.length], glow = new byte[blocks.length];
    private int[] queue = new int[1 << 16];
    private int tail;
    private final float[] skies = new float[4], glows = new float[4], shades = new float[4];

    /** @param around 真ん中（番号 4）とまわりの塊のブロック（{@code (dx + 1) * 3 + dz + 1} の順。読むだけ） */
    void build(byte[][] around, TextureAtlas atlas) {
        ground.clear();
        deep.clear();
        water.clear();
        for (int c = 0; c < 9; c++) for (int x = 0; x < SIZE; x++) {
            System.arraycopy(around[c], x * SIZE * HEIGHT, blocks, at(c / 3 * SIZE + x, 0, c % 3 * SIZE), SIZE * HEIGHT);
        }
        lightSky();
        lightBlocks();
        for (int x = SIZE; x < 2 * SIZE; x++) for (int z = SIZE; z < 2 * SIZE; z++) for (int y = 0, i = at(x, 0, z); y < HEIGHT; y++, i++) {
            if (blocks[i] != Block.AIR) block(i, x, y, z, atlas);
        }
    }

    private static int at(int x, int y, int z) { return (x * WIDE + z) * HEIGHT + y; }

    // ------------------------------------------------------------------ 光

    /** 光がこのマスへ入るときに減る段（不透明なら届かない）。 */
    private static int dim(int kind) {
        return switch (Block.of(kind).shape()) {
            case CUBE -> FULL;
            case LIQUID -> 2;
            case CUTOUT -> kind == Block.GLASS ? 1 : 2;
            default -> 1;
        };
    }

    private void push(int i) {
        if (tail == queue.length) queue = Arrays.copyOf(queue, tail * 2);
        queue[tail++] = i;
    }

    private void lightSky() {
        Arrays.fill(sky, (byte) 0);
        tail = 0;
        for (int x = 0; x < WIDE; x++) for (int z = 0; z < WIDE; z++) {
            int base = at(x, 0, z), level = FULL;
            for (int y = HEIGHT - 1; y >= 0 && level > 0; y--) { // 真上からの光は、空気では減らない
                int kind = blocks[base + y];
                if (kind != Block.AIR) level -= Block.of(kind).shape() == Block.Shape.CROSS || Block.of(kind).shape() == Block.Shape.STICK || kind == Block.GLASS ? 0 : dim(kind);
                if (level > 0) sky[base + y] = (byte) level;
            }
        }
        for (int x = 1; x < WIDE - 1; x++) for (int z = 1; z < WIDE - 1; z++) for (int y = 0, i = at(x, 0, z); y < HEIGHT; y++, i++) {
            int here = sky[i] - 1;
            if (here > 0 && (sky[i - DX] < here || sky[i + DX] < here || sky[i - DZ] < here || sky[i + DZ] < here)) push(i);
        }
        spread(sky);
    }

    private void lightBlocks() {
        Arrays.fill(glow, (byte) 0);
        tail = 0;
        for (int i = 0; i < blocks.length; i++) {
            int level = blocks[i] == Block.AIR ? 0 : Block.of(blocks[i]).glow();
            if (level == 0) continue;
            glow[i] = (byte) level;
            push(i);
        }
        spread(glow);
    }

    private void spread(byte[] light) {
        for (int head = 0; head < tail; head++) {
            int i = queue[head], y = i % HEIGHT, z = i / HEIGHT % WIDE, x = i / HEIGHT / WIDE;
            if (x > 0) reach(light, i, i - DX);
            if (x < WIDE - 1) reach(light, i, i + DX);
            if (z > 0) reach(light, i, i - DZ);
            if (z < WIDE - 1) reach(light, i, i + DZ);
            if (y > 0) reach(light, i, i - 1);
            if (y < HEIGHT - 1) reach(light, i, i + 1);
        }
    }

    private void reach(byte[] light, int from, int to) {
        int level = light[from] - 1;
        if (light[to] >= level) return;
        level = light[from] - dim(blocks[to]);
        if (light[to] >= level) return;
        light[to] = (byte) level;
        push(to);
    }

    // ------------------------------------------------------------------ 面

    private void block(int i, int x, int y, int z, TextureAtlas atlas) {
        int kind = blocks[i];
        Block b = Block.of(kind);
        double px = x - SIZE, pz = z - SIZE;
        switch (b.shape()) {
            case CROSS -> cross(i, px, y, pz, b.side(), atlas);
            case STICK -> stick(i, px, y, pz, b.side(), atlas);
            default -> {
                for (int f = 0; f < 6; f++) {
                    int[] way = FACES[f];
                    if (y + way[1] < 0) continue;
                    boolean open = y + way[1] >= HEIGHT;
                    int j = i + way[0] * DX + way[1] + way[2] * DZ, next = open ? Block.AIR : blocks[j];
                    if (Block.opaque(next) || b.shape() == Block.Shape.LIQUID && next == kind) continue;
                    if (next == kind && (kind == Block.GLASS || way[0] + way[1] + way[2] < 0)) continue; // 葉どうしの間は、1 つの向きだけ
                    face(i, px, y, pz, kind, b, way, open, atlas);
                }
            }
        }
    }

    private void face(int i, double x, int y, double z, int kind, Block b, int[] way, boolean open, TextureAtlas atlas) {
        int j = open ? i : i + way[0] * DX + way[1] + way[2] * DZ;
        int right = way[6] * DX + way[7] + way[8] * DZ, up = way[9] * DX + way[10] + way[11] * DZ;
        boolean dark = true;
        for (int c = 0; c < 4; c++) {
            int r = c == 1 || c == 2 ? right : -right, u = c >= 2 ? up : -up;
            boolean top = open || y + (way[10] != 0 ? c >= 2 ? 1 : -1 : way[1]) >= HEIGHT || way[10] != 0 && c < 2 && y == 0;
            corner(c, j, top ? 0 : r, top ? 0 : u);
            dark &= skies[c] <= LEVEL[0];
        }
        boolean liquid = b.shape() == Block.Shape.LIQUID;
        ChunkMesh out = liquid ? water : dark ? deep : ground;
        int v = out.face(shades[0] + shades[2] < shades[1] + shades[3]), tile = way[1] > 0 ? b.top() : way[1] < 0 ? b.bottom() : b.side();
        double drop = liquid && y + 1 < HEIGHT && blocks[i + 1] != kind ? 0.12 : 0;
        for (int c = 0; c < 4; c++) {
            int r = c == 1 || c == 2 ? 1 : 0, u = c >= 2 ? 1 : 0;
            double py = y + way[4] + way[7] * r + way[10] * u;
            if (py > y) py -= drop;
            out.vertex(v + c, x + way[3] + way[6] * r + way[9] * u, py, z + way[5] + way[8] * r + way[11] * u, way[0], way[1], way[2],
                    atlas.u(tile, r), atlas.v(tile, 1 - u), liquid ? 1 : shades[c] * way[12] / 100f, skies[c], glows[c]);
        }
    }

    /** 面の前のマス {@code j} と、角へ向かう隣（{@code r}・{@code u}・斜め）の光をならし、ふさがっている数で角を暗くする。 */
    private void corner(int c, int j, int r, int u) {
        boolean side = Block.opaque(blocks[j + r]), over = Block.opaque(blocks[j + u]), far = Block.opaque(blocks[j + r + u]);
        float s = LEVEL[sky[j]], g = glowOf(j);
        int n = 1;
        if (!side) { s += LEVEL[sky[j + r]]; g += glowOf(j + r); n++; }
        if (!over) { s += LEVEL[sky[j + u]]; g += glowOf(j + u); n++; }
        if (!far && !(side && over)) { s += LEVEL[sky[j + r + u]]; g += glowOf(j + r + u); n++; }
        skies[c] = s / n;
        glows[c] = g / n;
        shades[c] = CORNER[side && over ? 0 : 3 - (side ? 1 : 0) - (over ? 1 : 0) - (far ? 1 : 0)];
    }

    private float glowOf(int i) { return glow[i] == 0 ? 0 : LEVEL[glow[i]]; }

    /** 草花: 交わる 2 枚の板を両側から。場所ごとに少しずらす。 */
    private void cross(int i, double x, int y, double z, int tile, TextureAtlas atlas) {
        int roll = Terrain.hash(i, 0, 0, 51);
        double sx = x + 0.5 + (roll % 5 - 2) * 0.06, sz = z + 0.5 + (roll / 5 % 5 - 2) * 0.06, r = 0.42;
        for (int side = 0; side < 4; side++) {
            double ax = side % 2 == 0 ? -r : r, az = side < 2 ? -r : r;
            quad(ground, sx + ax, sz + az, sx - ax, sz - az, y, 1, 0, 1, tile, atlas, LEVEL[sky[i]], glowOf(i));
        }
    }

    private void stick(int i, double x, int y, double z, int tile, TextureAtlas atlas) {
        double r = 1 / 16.0, high = 10 / 16.0;
        double[][] ring = {{-r, r}, {r, r}, {r, -r}, {-r, -r}};
        for (int k = 0; k < 4; k++) {
            double[] a = ring[k], b = ring[(k + 1) % 4];
            quad(ground, x + 0.5 + a[0], z + 0.5 + a[1], x + 0.5 + b[0], z + 0.5 + b[1], y, high, 7 / 16.0, 9 / 16.0, tile, atlas, LEVEL[sky[i]], 1);
        }
        int v = ground.face(false);
        for (int k = 0; k < 4; k++) {
            ground.vertex(v + k, x + 0.5 + ring[k][0], y + high, z + 0.5 + ring[k][1], 0, 1, 0, atlas.u(tile, k == 1 || k == 2 ? 9 / 16.0 : 7 / 16.0),
                    atlas.v(tile, k >= 2 ? 6 / 16.0 : 8 / 16.0), 1, LEVEL[sky[i]], 1);
        }
    }

    /** 縦の板 1 枚（左下 → 右下 → 右上 → 左上）。法線は上向き（草は地面と同じ明るさにする）。 */
    private static void quad(ChunkMesh out, double ax, double az, double bx, double bz, int y, double high, double u0, double u1, int tile, TextureAtlas atlas, float sky, float torch) {
        int v = out.face(false);
        for (int c = 0; c < 4; c++) {
            boolean right = c == 1 || c == 2, up = c >= 2;
            out.vertex(v + c, right ? bx : ax, y + (up ? high : 0), right ? bz : az, 0, 1, 0, atlas.u(tile, right ? u1 : u0), atlas.v(tile, up ? 1 - high : 1), 1, sky, torch);
        }
    }
}
