package io.github.bulixengine.test_support.renderer_checks;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.BlendMode3D;
import io.github.bulixengine.core.l1_base.scene3d.material.MaterialDesc;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshSource;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.material.Texture3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.ToneMap3D;
import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import java.util.function.Supplier;

/**
 * 3D の画素一致の試験が描くシーン（GL の試験は {@code :core}、Vulkan の試験は {@code :core-vulkan}〔Java 25〕にあり、同じシーンを
 * ソフトウェアと比べる。計画書 §3.8 BX-259 ⑤）。
 */
public final class Scene3DSamples {
    private Scene3DSamples() { }

    /** 回転した立方体と、非一様に伸ばして回した金属球（X3-2 の基本のシーン）。 */
    public static ViewportState parity() {
        Scene3DWorld w = new Scene3DWorld(1);
        ViewportState v = TestScenes.of(w);
        w.clearColorArgb(0xFF182230);
        v.camera().lookAt(0, 0, 4.2f, 0, 0, 0, 0, 1, 0);
        v.camera().setPerspective((float) Math.toRadians(45), 1f, 0.1f, 50f);
        MeshHandle cube = w.geometry().createBox(1.5f, 1.5f, 1.5f);
        MaterialDesc amber = w.materials().register(0xFFF5A623, 0.1f, 0.45f, 0, 0f, null, false, false);
        int c = w.arena().allocateNode();
        w.arena().setRotationEulerRadians(c, 0.35f, 0.65f, 0.15f);
        w.arena().setMesh(c, cube.meshId());
        w.arena().setMaterial(c, amber.materialId());
        MeshHandle sphere = w.geometry().createSphere(0.5f, 16, 24);
        MaterialDesc steel = w.materials().register(0xFF8899AA, 0.9f, 0.3f, 0, 0f, null, false, false);
        int s = w.arena().allocateNode();
        w.arena().setPosition(s, 1.2f, -0.9f, 0.6f);
        // 非一様スケール + 回転: 法線は逆行列の転置で変換しないと陰影がずれる（InstancedBatcher の法線行列の回帰）
        w.arena().setScale(s, 1.6f, 0.7f, 1f);
        w.arena().setRotationEulerRadians(s, 0.4f, 0f, 0.5f);
        w.arena().setMesh(s, sphere.meshId());
        w.arena().setMaterial(s, steel.materialId());
        return v;
    }

    /** {@link #parity} に発光する球を足して Bloom を有効にしたシーン。 */
    public static ViewportState bloomParity() {
        ViewportState v = parity();
        Scene3DWorld w = v.world();
        MeshHandle lamp = w.geometry().createSphere(0.35f, 24, 32);
        MaterialDesc glow = w.materials().register(0xFF202020, 0f, 0.6f, 0xFFB040, 3f, null, false, false);
        int n = w.arena().allocateNode();
        w.arena().setPosition(n, -1.2f, 0.8f, 0.8f);
        w.arena().setMesh(n, lamp.meshId());
        w.arena().setMaterial(n, glow.materialId());
        v.bloom(true, 0.8f, 1.0f, 10f);
        return v;
    }

    /** {@link #parity} に追加ライト（ポイント 2 灯 + スポット 1 灯）を足したシーン。 */
    public static ViewportState multiLight() {
        ViewportState v = parity();
        Scene3DWorld w = v.world();
        w.light().setColor(1f, 0.98f, 0.95f, 0.4f);
        w.light().addPoint(-2f, 1.5f, 2f, 1f, 0.3f, 0.2f, 6f, 7f);
        w.light().addPoint(2.2f, -1.2f, 2.5f, 0.2f, 0.5f, 1f, 5f, 6f);
        w.light().addSpot(0f, 3f, 3f, 0f, -0.8f, -0.6f, 1f, 1f, 0.8f, 14f, 9f, 12f, 28f);
        return v;
    }

