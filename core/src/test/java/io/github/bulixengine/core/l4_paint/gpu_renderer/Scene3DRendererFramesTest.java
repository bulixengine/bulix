package io.github.bulixengine.core.l4_paint.gpu_renderer;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuPipelines;
import io.github.bulixengine.core.l4_paint.gpu_renderer.scene3d_on_gpu.Scene3DRenderer;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourceAccount;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.BlendMode3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.extension.scene3d.BufferGeometry;
import io.github.bulixengine.extension.scene3d.Material;
import io.github.bulixengine.extension.scene3d.Mesh;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.Viewport3D;
import io.github.bulixengine.extension.scene3d.ViewportStats;
import io.github.bulixengine.platform.gpu.BufferUsage;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import org.junit.jupiter.api.Test;

/** BX-213 §3.1: 3D の描画器のフレームの始まり（使用位置を戻す）と、描かれなくなった世界の資源の回収。 */
class Scene3DRendererFramesTest {

    /** {@link RecordingGpuDevice} に、通常の GL と同じく「いつも同じフレームの実体を返す」振る舞いを足した装置。 */
    private static GpuDevice reusingOneFrame(RecordingGpuDevice real) {
        GpuFrame[] now = new GpuFrame[1];
        ClassLoader loader = Scene3DRendererFramesTest.class.getClassLoader();
        GpuFrame frame = (GpuFrame) Proxy.newProxyInstance(loader, new Class<?>[] {GpuFrame.class}, (p, m, args) -> switch (m.getName()) {
            case "equals" -> p == args[0];
            case "hashCode" -> System.identityHashCode(p);
            default -> call(m, now[0], args);
        });
        return (GpuDevice) Proxy.newProxyInstance(loader, new Class<?>[] {GpuDevice.class}, (p, m, args) -> {
            Object out = call(m, real, args);
            if (!m.getName().equals("beginFrame")) return out;
            now[0] = (GpuFrame) out;
            return frame;
        });
    }

