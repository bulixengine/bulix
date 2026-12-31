package io.github.bulixengine.demo.scene3d;

import io.github.bulixengine.extension.scene3d.BufferAttribute;
import io.github.bulixengine.extension.scene3d.BufferGeometry;
import io.github.bulixengine.extension.scene3d.DirectionalLight;
import io.github.bulixengine.extension.scene3d.Mesh;
import io.github.bulixengine.extension.scene3d.OrthographicCamera;
import io.github.bulixengine.extension.scene3d.PerspectiveCamera;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.TextureAtlas;
import io.github.bulixengine.extension.scene3d.TextureFilter;
import io.github.bulixengine.extension.scene3d.ToneMapping;
import io.github.bulixengine.extension.scene3d.Viewport3D;

/**
 * ブロックの地形 1 チャンク（BX-213I の口の見本）: 絵はアトラス 1 枚、面の陰は頂点の色、日光と松明は頂点の光。ブロックを叩くと壊れ、同じ配列を
 * 書き直して {@link BufferGeometry#update(int, int)} で取り込む。
 */
final class ChunkDemo {
    private static final int SIZE = 12, HEIGHT = 6, MAX_FACES = SIZE * SIZE * HEIGHT * 3;
    private static final int AIR = 0, GRASS = 1, DIRT = 2, STONE = 3, LEAF = 4, TORCH = 5;
    /** 面の向き（dx, dy, dz）と、面の左下・右・上（ブロックの角からの位置）、面の明るさ。 */
    private static final int[][] FACES = {
            {0, 1, 0, 0, 1, 1, 1, 0, 0, 0, 0, -1, 100}, {0, -1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 50},
            {0, 0, 1, 0, 0, 1, 1, 0, 0, 0, 1, 0, 80}, {0, 0, -1, 1, 0, 0, -1, 0, 0, 0, 1, 0, 80},
            {1, 0, 0, 1, 0, 1, 0, 0, -1, 0, 1, 0, 65}, {-1, 0, 0, 0, 0, 0, 0, 0, 1, 0, 1, 0, 65}};

    private final int[][][] blocks = new int[SIZE][HEIGHT][SIZE];
    private final float[] position = new float[MAX_FACES * 12], uv = new float[MAX_FACES * 8], color = new float[MAX_FACES * 12], light = new float[MAX_FACES * 8];
    private final int[] index = new int[MAX_FACES * 6];
    /** 面 → ブロック（当たった三角形の番号から引く）。 */
    private final int[] owner = new int[MAX_FACES];
    private final TextureAtlas atlas = new TextureAtlas(16, 5, 2);
    private final BufferGeometry chunk;
    private int faces;

    static void build(Scene scene, Viewport3D view, Viewport3D map) { new ChunkDemo(scene, view, map); }