    /** ベースカラー画像（8×8 の市松に色の傾斜）つきの立方体と、繰り返しの球、画像なしの金属球、ポイントライト。 */
    public static ViewportState textured() {
        Scene3DWorld w = new Scene3DWorld(1);
        ViewportState v = TestScenes.of(w);
        w.clearColorArgb(0xFF182230);
        v.camera().lookAt(0, 0, 4.2f, 0, 0, 0, 0, 1, 0);
        v.camera().setPerspective((float) Math.toRadians(45), 1f, 0.1f, 50f);
        int[] px = new int[8 * 8];
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                boolean on = ((x ^ y) & 1) == 0;
                int r = on ? 230 : 40, g = 30 + x * 28, b = 30 + y * 28;
                px[y * 8 + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
        Texture3D checker = new Texture3D(8, 8, px);
        MeshHandle cube = w.geometry().createBox(1.6f, 1.6f, 1.6f);
        MaterialDesc a = w.materials().register(0xFFFFFFFF, 0.1f, 0.5f, 0, 0f, null, false, false, checker, false);
        int c = w.arena().allocateNode();
        w.arena().setRotationEulerRadians(c, 0.35f, 0.65f, 0.15f);
        w.arena().setMesh(c, cube.meshId());
        w.arena().setMaterial(c, a.materialId());
        MeshHandle sphere = w.geometry().createSphere(0.6f, 16, 24);
        MaterialDesc b = w.materials().register(0xFFFFE0C0, 0f, 0.6f, 0, 0f, null, false, false, checker, true);
        int s = w.arena().allocateNode();
        w.arena().setPosition(s, 1.4f, -0.9f, 0.6f);
        w.arena().setMesh(s, sphere.meshId());
        w.arena().setMaterial(s, b.materialId());
        MaterialDesc plain = w.materials().register(0xFF8899AA, 0.8f, 0.3f, 0, 0f, null, false, false);
        int p = w.arena().allocateNode();
        w.arena().setPosition(p, -1.5f, -0.9f, 0.5f);
        w.arena().setMesh(p, sphere.meshId());
        w.arena().setMaterial(p, plain.materialId());
        w.light().addPoint(-2f, 2f, 2.5f, 1f, 0.8f, 0.6f, 5f, 8f);
        return v;
    }

    /**
     * ゲームの地形の形（BX-213I）: 頂点の色と光・アトラスの絵（補間なし）・切り抜き・半透明・霧（掛けない物も）・トーンマップと倍率・ブロックの光。
     */
    public static ViewportState terrain() {
        Scene3DWorld w = new Scene3DWorld(1);
        ViewportState v = TestScenes.of(w);
        w.clearColorArgb(0xFF6090C0);
        v.camera().lookAt(1.5f, 2.6f, 5f, 0, 0, -1, 0, 1, 0);
        v.camera().setPerspective((float) Math.toRadians(55), 1f, 0.1f, 50f);
        w.fog(0x6090C0, 4f, 10f).blockLight(0xFFB359, 1f);
        v.toneMap(ToneMap3D.ACES, 1.3f);
        int[] px = new int[16 * 16];
        for (int i = 0; i < px.length; i++) {
            int x = i % 16, y = i / 16;
            boolean hole = (x / 2 + y / 2) % 3 == 0;
            px[i] = (hole ? 0x30 : 0xFF) << 24 | 0x40 + x * 10 << 16 | 0x90 + (x ^ y) * 6 << 8 | 0x30 + y * 8;
        }
        Texture3D tiles = new Texture3D(16, 16, px).nearest(true);
        int n = 8;
        float[] pos = new float[n * n * 12], uv = new float[n * n * 8], color = new float[n * n * 16], light = new float[n * n * 8];
        int[] index = new int[n * n * 6], corner = {0, 1, 2, 0, 2, 3};
        for (int q = 0; q < n * n; q++) {
            int cx = q % n, cz = q / n;
            for (int c = 0; c < 4; c++) {
                int at = q * 4 + c, dx = c == 1 || c == 2 ? 1 : 0, dz = c < 2 ? 1 : 0;
                pos[at * 3] = cx + dx - n / 2f;
                pos[at * 3 + 1] = -1 + 0.3f * (float) Math.sin((cx + dx) * 1.1f + (cz + dz) * 0.7f);
                pos[at * 3 + 2] = cz + dz - n / 2f - 1;
                uv[at * 2] = dx * 0.5f;
                uv[at * 2 + 1] = dz * 0.5f;
                for (int k = 0; k < 3; k++) color[at * 4 + k] = 0.5f + 0.5f * ((cx + dx + k * (cz + dz)) % 3) / 2f;
                color[at * 4 + 3] = 1f;
                light[at * 2] = (cx + dx) / (float) n;
                light[at * 2 + 1] = 1f - (cz + dz) / (float) n;
            }
            for (int k = 0; k < 6; k++) index[q * 6 + k] = q * 4 + corner[k];
        }
        MeshHandle ground = w.geometry().register(new MeshSource(pos, null, uv, color, 4, light, index, n * n * 4, n * n * 6));
        MaterialDesc soil = w.materials().register(0xFFFFFFFF, 0f, 1f, 0, 0f, null, false, false, tiles, false);
        node(w, ground, soil, 0, 0, 0);
        MeshHandle slab = w.geometry().createBox(1.6f, 1.6f, 0.1f);
        MaterialDesc leaves = w.materials().register(0xFFFFFFFF, 0f, 0.8f, 0, 0f, BlendMode3D.MASK, true, false, tiles, false);
        node(w, slab, leaves, -1.1f, 0.2f, 0);
        MaterialDesc water = w.materials().register(0x903060FF, 0f, 0.3f, 0, 0f, BlendMode3D.TRANSPARENT, false, false);
        MaterialDesc sun = w.materials().register(new MaterialDesc(0, 0xFFFFE080, 0f, 1f, 0, 0f, BlendMode3D.OPAQUE, 0f, false, true, null, false, false));
        node(w, slab, water, 0.9f, 0f, 0.8f);
        node(w, slab, water, 0.4f, 0.3f, -0.6f);
        node(w, slab, sun, 0.8f, 1.6f, -3f); // 霧を掛けない（空・太陽）
        return v;
    }

    private static void node(Scene3DWorld w, MeshHandle mesh, MaterialDesc material, float x, float y, float z) {
        int n = w.arena().allocateNode();
        w.arena().setPosition(n, x, y, z);
        w.arena().setMesh(n, mesh.meshId());
        w.arena().setMaterial(n, material.materialId());
    }

    /** 発光する 1 つの球（{@code bloom} なら Bloom を有効にする）。 */
    public static ViewportState glowingSphere(boolean bloom) {
        Scene3DWorld w = new Scene3DWorld(7);
        ViewportState v = TestScenes.of(w);
        w.clearColorArgb(0xFF182230);
        v.camera().lookAt(0, 0, 4.2f, 0, 0, 0, 0, 1, 0);
        v.camera().setPerspective((float) Math.toRadians(45), 1f, 0.1f, 50f);
        MeshHandle sphere = w.geometry().createSphere(0.8f, 24, 32);
        MaterialDesc glow = w.materials().register(0xFF202020, 0f, 0.6f, 0xFFB040, 3f, null, false, false);
        int n = w.arena().allocateNode();
        w.arena().setMesh(n, sphere.meshId());
        w.arena().setMaterial(n, glow.materialId());
        if (bloom) v.bloom(true, 0.8f, 1f, 10f);
        return v;
    }

    /** 2 つの画素の各チャンネルの差の最大。 */
    public static int maxDiff(int a, int b) {
        int d = 0;
        for (int sh = 0; sh <= 24; sh += 8) d = Math.max(d, Math.abs(((a >>> sh) & 0xFF) - ((b >>> sh) & 0xFF)));
        return d;
    }

    /** 左上 {@code size}×{@code size} で、チャンネルの差が {@code tol} を超える画素の数。 */
    public static int far(Pixmap a, Pixmap b, int size, int tol) {
        int far = 0;
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) if (maxDiff(a.get(x, y), b.get(x, y)) > tol) far++;
        return far;
    }

