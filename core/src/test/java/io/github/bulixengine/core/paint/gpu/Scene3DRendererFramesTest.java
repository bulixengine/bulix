package io.github.bulixengine.core.paint.gpu;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.common.host.StandaloneHost;
import io.github.bulixengine.core.kernel.gpu.RecordingGpuDevice;
import io.github.bulixengine.core.paint.budget.ResourceAccount;
import io.github.bulixengine.core.text.model.FontResolver;
import io.github.bulixengine.core.scene3d.Scene3DWorld;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuFrame;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import org.junit.jupiter.api.Test;

/** P6 §3.1: 3D の描画器のフレームの始まり（使用位置を戻す）と、描かれなくなった世界の資源の回収。 */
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

    @Test
    void aDeviceThatReusesItsFrameDoesNotGrowTheInstanceBuffer() {
        Scene3DWorld w = boxes(1, 200);
        try (Scene3DRenderer r = new Scene3DRenderer(reusingOneFrame(new RecordingGpuDevice()))) {
            r.render(w.snapshot(), 64, 64);
            int capacity = r.instanceBuffer().capacity();
            for (int i = 0; i < 100; i++) r.render(w.snapshot(), 64, 64);
            assertEquals(200, r.lastInstanceCount());
            assertEquals(capacity, r.instanceBuffer().capacity(), "同じ負荷なら容量は育たない");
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
                at.setInnerHTML("<scene-3d id='s' style='display:block;width:64px;height:64px'></scene-3d>");
                Scene3DWorld w = view.scene3d().byElementId("s");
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
