package io.github.bulixengine.test_support.renderer_checks.scenes_3d;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.test_support.PixelDifference;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuPipelines;
import io.github.bulixengine.core.l4_paint.gpu_renderer.scene3d_on_gpu.Scene3DRenderer;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.core.l4_paint.software_renderer.scene3d_on_cpu.SoftwareScene3DRasterizer;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.BlendMode3D;
import io.github.bulixengine.core.l1_base.scene3d.material.MaterialDesc;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshSource;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Raycaster3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Skeleton3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.SkinPart;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.spi.gpu.description.BlendOp;
import io.github.bulixengine.spi.gpu.description.CompareOp;
import io.github.bulixengine.spi.gpu.GpuDevice;

/**
 * BX-213K: 骨で動く形と影を 1 つの GPU の描画器で描いて確かめる（GL と Vulkan の試験が同じ検査を使う）。骨で動く形は CPU の描画と比べる。影は、画素ごとに
 * 見えている点からライトへ引いた光線が遮られるか（{@link Raycaster3D}）を正解とし、遮られる画素は主ライトを消した絵、遮られない画素は影の無い絵と比べる。
 */
public final class SceneMotionCheck {
    public static final int SIZE = 160;
    private static final int RINGS = 12, SIDES = 12;

    private SceneMotionCheck() { }

    /** 骨 2 本で曲がる筒（節 {@code [0]} が根元・{@code [1]} が先）と、同じ骨組みで動く 2 つ目の筒・骨の無い球。 */
    public record Bent(ViewportState view, int[] bones) {
        public Scene3DWorld world() { return view.world(); }

        public void bend(float a, float b) {
            Scene3DWorld world = world();
            world.arena().setRotationEulerRadians(bones[0], 0, 0.4f, a);
            world.arena().setRotationEulerRadians(bones[1], 0.3f * b, 0, b);
        }
    }

    public static Bent bent() { return bent(TestScenes.of(new Scene3DWorld(1))); }

    private static Bent bent(ViewportState v) {
        Scene3DWorld w = v.world();
        w.clearColorArgb(0xFF182230);
        v.camera().lookAt(0, 0.4f, 5f, 0, 0.2f, 0, 0, 1, 0);
        v.camera().setPerspective((float) Math.toRadians(45), 1f, 0.1f, 50f);
        int model = w.arena().allocateNode(), root = w.arena().allocateNode(model), tip = w.arena().allocateNode(root);
        w.arena().setPosition(root, 0, -1, 0);
        w.arena().setPosition(tip, 0, 1, 0);
        // 頂点と骨の番号の置き場所が、どちらもページの頭からずれるように並べる
        MeshHandle sphere = w.geometry().createSphere(0.4f, 16, 24), thin = w.geometry().register(tube()), tube = w.geometry().register(tube());
        Skeleton3D bones = Skeleton3D.bind(w, new int[] {root, tip});
        MaterialDesc amber = w.materials().register(0xFFF5A623, 0.1f, 0.5f, 0, 0f, null, false, false);
        MaterialDesc teal = w.materials().register(0xFF20B0A0, 0.2f, 0.4f, 0, 0f, null, true, false); // 開いた端から見える内側も描く
        int first = w.arena().allocateNode();
        w.arena().setPosition(first, 50, 50, 50); // 骨で動く物は、自分の姿勢によらない
        w.arena().setMesh(first, tube.meshId());
        w.arena().setMaterial(first, amber.materialId());
        w.setPart(first, new SkinPart(bones));
        // 2 体目: 別の骨組み
        int root2 = w.arena().allocateNode(), tip2 = w.arena().allocateNode(root2);
        w.arena().setPosition(root2, 0, -1, 0);
        w.arena().setPosition(tip2, 0, 1, 0);
        Skeleton3D other = Skeleton3D.bind(w, new int[] {root2, tip2});
        w.arena().setPosition(root2, 1.3f, -0.8f, -0.4f);
        w.arena().setScale(root2, 0.8f, 0.6f, 1.3f);
        w.arena().setRotationEulerRadians(tip2, 0.5f, 0, 0.6f);
        int second = w.arena().allocateNode();
        w.arena().setMesh(second, thin.meshId());
        w.arena().setMaterial(second, teal.materialId());
        w.setPart(second, new SkinPart(other));
        int ball = w.arena().allocateNode();
        w.arena().setPosition(ball, -1.2f, -0.5f, 0.3f);
        w.arena().setMesh(ball, sphere.meshId());
        w.arena().setMaterial(ball, teal.materialId());
        return new Bent(v, new int[] {root, tip});
    }

