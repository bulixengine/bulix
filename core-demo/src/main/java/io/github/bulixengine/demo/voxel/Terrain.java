package io.github.bulixengine.demo.voxel;

import static io.github.bulixengine.demo.voxel.Block.*;

/**
 * 地形の決まり: 場所だけで決まるので、どのスレッドで、どの順に作っても同じ世界になる。草原・森・砂漠・雪山と海、洞窟、鉱石、草花、始まりの所の小さな村。
 */
final class Terrain {
    /** 塊の横の大きさ、世界の高さ、水面の高さ。 */
    static final int SIZE = 16, HEIGHT = 80, SEA = 30;
    /** 村の地面の高さ（いちばん上の土の 1 つ上）と、平らにする半径。 */
    static final int VILLAGE = SEA + 4;
    private static final int FLAT = 16, SLOPE = 20;
    private static final int PLAINS = 0, FOREST = 1, DESERT = 2, MOUNTAIN = 3;

    private Terrain() {}

    /** 塊の中の位置（{@code x}・{@code z} は 0〜15）。 */
    static int at(int x, int y, int z) { return (x * SIZE + z) * HEIGHT + y; }

    // ------------------------------------------------------------------ 雑音

    static int hash(int x, int y, int z, int seed) {
        int h = x * 0x27d4eb2d ^ y * 0x2545f491 ^ z * 0x165667b1 ^ seed * 0x9e3779b9;
        h = (h ^ h >>> 15) * 0x85ebca6b;
        h = (h ^ h >>> 13) * 0xc2b2ae35;
        return (h ^ h >>> 16) & 0x7fffffff;
    }

    private static double corner(int x, int y, int z, int seed) { return (hash(x, y, z, seed) & 0xFFFF) / 65535.0; }

    private static double smooth(double t) { return t * t * (3 - 2 * t); }

    private static double mix(double a, double b, double t) { return a + (b - a) * t; }

    static double noise(double x, double z, int seed) {
        int ix = (int) Math.floor(x), iz = (int) Math.floor(z);
        double fx = smooth(x - ix), fz = smooth(z - iz);
        return mix(mix(corner(ix, 0, iz, seed), corner(ix + 1, 0, iz, seed), fx), mix(corner(ix, 0, iz + 1, seed), corner(ix + 1, 0, iz + 1, seed), fx), fz);
    }