    private ChunkDemo(Scene scene, Viewport3D view, Viewport3D map) {
        for (int kind = GRASS; kind <= TORCH; kind++) atlas.add(tile(kind));
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                int top = 1 + (int) Math.round(1.3 + Math.sin(x * 0.7) + Math.cos(z * 0.6));
                for (int y = 0; y < top; y++) blocks[x][y][z] = y == top - 1 ? GRASS : y == 0 ? STONE : DIRT;
            }
        }
        for (int x = 7; x < 10; x++) for (int z = 2; z < 5; z++) for (int y = 4; y < 6; y++) blocks[x][y][z] = LEAF;
        blocks[3][4][8] = TORCH;

        scene.setBackground(0xFF8FB8DE);
        scene.setFog(0x8FB8DE, 16, 45);
        view.setToneMapping(ToneMapping.ACES);
        map.setToneMapping(ToneMapping.ACES);
        scene.setBlockLight(0xFFA040, 1.6);
        view.setOrbitControls(true);
        PerspectiveCamera camera = scene.createPerspectiveCamera(42, 0.1, 100);
        camera.setPosition(-9, 10, 13);
        camera.lookAt(0, 1.5, 0);
        view.setCamera(camera);
        OrthographicCamera above = scene.createOrthographicCamera(SIZE + 1, 0.1, 100);
        above.setPosition(0, 15, 0.01);
        above.lookAt(0, 0, 0);
        map.setCamera(above);
        DirectionalLight sun = scene.createDirectionalLight(0xFFF4E0, 1);
        sun.setDirection(0.9, -1, 0.1);
        sun.setCastShadow(true);
        scene.add(sun);
        scene.add(scene.createAmbientLight(0xB0C8E8, 0.7));

        chunk = scene.createBufferGeometry()
                .setAttribute("position", new BufferAttribute(position, 3)).setAttribute("uv", new BufferAttribute(uv, 2))
                .setAttribute("color", new BufferAttribute(color, 3)).setAttribute("light", new BufferAttribute(light, 2)).setIndex(index);
        rebuild();
        Mesh ground = scene.createMesh(chunk, scene.createMaterial().setRoughness(1).setAlphaTest(0.5)
                .setMap(atlas.createTexture(scene).withFilter(TextureFilter.NEAREST)));
        ground.setPosition(-SIZE / 2.0, 0, -SIZE / 2.0);
        ground.addEventListener("click", e -> {
            int b = owner[e.getIntersection().faceIndex() / 2];
            blocks[b / (HEIGHT * SIZE)][b / SIZE % HEIGHT][b % SIZE] = AIR;
            rebuild();
        });
        scene.add(ground);
        Mesh water = scene.createMesh(scene.createPlaneGeometry(SIZE, SIZE),
                scene.createMaterial().setColor(0x2858B0).setRoughness(0.2).setTransparent(true).setOpacity(0.6));
        water.setPosition(0, 1.6, 0);
        scene.add(water);
    }

    private int at(int x, int y, int z) {
        return x < 0 || y < 0 || z < 0 || x >= SIZE || y >= HEIGHT || z >= SIZE ? AIR : blocks[x][y][z];
    }

    private static boolean opaque(int kind) { return kind == GRASS || kind == DIRT || kind == STONE; }

    /** 空に面したブロックの面を配列へ書き直して取り込む。 */
    private void rebuild() {
        faces = 0;
        for (int x = 0; x < SIZE; x++) for (int y = 0; y < HEIGHT; y++) for (int z = 0; z < SIZE; z++) {
            int kind = blocks[x][y][z];
            if (kind == AIR) continue;
            for (int[] f : FACES) if (!opaque(at(x + f[0], y + f[1], z + f[2])) && faces < MAX_FACES) face(x, y, z, kind, f);
        }
        chunk.update(faces * 4, faces * 6);
    }

    private void face(int x, int y, int z, int kind, int[] f) {
        int v = faces * 4, i = faces * 6;
        float sky = 1;
        for (int up = y + f[1] + 1; up < HEIGHT; up++) if (at(x + f[0], up, z + f[2]) != AIR) sky = 0.35f;
        for (int c = 0; c < 4; c++, v++) {
            int right = c == 1 || c == 2 ? 1 : 0, up = c >= 2 ? 1 : 0;
            position[v * 3] = x + f[3] + f[6] * right + f[9] * up;
            position[v * 3 + 1] = y + f[4] + f[7] * right + f[10] * up;
            position[v * 3 + 2] = z + f[5] + f[8] * right + f[11] * up;
            uv[v * 2] = atlas.u(kind - 1, right);
            uv[v * 2 + 1] = atlas.v(kind - 1, 1 - up);
            for (int k = 0; k < 3; k++) color[v * 3 + k] = f[12] / 100f;
            double torch = Math.hypot(Math.hypot(position[v * 3] - 3.5, position[v * 3 + 1] - 4.5), position[v * 3 + 2] - 8.5);
            light[v * 2] = sky;
            light[v * 2 + 1] = kind == TORCH ? 1 : blocks[3][4][8] == TORCH ? (float) Math.max(0, 1 - torch / 5) : 0;
        }
        v -= 4;
        int[] corners = {0, 1, 2, 0, 2, 3};
        for (int k = 0; k < 6; k++) index[i + k] = v + corners[k];
        owner[faces++] = (x * HEIGHT + y) * SIZE + z;
    }

    /** 16×16 のドット絵（葉は穴あき、松明は細い棒）。 */
    private static int[] tile(int kind) {
        int[] base = {0x5FA03C, 0x86603F, 0x8A8A8A, 0x3C8030, 0xFFD070};
        int[] out = new int[256];
        for (int i = 0; i < 256; i++) {
            int x = i % 16, y = i / 16, noise = (x * 73 ^ y * 151 ^ x * y * 31) % 7 * 5 - 15;
            boolean hole = kind == LEAF && (x * 5 + y * 7 + x * y) % 5 == 0 || kind == TORCH && (x < 6 || x > 9 || y < 4);
            int rgb = 0;
            for (int s = 16; s >= 0; s -= 8) rgb |= Math.clamp((base[kind - 1] >> s & 0xFF) + noise, 0, 255) << s;
            out[i] = hole ? 0 : 0xFF000000 | rgb;
        }
        return out;
    }
}