    /** y が -1 から 1 の、骨 0（下）から骨 1（上）へ重みの移る筒（骨組みの座標で置く）。 */
    public static MeshSource tube() {
        int n = (RINGS + 1) * (SIDES + 1);
        float[] pos = new float[n * 3], nor = new float[n * 3], joint = new float[n * 4], weight = new float[n * 4];
        int[] index = new int[RINGS * SIDES * 6];
        for (int r = 0, v = 0; r <= RINGS; r++) {
            for (int s = 0; s <= SIDES; s++, v++) {
                double a = s * 2 * Math.PI / SIDES;
                nor[v * 3] = (float) Math.sin(a);
                nor[v * 3 + 2] = (float) Math.cos(a);
                pos[v * 3] = 0.3f * nor[v * 3];
                pos[v * 3 + 1] = r * 2f / RINGS - 1f;
                pos[v * 3 + 2] = 0.3f * nor[v * 3 + 2];
                joint[v * 4 + 1] = 1f;
                weight[v * 4 + 1] = Math.min(1f, Math.max(0f, r / (float) RINGS * 2f - 0.5f));
                weight[v * 4] = 1f - weight[v * 4 + 1];
            }
        }
        for (int r = 0, i = 0; r < RINGS; r++) {
            for (int s = 0; s < SIDES; s++, i += 6) {
                int a = r * (SIDES + 1) + s, b = a + 1, c = a + SIDES + 1, d = c + 1;
                index[i] = a;
                index[i + 1] = b;
                index[i + 2] = d;
                index[i + 3] = a;
                index[i + 4] = d;
                index[i + 5] = c;
            }
        }
        return new MeshSource(pos, nor, null, null, 4, null, index, n, index.length, joint, weight);
    }

    /** 骨を動かしながら 6 フレーム描き、毎フレーム CPU の描画と比べる。 */
    public static void skin(GpuRenderBackend b) {
        Bent s = bent();
        Pixmap rest = null;
        for (int k = 0; k < 6; k++) {
            s.bend(k * 0.15f, k * 0.25f);
            ViewportSnapshot world = s.view.snapshot();
            Pixmap gpu = b.renderScene3DPixmap(world, SIZE, SIZE).copy(), cpu = SoftwareScene3DRasterizer.render(world, SIZE, SIZE);
            int far = Scene3DSamples.far(gpu, cpu, SIZE, 4);
            assertTrue(far < SIZE * SIZE * 0.01, "フレーム " + k + ": CPU の絵と違う画素 " + far);
            if (rest == null) rest = gpu;
            else assertTrue(Scene3DSamples.far(gpu, rest, SIZE, 8) > 200 * k, "フレーム " + k + ": 骨を曲げたのに形が動かない");
        }
        s.world().close();
    }

    /** 床・浮いた箱・切り抜きの板・曲がった筒の上から斜めの光。{@code sun} は主ライトの強さ。 */
    public static ViewportState shadows(boolean cast, float sun, int width, boolean glass) {
        return shadows(TestScenes.of(new Scene3DWorld(1)), cast, sun, width, glass);
    }

    private static ViewportState shadows(ViewportState v, boolean cast, float sun, int width, boolean glass) {
        Bent s = bent(v);
        s.bend(0.4f, 0.9f);
        Scene3DWorld w = s.world();
        v.camera().lookAt(1f, 3f, 5f, 0, -0.6f, 0, 0, 1, 0);
        w.light().setDirection(-0.5f, -1f, -0.35f);
        w.light().setColor(1f, 1f, 1f, sun);
        w.light().setAmbient(0.25f, 0.25f, 0.25f);
        w.light().setShadow(cast, 100f);
        MaterialDesc ground = w.materials().register(0xFFC0C0C0, 0f, 1f, 0, 0f, null, false, false);
        add(w, w.geometry().createBox(width, 0.2f, width), ground, 0, -1.3f, 0);
        add(w, w.geometry().createBox(0.7f, 0.7f, 0.7f), ground, -1f, 0.6f, -0.6f);
        if (!glass) return v;
        // 透ける物は影を落とさない
        MaterialDesc clear = w.materials().register(0x40FFFFFF, 0f, 1f, 0, 0f, BlendMode3D.TRANSPARENT, false, false);
        add(w, w.geometry().createBox(0.5f, 0.05f, 0.5f), clear, 1.2f, 0.2f, 1f);
        return v;
    }

