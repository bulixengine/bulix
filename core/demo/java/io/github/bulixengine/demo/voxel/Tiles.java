package io.github.bulixengine.demo.voxel;

import io.github.bulixengine.extension.scene3d.TextureAtlas;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

/** 16 × 16 のドット絵。全て計算で描く（画像のファイルは持たない）。持ち物の絵（{@link #icon}）は同じ絵から組んだ PNG。 */
final class Tiles {
    static final int SIZE = 16, CRACKS = 8;
    private static final List<String> NAMES = List.of("grass_top", "grass_side", "dirt", "stone", "sand", "log", "log_top", "leaf", "plank", "torch", "water",
            "cobble", "gravel", "coal_ore", "iron_ore", "diamond_ore", "bedrock", "sandstone", "sandstone_top", "snow", "snow_side", "birch", "birch_top",
            "birch_leaf", "glass", "brick", "tall_grass", "poppy", "dandelion", "cactus", "cactus_top", "glowstone", "stone_brick", "bookshelf", "tnt",
            "tnt_top", "coal", "iron", "diamond", "pig", "pig_face", "wool", "sheep_face", "cow", "cow_face", "hoof", "chicken", "chicken_face", "white", "skin", "meat",
            "crack0", "crack1", "crack2", "crack3", "crack4", "crack5", "crack6", "crack7");

    private Tiles() {}

    static int id(String name) {
        int i = NAMES.indexOf(name);
        if (i < 0) throw new IllegalArgumentException(name);
        return i;
    }

    /** 全ての絵を {@link #id} の順に入れた画像。 */
    static TextureAtlas atlas() {
        TextureAtlas atlas = new TextureAtlas(SIZE, NAMES.size(), 2);
        for (String name : NAMES) atlas.add(tile(name));
        return atlas;
    }

    static int[] tile(int id) { return tile(NAMES.get(id)); }

    static int[] tile(String name) { return new Painter(name).paint(name); }

    /** 1 枚の絵を描く筆（絵の名前で決まる乱数を使うので、いつ描いても同じ）。 */
    private static final class Painter {
        final int[] px = new int[SIZE * SIZE];
        final Random random;

        Painter(String name) { random = new Random(name.startsWith("crack") ? 11 : name.hashCode() * 31L + 7); }