    private static double noise(double x, double y, double z, int seed) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y), iz = (int) Math.floor(z);
        double fx = smooth(x - ix), fy = smooth(y - iy), fz = smooth(z - iz);
        double low = mix(mix(corner(ix, iy, iz, seed), corner(ix + 1, iy, iz, seed), fx), mix(corner(ix, iy, iz + 1, seed), corner(ix + 1, iy, iz + 1, seed), fx), fz);
        double high = mix(mix(corner(ix, iy + 1, iz, seed), corner(ix + 1, iy + 1, iz, seed), fx),
                mix(corner(ix, iy + 1, iz + 1, seed), corner(ix + 1, iy + 1, iz + 1, seed), fx), fz);
        return mix(low, high, fy);
    }

    // ------------------------------------------------------------------ 地表

    /** 山らしさ（0〜1）。 */
    private static double peak(int x, int z) { return smooth(Math.clamp((noise(x / 130.0, z / 130.0, 21) - 0.52) * 4, 0, 1)); }

    private static double village(int x, int z) { return 1 - smooth(Math.clamp((Math.hypot(x, z) - FLAT) / SLOPE, 0, 1)); }

    /** 地面の高さ（いちばん上の土のブロックの 1 つ上）。 */
    static int height(int x, int z) {
        double rolling = noise(x / 72.0, z / 72.0, 1) * 17 + noise(x / 27.0, z / 27.0, 2) * 7 + noise(x / 11.0, z / 11.0, 3) * 2.5;
        double peak = peak(x, z), ridge = 1 - Math.abs(noise(x / 48.0, z / 48.0, 4) * 2 - 1);
        double h = SEA - 9 + rolling + peak * (8 + ridge * 26);
        return Math.clamp((int) mix(h, VILLAGE, village(x, z)), 4, HEIGHT - 10);
    }

    private static int biome(int x, int z) {
        if (Math.hypot(x, z) < FLAT + 6) return PLAINS;
        if (peak(x, z) > 0.45) return MOUNTAIN;
        double warm = noise(x / 150.0, z / 150.0, 31), wet = noise(x / 90.0, z / 90.0, 32);
        return warm > 0.62 && Math.hypot(x, z) > 110 ? DESERT : wet > 0.5 ? FOREST : PLAINS;
    }

    /** 塊 {@code (cx, cz)} のブロックを作る（{@link #at} の順）。 */
    static byte[] generate(int cx, int cz) {
        byte[] out = new byte[SIZE * SIZE * HEIGHT];
        for (int px = 0; px < SIZE; px++) for (int pz = 0; pz < SIZE; pz++) column(cx * SIZE + px, cz * SIZE + pz, out, at(px, 0, pz));
        for (int tx = -3; tx < SIZE + 3; tx++) for (int tz = -3; tz < SIZE + 3; tz++) tree(cx * SIZE + tx, cz * SIZE + tz, tx, tz, out); // 隣の塊に立つ木の葉も届く
        if (cx >= -2 && cx <= 1 && cz >= -2 && cz <= 1) {
            for (int px = 0; px < SIZE; px++) for (int pz = 0; pz < SIZE; pz++) for (int y = 0; y < 8; y++) {
                int kind = building(cx * SIZE + px, y, cz * SIZE + pz);
                if (kind >= 0) out[at(px, VILLAGE - 1 + y, pz)] = (byte) kind;
            }
        }
        return out;
    }

    private static void column(int x, int z, byte[] out, int at) {
        int top = height(x, z), biome = biome(x, z);
        boolean beach = top <= SEA + 1, snowy = biome == MOUNTAIN && top > SEA + 22 + hash(x, 0, z, 5) % 3;
        boolean rock = biome == MOUNTAIN && !snowy && Math.abs(height(x + 1, z) - height(x - 1, z)) + Math.abs(height(x, z + 1) - height(x, z - 1)) > 3;
        int skin = beach || biome == DESERT ? SAND : snowy ? SNOW : rock ? STONE : GRASS, under = skin == SAND ? SAND : rock ? STONE : DIRT;
        for (int y = 0; y < top; y++) {
            int kind = y == 0 || y < 3 && hash(x, y, z, 6) % 3 >= y ? BEDROCK : y == top - 1 ? skin : y >= top - 4 ? under : skin == SAND && y >= top - 8 ? SANDSTONE : ore(x, y, z);
            if (kind != BEDROCK && cave(x, y, z, top)) kind = AIR;
            out[at + y] = (byte) kind;
        }
        for (int y = top; y < SEA; y++) out[at + y] = WATER;
        if (top < SEA && hash(x / 5, 0, z / 5, 8) % 3 == 0) out[at + top - 1] = GRAVEL;
        if (out[at + top - 1] == GRASS && top > SEA) {
            int r = hash(x, 0, z, 9) % 100;
            boolean meadow = noise(x / 9.0, z / 9.0, 33) > 0.55;
            if (r < (meadow ? 20 : 4)) out[at + top] = (byte) (meadow && r < 3 ? POPPY : meadow && r < 6 ? DANDELION : TALL_GRASS);
        } else if (biome == DESERT && top > SEA + 1 && hash(x, 0, z, 10) % 190 == 0) {
            for (int y = 0; y < 2 + hash(x, 1, z, 10) % 2; y++) out[at + top + y] = CACTUS;
        }
    }

    private static int ore(int x, int y, int z) {
        int vein = hash(x >> 1, y >> 1, z >> 1, 11) % 1000, grain = hash(x, y, z, 12) % 4;
        if (grain == 0) return STONE;
        return vein < 9 ? COAL_ORE : vein < 15 && y < SEA + 6 ? IRON_ORE : vein < 18 && y < 14 ? DIAMOND_ORE : vein > 990 ? GRAVEL : STONE;
    }

    /** 2 つの雑音の境目が交わる細長い穴。海の底と村の下には開けない。 */
    private static boolean cave(int x, int y, int z, int top) {
        if (y > top - 6 && (top <= SEA + 2 || Math.hypot(x, z) < FLAT + 10)) return false;
        double a = noise(x / 19.0, y / 12.0, z / 19.0, 41) - 0.5;
        if (Math.abs(a) > 0.075) return false;
        return Math.abs(noise(x / 19.0, y / 12.0, z / 19.0, 42) - 0.5) < 0.075;
    }

    // ------------------------------------------------------------------ 木と村

    private static void tree(int x, int z, int px, int pz, byte[] out) {
        int roll = hash(x, 0, z, 7);
        if (roll % 34 != 0) return; // どの土地でも、ここで残った所だけを調べる
        int biome = biome(x, z);
        if (biome == DESERT || Math.hypot(x, z) < FLAT + 2 || roll / 34 % (biome == FOREST ? 2 : biome == MOUNTAIN ? 7 : 14) != 0) return;
        int foot = height(x, z);
        if (foot <= SEA + 1 || foot > SEA + 24 || cave(x, foot - 1, z, foot)) return;
        boolean birch = roll / 700 % 4 == 0;
        int trunk = (birch ? 5 : 4) + roll / 3000 % 3;
        for (int y = trunk - 2; y <= trunk + 1; y++) {
            int r = y < trunk ? 2 : 1;
            for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                boolean edge = Math.abs(dx) == r && Math.abs(dz) == r;
                if (edge && (y == trunk + 1 || hash(x + dx, y, z + dz, 13) % 2 == 0)) continue;
                put(out, px + dx, foot + y, pz + dz, birch ? BIRCH_LEAF : LEAF);
            }
        }
        for (int y = 0; y < trunk; y++) put(out, px, foot + y, pz, birch ? BIRCH : LOG);
        put(out, px, foot - 1, pz, DIRT);
    }

    private static void put(byte[] out, int px, int y, int pz, int kind) {
        if (px >= 0 && pz >= 0 && px < SIZE && pz < SIZE && y < HEIGHT) out[at(px, y, pz)] = (byte) kind;
    }

    /** 村の建物と道のブロック（{@code y} は地面のブロックを 0 とする高さ。建物の外なら -1）。 */
    private static int building(int x, int y, int z) {
        if (x >= 6 && x <= 12 && z >= -11 && z <= -5) return house(x - 6, y, z + 11);
        if (x >= -11 && x <= -7 && z >= -9 && z <= -5) return well(x + 11, y, z + 9);
        boolean road = Math.abs(x) <= 1 && z >= -9 && z <= 12 || z >= -1 && z <= 0 && x >= -9 && x <= 9 || x == 9 && z > -5 && z < 0;
        if (y == 0 && road) return hash(x, 0, z, 14) % 3 == 0 ? COBBLE : GRAVEL;
        if (y >= 1 && y <= 7 && road) return AIR;
        boolean post = x == 3 && (z == 3 || z == 14) || x == -3 && z == 9 || x == 4 && z == -7;
        return post && y >= 1 && y <= 3 ? y == 3 ? TORCH : LOG : -1;
    }

    /** 7 × 7 の家（丸石の土台・原木の柱・板の壁・レンガの段々の屋根）。 */
    private static int house(int x, int y, int z) {
        boolean edge = x == 0 || x == 6 || z == 0 || z == 6, post = (x == 0 || x == 6) && (z == 0 || z == 6);
        if (y == 0) return edge ? COBBLE : PLANK;
        if (y >= 5) {
            int in = y - 5;
            return z >= in && z <= 6 - in ? z == in || z == 6 - in ? BRICK : x == 0 || x == 6 ? PLANK : in == 0 && x == 3 && z == 3 ? GLOWSTONE : AIR : AIR;
        }
        if (post) return LOG;
        if (z == 6 && x == 3 && y <= 2) return AIR;
        if (edge) return y == 1 ? COBBLE : y <= 3 && (z == 3 || z != 6 && x == 3 || z == 6 && (x == 1 || x == 5)) ? GLASS : PLANK;
        return z == 1 && x <= 2 && y <= 2 ? BOOKSHELF : AIR;
    }

    private static int well(int x, int y, int z) {
        boolean rim = x == 0 || x == 4 || z == 0 || z == 4, post = (x == 1 || x == 3) && (z == 1 || z == 3);
        if (rim) return y == 0 ? COBBLE : AIR;
        if (y == 4) return STONE_BRICK;
        if (post) return y <= 1 ? STONE_BRICK : y < 4 ? LOG : AIR;
        return x == 2 && z == 2 ? y == 0 ? WATER : AIR : y <= 1 ? STONE_BRICK : AIR;
    }
}