    private static int add(Scene3DWorld w, MeshHandle mesh, MaterialDesc material, float x, float y, float z) {
        int n = w.arena().allocateNode();
        w.arena().setPosition(n, x, y, z);
        w.arena().setMesh(n, mesh.meshId());
        w.arena().setMaterial(n, material.materialId());
        return n;
    }

    /** 影の絵を、画素ごとの光線の答えと比べる。床が大きくても、影は見える範囲に写って細かいまま。 */
    public static void shadow(GpuRenderBackend b) {
        for (int width : new int[] {6, 400}) {
            Pixmap cast = b.renderScene3DPixmap(shadows(true, 2f, width, true).snapshot(), SIZE, SIZE).copy();
            Pixmap lit = b.renderScene3DPixmap(shadows(false, 2f, width, true).snapshot(), SIZE, SIZE).copy();
            Pixmap dark = b.renderScene3DPixmap(shadows(true, 0f, width, true).snapshot(), SIZE, SIZE).copy();
            int[] blocked = blocked(shadows(true, 2f, width, false));
            int shaded = 0, open = 0, wrong = 0;
            for (int y = 2; y < SIZE - 2; y++) {
                for (int x = 2; x < SIZE - 2; x++) {
                    int want = blocked[y * SIZE + x];
                    boolean edge = want < 0;
                    for (int d = -2; d <= 2 && !edge; d++) edge = blocked[(y + d) * SIZE + x] != want || blocked[y * SIZE + x + d] != want;
                    if (edge) continue; // 縁はぼける
                    if (want == 1) shaded++;
                    else open++;
                    if (PixelDifference.channel(cast.get(x, y), (want == 1 ? dark : lit).get(x, y)) > 6) wrong++;
                }
            }
            System.out.printf("[scene3d shadow] floor=%d shaded=%d open=%d wrong=%d%n", width, shaded, open, wrong);
            assertTrue(shaded > 500 && open > 3000, "影 " + shaded + " / 日向 " + open);
            assertTrue(wrong < (shaded + open) * 0.005, "床 " + width + ": 光線の答えと違う画素 " + wrong + " / " + (shaded + open));
        }
    }