        int[] paint(String name) {
            switch (name) {
                case "grass_top" -> speckle(0x79A84A, 0x6C9A40, 0x86B655, 0x5F8C38);
                case "dirt" -> speckle(0x8A6245, 0x795338, 0x9A7152, 0x6B4830);
                case "grass_side" -> { base("dirt"); fringe(0x79A84A, 0x6C9A40, 0x5F8C38); }
                case "snow" -> speckle(0xF4F8FC, 0xEAF1F8, 0xFFFFFF, 0xF4F8FC);
                case "snow_side" -> { base("dirt"); fringe(0xF4F8FC, 0xEAF1F8, 0xDCE6F0); }
                case "stone" -> stone();
                case "bedrock" -> speckle(0x555555, 0x2E2E2E, 0x7A7A7A, 0x3E3E3E);
                case "gravel" -> cells(34, 0x6E6966, 0x8A8581, 0x817B77, 0x938D89, 0x7C746E);
                case "cobble" -> cells(15, 0x4C4C4C, 0x8C8C8C, 0x7B7B7B, 0x9C9C9C, 0x848484);
                case "sand" -> speckle(0xDDD2A0, 0xD3C791, 0xE6DCAF, 0xCDC08A);
                case "sandstone_top" -> speckle(0xD9CC9A, 0xD3C590, 0xDFD3A4, 0xD9CC9A);
                case "sandstone" -> { base("sandstone_top"); for (int y : new int[] {3, 4, 10, 15}) row(y, 0xB9A872); row(9, 0xE8DEB4); row(5, 0xE8DEB4); }
                case "log" -> bark(0x6B5233, 0x594329, 0x7B6140, 0x4A3722);
                case "log_top" -> rings(0xB8945F, 0x9C7A4B, 0x5D4629);
                case "birch" -> { speckle(0xE2E0D8, 0xD6D3C9, 0xEDEBE4, 0xE2E0D8); for (int k = 0; k < 9; k++) dash(random.nextInt(16), random.nextInt(16), 2 + random.nextInt(4), 0x3A3632); }
                case "birch_top" -> rings(0xD6C49A, 0xBDAA7E, 0xD8D5CB);
                case "leaf" -> leaves(0x4C8A33, 0x3E7429, 0x5E9E40, 0x315E20);
                case "birch_leaf" -> leaves(0x76A04A, 0x65903E, 0x8AB45A, 0x537A32);
                case "plank" -> planks();
                case "coal_ore" -> ore(0x2B2B2B, 0x3F3F3F);
                case "iron_ore" -> ore(0xD8AF93, 0xBE8E6E);
                case "diamond_ore" -> ore(0x5DECE4, 0xA8FBF6);
                case "water" -> { speckle(0x3E6FD0, 0x3868C8, 0x4678DA, 0x3E6FD0); for (int k = 0; k < 5; k++) dash(random.nextInt(16), random.nextInt(16), 5, 0x4C7FE0); }
                case "glass" -> glass();
                case "brick" -> bricks(4, 8, 0x9C4F3C, 0xAB5A45, 0x8D4433, 0xB4A79C);
                case "stone_brick" -> bricks(8, 16, 0x7E7E7E, 0x878787, 0x757575, 0x565656);
                case "glowstone" -> cells(12, 0x9A6A33, 0xF6D27A, 0xFFE9A6, 0xDDA650, 0xFFF4CE);
                case "bookshelf" -> books();
                case "tnt" -> { fill(0xC8402F); for (int x = 0; x < 16; x += 4) for (int y = 0; y < 16; y++) set(x, y, 0x9C2C20); for (int y = 5; y < 11; y++) row(y, 0xE9E4DC); letters(); }
                case "tnt_top" -> { fill(0xC8402F); for (int x = 2; x < 16; x += 4) for (int y = 2; y < 16; y += 4) { set(x, y, 0x3B3733); set(x + 1, y, 0xDAD4CA); } }
                case "tall_grass" -> { for (int k = 0; k < 13; k++) blade(1 + random.nextInt(14), 5 + random.nextInt(9), k % 3 == 0 ? 0x8CBB57 : k % 3 == 1 ? 0x6C9A40 : 0x5A8534); }
                case "poppy" -> flower(0xD5281E, 0xA81A14, 0x2A1310);
                case "dandelion" -> flower(0xFBE03C, 0xE8B91E, 0xF6A821);
                case "cactus" -> { fill(0x3F7F2E); for (int x = 1; x < 16; x += 3) for (int y = 0; y < 16; y++) set(x, y, y % 4 == x % 4 ? 0xD9DBC0 : 0x2F6623); }
                case "cactus_top" -> { rings(0x5B9A44, 0x4C8838, 0x2F6623); }
                case "torch" -> { for (int y = 6; y < 16; y++) { set(7, y, 0x8A6A3E); set(8, y, 0x6B5030); } set(7, 6, 0xFFE27A); set(8, 6, 0xFFD050); set(7, 7, 0xFFFFFF); set(8, 7, 0xFFB43C); }
                case "coal" -> lump(0x2A2A2A, 0x444444, 0x161616);
                case "iron" -> lump(0xD8AF93, 0xF0D2BC, 0xA87C60);
                case "diamond" -> gem();
                case "pig" -> speckle(0xF0A5A2, 0xE99895, 0xF4B1AE, 0xF0A5A2);
                case "pig_face" -> { base("pig"); eyes(6, 2, 12); box(5, 8, 11, 12, 0xE07F7C); set(6, 10, 0x8A3F3D); set(9, 10, 0x8A3F3D); }
                case "wool" -> speckle(0xECECE8, 0xDEDEDA, 0xF8F8F5, 0xD2D2CE);
                case "sheep_face" -> { base("wool"); box(3, 3, 13, 14, 0xC9A58C); eyes(6, 4, 10); box(6, 11, 10, 13, 0xB08070); }
                case "cow" -> { speckle(0x4A3527, 0x3F2C20, 0x553E2E, 0x4A3527); for (int k = 0; k < 3; k++) blob(random.nextInt(16), random.nextInt(16), 3, 0xE4E0DA); }
                case "cow_face" -> { speckle(0x4A3527, 0x3F2C20, 0x553E2E, 0x4A3527); box(6, 0, 10, 7, 0xE4E0DA); eyes(5, 2, 12); box(4, 10, 12, 16, 0xD9B8A6); set(5, 12, 0x5A4036); set(10, 12, 0x5A4036); }
                case "hoof" -> { speckle(0xB98E76, 0xA97E67, 0xC49A82, 0xB98E76); for (int y = 13; y < 16; y++) row(y, 0x4A3A30); }
                case "chicken" -> speckle(0xF6F6F2, 0xEAEAE4, 0xFFFFFF, 0xF6F6F2);
                case "chicken_face" -> { base("chicken"); eyes(5, 2, 12); box(4, 7, 12, 11, 0xEFB03A); box(6, 11, 10, 15, 0xC8302A); }
                case "skin" -> speckle(0xC68E6A, 0xBE8562, 0xCF9874, 0xC68E6A);
                case "meat" -> { blob(8, 8, 5, 0x9E3B34); blob(7, 7, 4, 0xE0736A); blob(9, 9, 1, 0xF6D8CE); dash(4, 7, 4, 0xF6D8CE); }
                case "white" -> fill(0xFFFFFF);
                default -> crack(name.charAt(5) - '0');
            }
            return px;
        }