    private static Object call(java.lang.reflect.Method m, Object to, Object[] args) throws Throwable {
        try {
            return m.invoke(to, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static Scene3DWorld boxes(long id, int count) {
        Scene3DWorld w = new Scene3DWorld(id);
        int mesh = w.geometry().createCube(1).meshId();
        for (int i = 0; i < count; i++) {
            int n = w.arena().allocateNode();
            w.arena().setMesh(n, mesh);
            w.arena().setPosition(n, i % 10 * 0.1f, i / 10 * 0.1f, 0);
        }
        return w;
    }

    /** シェーダーは、材質が世界に入ったフレームで組み立て、その材質の物が見え始めたフレームでは組み立てない（BX-405C。組み立ては数 ms かかる）。 */
    @Test
    void shadersAreBuiltWhenAMaterialEntersTheWorldNotWhenItIsSeen() {
        Scene3DWorld world = boxes(1, 1);
        ViewportState view = TestScenes.of(world);
        view.camera().lookAt(0, 0, 10, 0, 0, 0, 0, 1, 0);
        int[] away = new int[4];
        for (int i = 0; i < 4; i++) {
            away[i] = world.arena().allocateNode();
            world.arena().setMesh(away[i], world.geometry().createCube(1).meshId());
            world.arena().setPosition(away[i], 0, 0, 500); // カメラの後ろ
            world.arena().setMaterial(away[i], world.materials().register(0xFF808080, 0, 1, i == 1 ? 0x102030 : 0, 1, i == 2 ? BlendMode3D.TRANSPARENT : BlendMode3D.OPAQUE,
                    i == 3, i > 0).materialId());
        }
        RecordingGpuDevice device = new RecordingGpuDevice();
        try (Scene3DRenderer r = new Scene3DRenderer(GpuPipelines.alone(device))) {
            r.render(view.snapshot(), 64, 64);
            assertEquals(1, r.lastInstanceCount());
            int built = pipelines(device).size();
            for (int n : away) world.arena().setPosition(n, 0, 0, 0);
            r.render(view.snapshot(), 64, 64);
            assertEquals(5, r.lastInstanceCount());
            assertEquals(built, pipelines(device).size());
            assertTrue(pipelines(device).containsAll(java.util.List.of("scene3d_lit", "scene3d_glow", "scene3d_plain")), pipelines(device).toString());
            assertFalse(pipelines(device).toString().contains("_skin"), "骨で動く形が無ければ、その分は組み立てない");
        }
    }

    /**
     * 直射の光で変わるシェーダーは、ライトが世界に入ったフレームで両方とも組み立て、点けたり消したりしたフレームでは組み立てない（BX-405D）。環境光だけの世界では、
     * 直射の光のシェーダーを組み立てない。
     */
    @Test
    void shadersAreBuiltWhenALightEntersTheWorldNotWhenItIsSwitched() {
        RecordingGpuDevice rec = new RecordingGpuDevice();
        try (GpuRenderBackend backend = new GpuRenderBackend(() -> rec, 200, 200, 1f);
             StandaloneHost view = new StandaloneHost("<body style='margin:0'><viewport-3d id='a' style='width:64px;height:64px'></viewport-3d></body>", 200, 200, FontResolver.FALLBACK)) {
            Scene scene = TestScenes.api(view).createScene();
            TestScenes.api(view).viewport("a").orElseThrow().setScene(scene);
            scene.add(scene.createAmbientLight(0xFFFFFF, 1));
            scene.add(scene.createMesh(scene.createBoxGeometry(1, 1, 1), scene.createMaterial().setRoughness(1)));
            view.frame(1000, backend, true);
            assertTrue(pipelines(rec).contains("scene3d_matte") && !pipelines(rec).contains("scene3d_lit"), pipelines(rec).toString());
            var lamp = scene.createPointLight(0xFFFFFF, 1, 5);
            lamp.setVisible(false);
            scene.add(lamp);
            view.frame(1016, backend, true);
            assertTrue(pipelines(rec).contains("scene3d_lit"), "ライトが入ったフレームで、まだ点いていなくても組み立てる");
            int built = pipelines(rec).size();
            Runnable[] steps = {() -> lamp.setVisible(true), () -> lamp.setIntensity(0), () -> lamp.setIntensity(3), () -> scene.remove(lamp)};
            for (int k = 0; k < steps.length; k++) {
                steps[k].run();
                view.frame(1032 + 16 * k, backend, true);
                assertEquals(built, pipelines(rec).size(), k + " 番目");
            }
        }
    }

    private static java.util.List<String> pipelines(RecordingGpuDevice device) {
        return device.commands().stream().filter(RecordingGpuDevice.Command.CreatePipeline.class::isInstance)
                .map(c -> ((RecordingGpuDevice.Command.CreatePipeline) c).shaderId()).toList();
    }

    @Test
    void aDeviceThatReusesItsFrameDoesNotGrowTheInstanceBuffer() {
        ViewportState w = TestScenes.of(boxes(1, 200));
        try (Scene3DRenderer r = new Scene3DRenderer(GpuPipelines.alone(reusingOneFrame(new RecordingGpuDevice())))) {
            r.render(w.snapshot(), 64, 64);
            int capacity = r.instanceBuffer().capacity();
            for (int i = 0; i < 100; i++) r.render(w.snapshot(), 64, 64);
            assertEquals(200, r.lastInstanceCount());
            assertEquals(capacity, r.instanceBuffer().capacity(), "同じ負荷なら容量は育たない");
        }
    }

    private static long shapeBuffers(RecordingGpuDevice rec) {
        return rec.commands().stream().filter(c -> c instanceof RecordingGpuDevice.Command.CreateBuffer b
                && (b.usage() == BufferUsage.VERTEX || b.usage() == BufferUsage.INDEX)).count();
    }

    /** 1 つの世界を 2 枚の窓で描いても形は 1 度だけ送り、片方の窓の大きさ・カメラを変えても、もう片方の描画先は作り直さない。 */
    @Test
    void viewportsOfOneWorldShareItsGeometryAndKeepTheirOwnTargets() {
        RecordingGpuDevice rec = new RecordingGpuDevice();
        try (GpuRenderBackend backend = new GpuRenderBackend(() -> rec, 400, 400, 1f);
             StandaloneHost view = new StandaloneHost("<body style='margin:0;display:flex'><viewport-3d id='a' style='width:64px;height:64px'></viewport-3d>"
                     + "<viewport-3d id='b' style='width:80px;height:48px'></viewport-3d></body>", 400, 400, FontResolver.FALLBACK)) {
            Scene3DWorld w = TestScenes.world(view, "a");
            w.arena().setMesh(w.arena().allocateNode(), w.geometry().createCube(1).meshId());
            view.frame(1000, backend, true);
            assertTrue(shapeBuffers(rec) > 0);
            ViewportState b = TestScenes.viewport(view, "b");
            b.show(w);
            rec.clearLog();
            view.frame(1016, backend, true);
            assertEquals(2, rec.count(RecordingGpuDevice.Command.DrawIndexed.class), "窓ごとに描く");
            assertEquals(0, shapeBuffers(rec), "同じ世界の形は送り済み");

            rec.clearLog();
            b.camera().lookAt(0, 3, 4, 0, 0, 0, 0, 1, 0);
            view.frame(1032, backend, true);
            assertEquals(0, rec.count(RecordingGpuDevice.Command.CreateTexture.class), "カメラだけなら描画先はそのまま");
            view.document().getElementById("b").setAttribute("style", "width:120px;height:48px");
            view.frame(1048, backend, true);
            var made = rec.commands().stream().filter(c -> c instanceof RecordingGpuDevice.Command.CreateTexture)
                    .map(c -> (RecordingGpuDevice.Command.CreateTexture) c).toList();
            assertFalse(made.isEmpty());
            assertTrue(made.stream().allMatch(t -> t.width() >= 120 && t.height() == 48), "大きさの変わった窓の分だけ: " + made);
        }
    }

    /** 利用者が聞く窓の量（{@code Viewport3D#getStats}）は、描画器が実際に出した命令と物の数に等しい。 */
    @Test
    void theStatsOfAViewportMatchWhatTheRendererDraws() {
        RecordingGpuDevice rec = new RecordingGpuDevice();
        try (GpuRenderBackend backend = new GpuRenderBackend(() -> rec, 200, 200, 1f);
             StandaloneHost view = new StandaloneHost("<body style='margin:0'><viewport-3d id='a' style='width:120px;height:64px'></viewport-3d></body>",
                     200, 200, FontResolver.FALLBACK)) {
            Scene scene = TestScenes.api(view).createScene();
            Viewport3D v = TestScenes.api(view).viewport("a").orElseThrow();
            v.setScene(scene);
            BufferGeometry box = scene.createBoxGeometry(0.2, 0.2, 0.2), ball = scene.createSphereGeometry(0.1, 8, 6);
            Material solid = scene.createMaterial(), glass = scene.createMaterial().setOpacity(0.5).setTransparent(true);
            for (int i = 0; i < 24; i++) {
                Mesh m = scene.createMesh(i % 3 == 0 ? ball : box, i % 4 == 0 ? glass : solid);
                m.setPosition((i % 6 - 2.5) * 4, (i / 6 - 1.5) * 0.8, 0);
                scene.add(m);
            }
            view.frame(1000, backend, true);
            ViewportStats stats = v.getStats();
            assertEquals(backend.scene3dRenderer().lastInstanceCount(), stats.drawn());
            assertEquals(backend.scene3dRenderer().lastDrawCalls(), stats.drawCalls());
            assertEquals(24, stats.drawn() + stats.culled());
            assertTrue(stats.culled() > 0 && stats.drawCalls() > 2, stats.toString());
        }
    }

    /** 3D の面を足しては外しても、描画器が持つテクスチャと勘定のバイトは、外した後のフレームで元へ戻る。 */
    @Test
    void theResourcesOfRemovedScenesAreGivenBack() {
        RecordingGpuDevice rec = new RecordingGpuDevice();
        try (GpuRenderBackend backend = new GpuRenderBackend(() -> rec, 400, 400, 1f);
             StandaloneHost view = new StandaloneHost("<body style='margin:0'><div id='at'></div></body>", 400, 400, FontResolver.FALLBACK)) {
            var document = view.document();
            var at = document.getElementById("at");
            double now = 1000;
            int textures = -1;
            long bytes = -1;
            for (int i = 0; i < 20; i++) {
                at.setInnerHTML("<viewport-3d id='s' style='display:block;width:64px;height:64px'></viewport-3d>");
                Scene3DWorld w = TestScenes.world(view, "s");
                w.arena().setMesh(w.arena().allocateNode(), w.geometry().createCube(1).meshId());
                view.frame(now += 16, backend, true);
                assertEquals(1, backend.scene3dRenderer().lastInstanceCount());
                long held = backend.account().held(ResourceAccount.GPU_IMAGES);
                assertTrue(held >= 64 * 64 * (4 + 8 + 4), "描画先を勘定に入れる: " + held);
                at.setInnerHTML("");
                view.frame(now += 16, backend, true);
                if (i == 0) {
                    textures = rec.liveTextures();
                    bytes = backend.account().held(ResourceAccount.GPU_IMAGES);
                }
                assertEquals(textures, rec.liveTextures(), "周 " + i);
                assertEquals(bytes, backend.account().held(ResourceAccount.GPU_IMAGES), "周 " + i);
            }
        }
        assertEquals(0, rec.liveTextures());
    }
}