    /** 1 フレームに影の違う場面が 3 つあっても、それぞれ 1 つだけ描いた絵と同じ（影の面とインスタンスのバッファは使い回す）。 */
    public static void manyWorlds(GpuRenderBackend b) {
        String box = "' style='display:block;width:160px;height:160px'></viewport-3d>";
        try (StandaloneHost v = new StandaloneHost("<body style='margin:0;display:flex'><viewport-3d id='a" + box + "<viewport-3d id='b" + box + "<viewport-3d id='c" + box, SIZE * 3, SIZE)) {
            shadows(TestScenes.viewport(v, "a"), true, 2f, 6, true);
            shadows(TestScenes.viewport(v, "b"), false, 2f, 6, true);
            shadows(TestScenes.viewport(v, "c"), true, 2f, 400, false);
            for (int k = 0; k < 3; k++) v.frame(1000 + k * 16, b, true);
            Pixmap all = b.pixmap().copy();
            ViewportState[] alone = {shadows(true, 2f, 6, true), shadows(false, 2f, 6, true), shadows(true, 2f, 400, false)};
            for (int k = 0; k < 3; k++) {
                Pixmap one = b.renderScene3DPixmap(alone[k].snapshot(), SIZE, SIZE);
                int far = 0;
                for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) if (PixelDifference.channel(all.get(k * SIZE + x, y), one.get(x, y)) > 2) far++;
                assertEquals(0, far, "場面 " + k + ": 1 つだけ描いた絵と違う画素");
            }
        }
    }

    /** 同じ場面を描き続けても、インスタンスのバッファは育たず、絵も変わらない（書き込み位置はフレームごとに頭へ戻る。1 フレームの 2 つの場面は続きに書く）。 */
    public static void steady(GpuRenderBackend b) {
        String box = "' style='display:block;width:160px;height:160px'></viewport-3d>";
        try (StandaloneHost v = new StandaloneHost("<body style='margin:0;display:flex'><viewport-3d id='a" + box + "<viewport-3d id='b" + box, SIZE * 2, SIZE)) {
            shadows(TestScenes.viewport(v, "a"), true, 2f, 6, true);
            shadows(TestScenes.viewport(v, "b"), false, 2f, 400, true);
            v.frame(1000, b, true);
            Pixmap first = b.pixmap().copy();
            int capacity = b.scene3dRenderer().instanceBuffer().capacity();
            for (int k = 1; k < 200; k++) v.frame(1000 + k * 16, b, true);
            assertEquals(capacity, b.scene3dRenderer().instanceBuffer().capacity());
            assertArrayEquals(first.pixels(), b.pixmap().pixels());
        }
    }

    /** 描く命令が増えても（塊に分けた世界。形ごとに 1 つ）、変わらない場面の 1 フレームの確保は増えない。JIT の前の値も見る（装置が命令ごとに物を作らない）。 */
    public static void moreDrawsAddNoAllocation(GpuDevice dev) {
        var mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId();
        long[] cold = {Long.MAX_VALUE, Long.MAX_VALUE}, warm = new long[2];
        try (Scene3DRenderer renderer = new Scene3DRenderer(GpuPipelines.alone(dev))) {
            ViewportSnapshot[] worlds = {chunks(2), chunks(82)};
            for (int k = 0; k < 2; k++) {
                for (int i = 0; i < 20; i++) { // 最小の値: クラスの読み込みなど 1 度きりの確保を除く
                    long t0 = mx.getThreadAllocatedBytes(thread);
                    renderer.render(worlds[k], 64, 64);
                    cold[k] = Math.min(cold[k], mx.getThreadAllocatedBytes(thread) - t0);
                }
                assertEquals(k == 0 ? 2 : 82, renderer.lastDrawCalls());
            }
            for (int k = 0; k < 2; k++) {
                for (int i = 0; i < 600; i++) renderer.render(worlds[k], 64, 64);
                long t0 = mx.getThreadAllocatedBytes(thread);
                for (int i = 0; i < 300; i++) renderer.render(worlds[k], 64, 64);
                warm[k] = (mx.getThreadAllocatedBytes(thread) - t0) / 300;
            }
        }
        String seen = "cold " + cold[0] + " B → " + cold[1] + " B, warm " + warm[0] + " B → " + warm[1] + " B";
        System.out.println("SCENE3D GPU steady frame, 2 → 82 draws: " + seen);
        assertTrue(cold[1] <= cold[0] + 64 && warm[1] <= warm[0] + 64, seen);
    }

    private static ViewportSnapshot chunks(int count) {
        ViewportState v = TestScenes.of(new Scene3DWorld(1));
        Scene3DWorld w = v.world();
        v.camera().lookAt(0, 0, 9f, 0, 0, 0, 0, 1, 0);
        MaterialDesc[] looks = new MaterialDesc[5]; // 命令ごとに GL の状態が変わる（BX-213M）
        for (int k = 0; k < looks.length; k++) {
            looks[k] = w.materials().register(0xFFC0C0C0, 0f, 1f, 0, 0f, null, false, false);
            w.materials().replace(looks[k].materialId(), looks[k].withState(looks[k].state().withOffset(k, -k).withDepthWrite(k != 2)
                    .withBlending(k == 3 ? BlendOp.ADDITIVE : BlendOp.PREMULTIPLIED).withDepthFunc(k == 4 ? CompareOp.ALWAYS : CompareOp.LESS_EQUAL)));
        }
        for (int i = 0; i < count; i++) add(w, w.geometry().createBox(0.2f, 0.2f, 0.2f + 0.001f * i), looks[i % looks.length], i % 9 * 0.3f - 1.2f, i / 9 * 0.3f - 1.2f, 0);
        return v.snapshot();
    }

    /** 画素ごとに、見えている点が主ライトから遮られるか（1 / 0。何も無い画素・光に背く面の画素は -1）。 */
    private static int[] blocked(ViewportState w) {
        ViewportSnapshot view = w.snapshot();
        Scene3DSnapshot s = view.world();
        Raycaster3D caster = new Raycaster3D();
        Raycaster3D.Hit hit = new Raycaster3D.Hit(), next = new Raycaster3D.Hit();
        float dx = s.light().dirX(), dy = s.light().dirY(), dz = s.light().dirZ();
        int[] out = new int[SIZE * SIZE];
        for (int i = 0; i < out.length; i++) {
            out[i] = -1;
            if (!caster.pickScreen(view, i % SIZE + 0.5f, i / SIZE + 0.5f, SIZE, SIZE, hit)) continue;
            // 光の来る側へ少し出した点から引く。すぐ自分に当たるのは、光に背く面
            if (caster.cast(s, hit.x - dx * 1e-3f, hit.y - dy * 1e-3f, hit.z - dz * 1e-3f, -dx, -dy, -dz, 100f, next)) out[i] = next.t > 0.05f || next.node != hit.node ? 1 : -1;
            else out[i] = 0;
        }
        w.world().close();
        return out;
    }
}