        void set(int x, int y, int rgb) { px[(y & 15) * 16 + (x & 15)] = 0xFF000000 | rgb; }

        void fill(int rgb) { Arrays.fill(px, 0xFF000000 | rgb); }

        void row(int y, int rgb) { for (int x = 0; x < 16; x++) set(x, y, rgb); }

        void box(int x0, int y0, int x1, int y1, int rgb) { for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) set(x, y, rgb); }

        void base(String tile) { System.arraycopy(tile(tile), 0, px, 0, px.length); }

        void speckle(int main, int dark, int light, int spot) {
            for (int i = 0; i < 256; i++) {
                int r = random.nextInt(10);
                px[i] = 0xFF000000 | (r < 5 ? main : r < 7 ? dark : r < 9 ? light : spot);
            }
        }

        void fringe(int main, int dark, int edge) {
            for (int x = 0; x < 16; x++) {
                int deep = 3 + random.nextInt(3);
                for (int y = 0; y < deep; y++) set(x, y, y == deep - 1 ? edge : random.nextInt(3) == 0 ? dark : main);
            }
        }

        void stone() {
            speckle(0x7F7F7F, 0x7A7A7A, 0x868686, 0x7F7F7F);
            for (int k = 0; k < 11; k++) dash(random.nextInt(16), random.nextInt(16), 3 + random.nextInt(4), k % 2 == 0 ? 0x6E6E6E : 0x8F8F8F);
        }

        void dash(int x, int y, int length, int rgb) { for (int k = 0; k < length; k++) set(x + k, y, rgb); }

