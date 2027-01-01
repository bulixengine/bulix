package io.github.bulixengine.gl.scenes_3d;
import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.core.l5_host.view_surface.EngineSurface;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.scene3d.material.MaterialDesc;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class Scene3DModeAIntegrationTest {

    private static void populateUprightAndRotatedScene(ViewportState view) {
        Scene3DWorld world = view.world();
        world.clearColorArgb(0xFF182230);
        view.camera().lookAt(0, 0, 4.2f, 0, 0, 0, 0, 1, 0);
        view.camera().setPerspective((float) Math.toRadians(45.0), 1.0f, 0.1f, 50.0f);

        MeshHandle cube = world.geometry().createBox(1.5f, 1.5f, 1.5f);
        MaterialDesc rotatedAmber = world.materials().register(0xFFF5A623, 0.1f, 0.45f, 0, 0f, null, false, false);
        int centerCube = world.arena().allocateNode();
        world.arena().setRotationEulerRadians(centerCube, 0.35f, 0.65f, 0.15f);
        world.arena().setMesh(centerCube, cube.meshId());
        world.arena().setMaterial(centerCube, rotatedAmber.materialId());

        // +Y 上端と -Y 下端に無光沢の色マーカーを置き、sy < 0 合成で上下反転していないことを検証（コーナーは 3D 背景色のまま残る幅）
        MeshHandle bar = world.geometry().createBox(1.2f, 0.45f, 0.2f);
        MaterialDesc redTop = world.materials().register(0xFFEF233C, 0f, 0.5f, 0, 0f, null, false, true);
        MaterialDesc blueBottom = world.materials().register(0xFF2B6CB0, 0f, 0.5f, 0, 0f, null, false, true);

        int topMarker = world.arena().allocateNode();
        world.arena().setPosition(topMarker, 0f, 1.15f, 0.5f);
        world.arena().setMesh(topMarker, bar.meshId());
        world.arena().setMaterial(topMarker, redTop.materialId());

        int bottomMarker = world.arena().allocateNode();
        world.arena().setPosition(bottomMarker, 0f, -1.15f, 0.5f);
        world.arena().setMesh(bottomMarker, bar.meshId());
        world.arena().setMaterial(bottomMarker, blueBottom.materialId());
    }

    private static int[] renderViaGpuOffscreen(String html, int width, int height) {
        AtomicReference<int[]> outPixels = new AtomicReference<>();
        View.Builder builder = BulixEngine.html(html)
                .extension(io.github.bulixengine.host.OfficialExtensions.scene3d())
                .size(width, height)
                .target(BulixEngine.Target.GPU).gpu(io.github.bulixengine.platform.GpuApi.GL)
                .clearColor(0xFF05070A)
                .sink((pixels, pw, ph) -> outPixels.set(pixels.clone()));

        View surface;
        try {
            surface = builder.build();
        } catch (Throwable t) {
            Assumptions.abort("GPU_OFFSCREEN unavailable in this environment: " + t);
            return new int[0];
        }
        try {
            EngineSurface es = (EngineSurface) surface;
            ViewportState world = TestScenes.viewport(es.view().ui(), "s1");
            assertNotNull(world, "<viewport-3d id='s1'> must resolve to a viewport");
            populateUprightAndRotatedScene(world);

            assertTrue(surface.frame(100L, true));
            if (es.backend() instanceof GpuRenderBackend gl) {
                assertNotNull(gl.scene3dRenderer(), "GlScene3DRenderer must be initialized on GPU_OFFSCREEN");
                assertEquals(3, gl.scene3dRenderer().lastInstanceCount());
                assertTrue(gl.scene3dRenderer().lastDrawCalls() >= 1);
            }
            int[] pixels = outPixels.get();
            assertNotNull(pixels);
            assertEquals(width * height, pixels.length);
            return pixels;
        } finally {
            surface.close();
        }
    }

    @Test
    void clippedRoundedRotatedCubeCompositeMatchesInteriorAndStaysUpright() {
        int size = 160;
        String unclippedHtml = """
                <html><body style="margin:0;background:#05070a;">
                <viewport-3d id="s1" style="display:block;width:160px;height:160px;"></viewport-3d>
                </body></html>
                """;
        String clippedHtml = """
                <html><body style="margin:0;background:#05070a;">
                <div style="width:160px;height:160px;overflow:hidden;border-radius:40px;background:#05070a;">
                  <viewport-3d id="s1" style="display:block;width:160px;height:160px;border-radius:40px;"></viewport-3d>
                </div>
                </body></html>
                """;

        int[] unclipped = renderViaGpuOffscreen(unclippedHtml, size, size);
        int[] clipped = renderViaGpuOffscreen(clippedHtml, size, size);

        // 上下反転していないか (top marker=Red, bottom marker=Blue)
        int topPx = clipped[24 * size + 80];
        int bottomPx = clipped[136 * size + 80];
        assertTrue(((topPx >>> 16) & 0xFF) > (topPx & 0xFF) + 80,
                "Top of <viewport-3d> should be red (+Y), got 0x" + Integer.toHexString(topPx));
        assertTrue((bottomPx & 0xFF) > ((bottomPx >>> 16) & 0xFF) + 60,
                "Bottom of <viewport-3d> should be blue (-Y), got 0x" + Integer.toHexString(bottomPx));

        // 回転キューブが中央に描画されていること
        int centerPx = clipped[80 * size + 80];
        assertNotEquals(0xFF182230, centerPx, "Center pixel should show shaded rotated cube");
        assertNotEquals(0xFF05070A, centerPx);

        // border-radius:40px の外側コーナー (2, 2) は親の背景色 #05070a にクリップされていること
        int cornerClipped = clipped[2 * size + 2];
        int cornerUnclipped = unclipped[2 * size + 2];
        assertEquals(0xFF05070A, cornerClipped, "Rounded corner outside radius must stay clipped to background");
        assertEquals(0xFF182230, cornerUnclipped, "Unclipped scene fills corner with 3D clear color");

        // クリップ内の中心矩形 [40..120, 40..120] は非クリップ版とピクセル一致すること
        int diffs = 0;
        for (int y = 40; y < 120; y++) {
            for (int x = 40; x < 120; x++) {
                if (clipped[y * size + x] != unclipped[y * size + x]) diffs++;
            }
        }
        assertEquals(0, diffs, "Interior pixels inside rounded clip should match unclipped 3D output");
    }

    @Test
    void softwareAndFallbackDeepClipsResolveSceneWorldSafely() {
        String html = """
                <html><body style="margin:0;background:#112233;">
                <viewport-3d id="s1" style="display:block;width:120px;height:120px;border-radius:16px;"></viewport-3d>
                </body></html>
                """;
        AtomicReference<int[]> swPixels = new AtomicReference<>();
        try (View sw = BulixEngine.html(html)
                .extension(io.github.bulixengine.host.OfficialExtensions.scene3d())
                .size(120, 120)
                .target(BulixEngine.Target.SOFTWARE)
                .clearColor(0xFF112233)
                .sink((px, pw, ph) -> swPixels.set(px.clone()))
                .build()) {
            EngineSurface es = (EngineSurface) sw;
            ViewportState world = TestScenes.viewport(es.view().ui(), "s1");
            assertNotNull(world);
            populateUprightAndRotatedScene(world);

            assertInstanceOf(SoftwareRenderBackend.class, es.backend());
            SoftwareRenderBackend backend = (SoftwareRenderBackend) es.backend();
            // 窓の番号（nodeId）から写しを引いて描く
            assertTrue(sw.frame(100L, true));
            assertNotNull(swPixels.get());
            assertNotNull(es.view().ui().renderFrame(null, null, 0L).scene().scene3d().get(world.id()), "フレームの値が窓の写しを持つ（BX-248B）");
        }

        // GPU_OFFSCREEN 側で >4 段クリップによる readback Pixmap フォールバックでもクラッシュせず上下正しく描かれること
        String deepClipHtml = """
                <html><body style="margin:0;background:#05070a;">
                <div style="width:120px;height:120px;overflow:hidden;">
                  <div style="width:120px;height:120px;overflow:hidden;">
                    <div style="width:120px;height:120px;overflow:hidden;">
                      <div style="width:120px;height:120px;overflow:hidden;">
                        <div style="width:120px;height:120px;overflow:hidden;">
                          <viewport-3d id="s1" style="display:block;width:120px;height:120px;"></viewport-3d>
                        </div>
                      </div>
                    </div>
                  </div>
                </div>
                </body></html>
                """;
        int[] fbPixels = renderViaGpuOffscreen(deepClipHtml, 120, 120);
        int topPx = fbPixels[20 * 120 + 60];
        assertTrue(((topPx >>> 16) & 0xFF) > (topPx & 0xFF) + 60,
                "Readback fallback with >4 clips must preserve upright orientation, got 0x" + Integer.toHexString(topPx));
    }
}
