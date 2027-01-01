package io.github.bulixengine.core.l4_paint.gpu_renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.extension.scene3d.Material;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.Texture;
import io.github.bulixengine.extension.scene3d.TextureFilter;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * 3D の画像を捨てる口（計画書 §1.2 の 32）。何が壊れていたか: 画像に捨てる口が無く、毎フレーム新しい画像へ替えると、使わなくなった画像が
 * 300 フレームの間 GPU に残った（1024² を 120 回替えて 480 MiB）。
 */
class SceneTextureDisposeTest {
    private static final String PAGE = "<body style='margin:0'><viewport-3d id='a' style='display:block;width:64px;height:64px'></viewport-3d>"
            + "<viewport-3d id='b' style='display:block;width:64px;height:64px'></viewport-3d></body>";

    private static int[] pixels(int argb) {
        int[] px = new int[32 * 32];
        Arrays.fill(px, argb);
        return px;
    }

    private static final class Bench implements AutoCloseable {
        final RecordingGpuDevice rec = new RecordingGpuDevice();
        final GpuRenderBackend backend = new GpuRenderBackend(() -> rec, 200, 200, 1f);
        final StandaloneHost view = new StandaloneHost(PAGE, 200, 200, FontResolver.FALLBACK);
        final Scene scene = TestScenes.api(view).createScene();
        final Material material = scene.createMaterial();
        double now = 1000;

        Bench() {
            TestScenes.api(view).viewport("a").orElseThrow().setScene(scene);
            TestScenes.api(view).viewport("b").orElseThrow().setScene(scene);
            scene.add(scene.createMesh(scene.createBoxGeometry(1, 1, 1), material));
        }

        int frame() {
            view.frame(now += 16, backend, true);
            return rec.liveTextures();
        }

        @Override
        public void close() {
            view.close();
            backend.close();
            assertEquals(0, rec.liveTextures());
        }
    }

    @Test
    void replacingAndDisposingATextureEveryFrameKeepsOneOnTheGpu() {
        try (Bench b = new Bench()) {
            Texture was = b.scene.createTexture(32, 32, pixels(0xFF000000));
            b.material.setMap(was);
            b.frame();
            int steady = b.frame();
            for (int i = 1; i <= 100; i++) {
                Texture next = b.scene.createTexture(32, 32, pixels(0xFF000000 | i));
                b.material.setMap(next);
                was.dispose();
                was = next;
                assertTrue(b.frame() <= steady + 1, i + " 回目: " + b.rec.liveTextures() + " 枚（変えないとき " + steady + "）");
            }
            b.frame();
            assertEquals(steady, b.rec.liveTextures());
        }
    }

    @Test
    void aDisposedTextureLeavesItsMaterialsAndRefusesFurtherUse() {
        try (Bench b = new Bench()) {
            Texture t = b.scene.createTexture(32, 32, pixels(-1));
            Material second = b.scene.createMaterial().setMap(t);
            b.scene.add(b.scene.createMesh(b.scene.createBoxGeometry(2, 1, 1), second));
            b.material.setMap(t);
            b.frame();
            int with = b.frame();
            t.dispose();
            t.dispose();
            assertNull(b.material.getMap(), "貼っている材質は、画像の無い材質になる");
            assertNull(second.getMap());
            b.frame();
            assertTrue(b.frame() < with, "GPU のテクスチャを放す");
            assertEquals(32, t.getWidth(), "大きさはまだ読める");
            assertThrows(IllegalStateException.class, () -> b.material.setMap(t));
            assertNull(b.material.getMap());
            assertThrows(IllegalStateException.class, () -> t.withFilter(TextureFilter.NEAREST));
        }
    }

    /** 貼っている材質が無くなった後（しばらく GPU に残る間）に捨てても、次のフレームで放す。 */
    @Test
    void aTextureNoMaterialUsesIsReleasedByTheNextFrame() {
        try (Bench b = new Bench()) {
            b.frame();
            int empty = b.frame();
            Texture t = b.scene.createTexture(32, 32, pixels(-1));
            b.material.setMap(t);
            b.frame();
            b.material.setMap(null);
            assertTrue(b.frame() > empty, "使わなくなっただけなら、しばらく残る");
            t.dispose();
            assertTrue(b.view.needsFrame(), "放すためのフレームを求める");
            assertEquals(empty, b.frame());
        }
    }

    /** 引き方を替えた画像と、取っ手（{@link Material#getMap}）で受け取り直した画像。 */
    @Test
    void filteredCopiesAreSeparateAndHandlesOfOneTextureAreNot() {
        try (Bench b = new Bench()) {
            Texture linear = b.scene.createTexture(32, 32, pixels(-1)), nearest = linear.withFilter(TextureFilter.NEAREST);
            b.material.setMap(nearest);
            linear.dispose();
            assertNotNull(b.material.getMap(), "別の画像はそのまま");
            b.frame();
            nearest.withFilter(TextureFilter.LINEAR);
            b.material.getMap().dispose();
            assertNull(b.material.getMap());
            assertThrows(IllegalStateException.class, () -> b.material.setMap(nearest));
        }
    }

    @Test
    void disposingAfterTheSceneEndedDoesNothing() {
        try (Bench b = new Bench()) {
            Texture t = b.scene.createTexture(32, 32, pixels(-1));
            b.material.setMap(t);
            b.scene.dispose();
            t.dispose();
        }
    }
}