    // ---- 1 フレームに 3 つの窓（Scene3DMultiWorldFrameTest） ----

    /** 横に並べた 3 つの {@code <viewport-3d>}（各 100×100）。 */
    public static final String MULTI_WORLD_HTML = "<body style=\"margin:0;display:flex\">"
            + "<viewport-3d id=\"a\" style=\"width:100px;height:100px\"></viewport-3d>"
            + "<viewport-3d id=\"b\" style=\"width:100px;height:100px\"></viewport-3d>"
            + "<viewport-3d id=\"c\" style=\"width:100px;height:100px\"></viewport-3d></body>";

    private static void fill(ViewportState v, int color, int spheres) {
        Scene3DWorld w = v.world();
        w.clearColorArgb(0xFF101820);
        v.camera().lookAt(0, 0, 9, 0, 0, 0, 0, 1, 0);
        v.camera().setPerspective(0.8f, 1f, 0.1f, 40f);
        MeshHandle m = w.geometry().createSphere(0.5f, 12, 16);
        MaterialDesc mat = w.materials().register(color, 0.2f, 0.4f, 0, 0f, null, false, false);
        for (int i = 0; i < spheres; i++) {
            int n = w.arena().allocateNode();
            // 球を 20 × n の格子に散らす（数が多くても画面に収まる）
            w.arena().setPosition(n, (i % 20 - 9.5f) * 0.42f, ((i / 20) % 20 - 9.5f) * 0.42f, 0);
            w.arena().setScale(n, 0.35f, 0.35f, 0.35f);
            w.arena().setMesh(n, m.meshId());
            w.arena().setMaterial(n, mat.materialId());
        }
    }

    /** {@link #MULTI_WORLD_HTML} の 3 つの窓へ {@code counts} 個ずつ球を置き、1 フレームを 300×100 に描いた画素。 */
    public static int[] renderMultiWorld(Supplier<RenderBackend> make, int[] counts) {
        StandaloneHost v = new StandaloneHost(MULTI_WORLD_HTML, 300, 100);
        fill(TestScenes.viewport(v, "a"), 0xFFFF2020, counts[0]);
        fill(TestScenes.viewport(v, "b"), 0xFF2020FF, counts[1]);
        fill(TestScenes.viewport(v, "c"), 0xFF20FF20, counts[2]);
        try (RenderBackend be = make.get()) {
            v.frame(1000, be, true);
            return be.pixmap().pixels().clone();
        }
    }

    /** チャンネルの差が 8 を超える画素の数。 */
    public static int farFrom(int[] a, int[] b) {
        int far = 0;
        for (int i = 0; i < a.length; i++) if (maxDiff(a[i], b[i]) > 8) far++;
        return far;
    }
}