        /** 近い種を選ぶ区切り（丸石・砂利）。縁は暗い。 */
        void cells(int count, int gap, int... shades) {
            int[] sx = new int[count], sy = new int[count];
            for (int k = 0; k < count; k++) {
                sx[k] = random.nextInt(16);
                sy[k] = random.nextInt(16);
            }
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                double first = 99, second = 99;
                int near = 0;
                for (int k = 0; k < count; k++) {
                    int dx = Math.abs(x - sx[k]), dy = Math.abs(y - sy[k]);
                    double far = Math.hypot(Math.min(dx, 16 - dx), Math.min(dy, 16 - dy));
                    if (far < first) {
                        second = first;
                        first = far;
                        near = k;
                    } else if (far < second) second = far;
                }
                set(x, y, second - first < 0.75 ? gap : shades[near % shades.length]);
            }
        }

        void bark(int main, int dark, int light, int gap) {
            for (int x = 0; x < 16; x++) {
                int tone = x % 4 == 0 ? gap : x % 4 == 2 ? light : random.nextBoolean() ? main : dark;
                for (int y = 0; y < 16; y++) set(x, y, random.nextInt(6) == 0 ? dark : tone);
            }
        }

        void rings(int main, int dark, int rim) {
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                int r = (int) Math.max(Math.abs(x - 7.5), Math.abs(y - 7.5));
                set(x, y, r == 7 ? rim : r % 2 == 0 ? main : dark);
            }
        }

        void leaves(int main, int dark, int light, int deep) {
            speckle(main, dark, light, deep);
            for (int k = 0; k < 13; k++) px[random.nextInt(256)] = 0;
            for (int k = 0; k < 18; k++) px[random.nextInt(256)] = 0xFF000000 | deep;
        }

        void planks() {
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                boolean seam = y % 4 == 3 || x == (y / 4 % 2 == 0 ? 7 : 15);
                set(x, y, seam ? 0x7C6038 : random.nextInt(5) == 0 ? 0xA5834E : (x * 7 + y / 4 * 5) % 9 < 2 ? 0xBD9A62 : 0xB28F58);
            }
        }

        void ore(int main, int light) {
            base("stone");
            for (int k = 0; k < 6; k++) {
                int x = 1 + random.nextInt(12), y = 1 + random.nextInt(12);
                for (int j = 0; j < 4; j++) set(x + j % 2 + random.nextInt(2), y + j / 2, j == 0 ? light : main);
                set(x + 1, y + 2, 0x5C5C5C);
            }
        }

        void glass() {
            for (int k = 0; k < 16; k++) for (int[] at : new int[][] {{k, 0}, {k, 15}, {0, k}, {15, k}}) set(at[0], at[1], 0xD6EDF4);
            for (int k = 0; k < 4; k++) set(3 + k, 6 - k, 0xFFFFFF);
            for (int k = 0; k < 3; k++) set(10 + k, 12 - k, 0xE8F6FA);
        }

        void bricks(int high, int wide, int main, int light, int dark, int mortar) {
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                int at = x + (y / high % 2) * wide / 2;
                boolean gap = y % high == high - 1 || at % wide == wide - 1;
                set(x, y, gap ? mortar : y % high == 0 ? light : random.nextInt(5) == 0 ? dark : main);
            }
        }

        void books() {
            base("plank");
            int[] covers = {0x9B2F2A, 0x2E5E8C, 0x3C7A3A, 0xC79A3C, 0x6A3D86, 0xD8D0BC};
            for (int shelf = 1; shelf < 16; shelf += 8) for (int x = 1; x < 15; x++) {
                int cover = covers[random.nextInt(covers.length)], high = 5 + random.nextInt(2);
                for (int y = 0; y < 6; y++) set(x, shelf + 5 - y, y < high ? cover : 0x2C2013);
            }
        }

        void letters() {
            for (int k = 0; k < 3; k++) {
                int x = 1 + k * 5;
                if (k == 1) { for (int y = 6; y < 10; y++) { set(x, y, 0x222222); set(x + 3, y, 0x222222); } set(x + 1, 7, 0x222222); set(x + 2, 8, 0x222222); }
                else { for (int j = 0; j < 3; j++) set(x + j, 6, 0x222222); for (int y = 7; y < 10; y++) set(x + 1, y, 0x222222); }
            }
        }

        void blade(int x, int high, int rgb) {
            int lean = random.nextInt(3) - 1;
            for (int y = 0; y < high; y++) {
                int at = x + (y > high / 2 ? lean : 0);
                if (at >= 0 && at < 16) set(at, 15 - y, rgb);
            }
        }

        void flower(int petal, int shade, int heart) {
            for (int y = 8; y < 16; y++) set(8, y, 0x4C8A33);
            set(7, 12, 0x5E9E40);
            set(9, 10, 0x5E9E40);
            box(6, 4, 11, 8, petal);
            box(7, 3, 10, 9, petal);
            for (int x = 7; x < 10; x++) set(x, 8, shade);
            box(8, 5, 9, 7, heart);
        }

        void lump(int main, int light, int dark) {
            blob(8, 9, 5, dark);
            blob(8, 8, 4, main);
            blob(6, 6, 1, light);
            set(10, 9, light);
        }

        void gem() {
            for (int y = 3; y < 14; y++) for (int x = 2; x < 14; x++) {
                boolean in = y < 6 ? x > 7 - y + 1 && x < 8 + y - 1 : x > y - 5 && x < 20 - y;
                if (in) set(x, y, y < 6 ? 0xA8FBF6 : (x + y) % 5 == 0 ? 0xD8FFFC : 0x4FD8D0);
            }
        }

        void blob(int x, int y, int r, int rgb) { for (int dy = -r; dy <= r; dy++) for (int dx = -r; dx <= r; dx++) if (dx * dx + dy * dy <= r * r + 1) set(x + dx, y + dy, rgb); }

        void eyes(int y, int left, int right) {
            for (int[] at : new int[][] {{left, 0xFFFFFF}, {left + 1, 0x1A1A1A}, {right, 0x1A1A1A}, {right + 1, 0xFFFFFF}}) {
                set(at[0], y, at[1]);
                set(at[0], y + 1, at[1]);
            }
        }

        /** 壊れかけのひび（段が進むほど、同じひびが伸びて枝が増える）。 */
        void crack(int stage) {
            for (int line = 0; line < 2 + stage; line++) {
                double x = 8, y = 8, way = line * 2.4 + random.nextDouble();
                int length = 3 + stage;
                for (int k = 0; k < 11; k++) {
                    way += (random.nextDouble() - 0.5) * 1.3;
                    x += Math.cos(way);
                    y += Math.sin(way);
                    if (k < length && x >= 0 && y >= 0 && x < 16 && y < 16) set((int) x, (int) y, 0x1C1C1C);
                }
            }
        }
    }

    // ------------------------------------------------------------------ 持ち物の絵

    /** 種類 {@code kind} の持ち物の絵（{@code <img>} の {@code src}）: 立方体は斜めから見た 3 面、ほかは絵のまま。 */
    static String icon(int kind) {
        Block b = Block.of(kind);
        int side = 32;
        int[] out = new int[side * side];
        boolean cube = b.shape() == Block.Shape.CUBE || b.shape() == Block.Shape.CUTOUT;
        int[] top = tile(NAMES.get(b.top())), wall = tile(NAMES.get(b.side()));
        for (int y = 0; y < side; y++) for (int x = 0; x < side; x++) {
            int argb = 0;
            if (!cube) argb = wall[y / 2 * 16 + x / 2];
            else {
                double px = (x + 0.5 - 16) / 14.5, py = (y + 0.5 - 1) / 7.5; // 上の面はひし形、左右の面は平行四辺形
                double u = (px + py) / 2, v = (py - px) / 2;
                if (u >= 0 && u < 1 && v >= 0 && v < 1) argb = top[(int) (v * 16) * 16 + (int) (u * 16)];
                else if (Math.abs(px) < 1) {
                    double down = (py - 2 + Math.abs(px)) / 2;
                    int column = px < 0 ? (int) ((px + 1) * 16) : (int) (px * 16);
                    if (down >= 0 && down < 1) argb = shade(wall[(int) (down * 16) * 16 + column], px < 0 ? 0.8 : 0.6);
                }
            }
            out[y * side + x] = argb;
        }
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(png(side, side, out));
    }

    /** 体力と満腹の印（{@code fill} は 0 = 空・1 = 半分・2 = 全部）。18 × 18 画素。 */
    static String mark(boolean heart, int fill) {
        String[] shape = heart
                ? new String[] {".xx...xx.", "xoox.xoox", "xooooooox", "xooooooox", ".xooooox.", "..xooox..", "...xox...", "....x....", "........."}
                : new String[] {"....xxx..", "...xoooox", "..xooooox", "..xooooox", "..xoooox.", ".xxxxxx..", "xwx......", "xxwx.....", ".xx......"};
        int[] out = new int[18 * 18];
        for (int i = 0; i < out.length; i++) {
            int x = i % 18 / 2, y = i / 18 / 2;
            char c = shape[y].charAt(x);
            boolean full = fill == 2 || fill == 1 && (heart ? x < 5 : x > 4);
            out[i] = c == '.' ? 0 : c == 'x' ? 0xFF1A0A0A : c == 'w' ? 0xFFE8E0D0 : !full ? 0xFF4A3A3A : heart ? x == 2 && y == 2 ? 0xFFFFD0D0 : 0xFFE02020 : y < 3 && x < 6 ? 0xFFD8925A : 0xFFB0682E;
        }
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(png(18, 18, out));
    }

    private static int shade(int argb, double k) {
        return argb & 0xFF000000 | (int) ((argb >> 16 & 255) * k) << 16 | (int) ((argb >> 8 & 255) * k) << 8 | (int) ((argb & 255) * k);
    }

    private static byte[] png(int w, int h, int[] argb) {
        try {
            ByteArrayOutputStream rows = new ByteArrayOutputStream();
            try (DataOutputStream z = new DataOutputStream(new DeflaterOutputStream(rows))) {
                for (int y = 0; y < h; y++) {
                    z.write(0);
                    for (int x = 0; x < w; x++) z.writeInt(argb[y * w + x] << 8 | argb[y * w + x] >>> 24);
                }
            }
            ByteArrayOutputStream file = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(file);
            out.writeLong(0x89504E470D0A1A0AL);
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            DataOutputStream d = new DataOutputStream(head);
            d.writeInt(w);
            d.writeInt(h);
            d.write(new byte[] {8, 6, 0, 0, 0});
            chunk(out, "IHDR", head.toByteArray());
            chunk(out, "IDAT", rows.toByteArray());
            chunk(out, "IEND", new byte[0]);
            return file.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e); // メモリの上だけなので起きない
        }
    }

    private static void chunk(DataOutputStream out, String type, byte[] body) throws IOException {
        byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(body);
        out.writeInt(body.length);
        out.write(name);
        out.write(body);
        out.writeInt((int) crc.getValue());
    }
}
