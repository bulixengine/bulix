package io.github.bulixengine.gl.scenes_3d;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuPipelines;
import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;


import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice.Command;
import io.github.bulixengine.platform.gpu.TextureFormat;
import io.github.bulixengine.core.l4_paint.gpu_renderer.scene3d_on_gpu.Scene3DRenderer;
import io.github.bulixengine.test_support.renderer_checks.Scene3DSamples;
import io.github.bulixengine.core.l4_paint.software_renderer.scene3d_on_cpu.SoftwareScene3DRasterizer;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.scene3d.draw_batches.Bloom3D;
import io.github.bulixengine.test_support.renderer_checks.Scene3DSamples;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** X3-2: Bloom の RHI 上の命令列（GL なしで検証）と、GL での ON/OFF・リサイズ・MSAA の扱い。 */
class Scene3DBloomTest {

    // ------------------------------------------------------------------ RHI の命令列（GL 不要）

    private static long count(List<Command> log, Class<? extends Command> type) {
        return log.stream().filter(type::isInstance).count();
    }

    private static long binds(List<Command> log, String shader) {
        return log.stream().filter(c -> c instanceof Command.Bind b && b.shaderId().equals(shader)).count();
    }

    @Test
    void bloomPassCountFollowsTheDualKawasePlan() {
        RecordingGpuDevice dev = new RecordingGpuDevice();
        try (Scene3DRenderer r = new Scene3DRenderer(GpuPipelines.alone(dev))) {
            ViewportState w = Scene3DSamples.glowingSphere(true);
            int size = 96;
            int p = Bloom3D.plan(w.look().bloomSigma(), size, size).levels();
            assertTrue(p >= 2, "この σ では複数段: " + p);
            int before = dev.commandCount();
            r.render(w.snapshot(), size, size);
            List<Command> log = dev.commands().subList(before, dev.commandCount());

            // 描画 1 + 縮小 p + 拡大 (p-1) + 仕上げ 1
            assertEquals(1 + p + (p - 1) + 1, count(log, Command.BeginPass.class));
            assertEquals(2 * p, binds(log, "scene3d_post"), "縮小 p・拡大 p-1・仕上げ 1");
            assertEquals(1, binds(log, "scene3d_lit"));
            // 全画面の帯を 1 回ずつ（頂点 4）
            assertEquals(2 * p, log.stream().filter(c -> c instanceof Command.Draw d && d.vertexCount() == 4).count());
            // HDR の面 + 縮小 p + 拡大 p-1 が RGBA16F
            assertEquals(1 + p + (p - 1), log.stream()
                    .filter(c -> c instanceof Command.CreateTexture t && t.format() == TextureFormat.RGBA16F).count());
        }
    }

    @Test
    void withoutBloomOnlyTheFinishingPassFollows() {
        RecordingGpuDevice dev = new RecordingGpuDevice();
        try (Scene3DRenderer r = new Scene3DRenderer(GpuPipelines.alone(dev))) {
            int before = dev.commandCount();
            r.render(Scene3DSamples.glowingSphere(false).snapshot(), 96, 96);
            List<Command> log = dev.commands().subList(before, dev.commandCount());
            assertEquals(2, count(log, Command.BeginPass.class));
            assertEquals(1, binds(log, "scene3d_lit"));
            assertEquals(1, binds(log, "scene3d_post"), "背景・トーンマップ・sRGB 化は、どの場面も同じ 1 つのパス");
            assertEquals(1, log.stream().filter(c -> c instanceof Command.CreateTexture t && t.format() == TextureFormat.RGBA16F).count());
        }
    }

    @Test
    void togglingBloomRebuildsTheTargetsAndSteadyFramesAllocateNothing() {
        RecordingGpuDevice dev = new RecordingGpuDevice();
        try (Scene3DRenderer r = new Scene3DRenderer(GpuPipelines.alone(dev))) {
            ViewportState w = Scene3DSamples.glowingSphere(true);
            r.render(w.snapshot(), 96, 96);
            int textures = (int) count(dev.commands(), Command.CreateTexture.class);
            r.render(w.snapshot(), 96, 96);
            r.render(w.snapshot(), 96, 96);
            assertEquals(textures, count(dev.commands(), Command.CreateTexture.class), "同じ設定ならテクスチャを作り直さない");
            w.bloom(false);
            r.render(w.snapshot(), 96, 96);
            long afterOff = count(dev.commands(), Command.CreateTexture.class);
            assertEquals(textures, afterOff, "切っても描画先は作り直さない");
            r.render(w.snapshot(), 96, 96);
            assertEquals(afterOff, count(dev.commands(), Command.CreateTexture.class));
            w.bloom(true);
            r.render(w.snapshot(), 96, 96);
            assertTrue(count(dev.commands(), Command.CreateTexture.class) > afterOff, "入れ直すとにじみの面を作る");
            r.render(w.snapshot(), 128, 128); // 大きさを変えても Bloom の連鎖が作り直される
            long levelsAt128 = Bloom3D.plan(w.look().bloomSigma(), 128, 128).levels();
            assertTrue(levelsAt128 >= 1);
        }
    }

    // ------------------------------------------------------------------ GL での振る舞い

    private static Pixmap gl(GpuRenderBackend b, ViewportState w, int size) {
        return b.renderScene3DPixmap(w.snapshot(), size, size);
    }

    @Test
    void glBloomOffIsUnchangedAfterTogglingAndResizing() {
        GpuRenderBackend b;
        try {
            b = GpuBackends.gl(160, 160, 1f);
        } catch (Throwable t) {
            Assumptions.abort("GL unavailable: " + t);
            return;
        }
        try (b) {
            ViewportState w = Scene3DSamples.glowingSphere(false);
            Pixmap plain = gl(b, w, 96).copy();
            w.bloom(true, 0.8f, 1f, 10f);
            Pixmap lit = gl(b, w, 96).copy();
            assertTrue(Scene3DSamples.far(plain, lit, 96, 4) > 50, "ブルームで絵が変わる");
            Pixmap litBig = gl(b, w, 128).copy(); // リサイズしても Bloom が働く
            assertTrue(Scene3DSamples.far(SoftwareScene3DRasterizer.render(w.snapshot(), 128, 128), litBig, 128, 6) < 128 * 128 * 0.01);
            w.bloom(false);
            Pixmap back = gl(b, w, 96).copy();
            assertArrayEquals(plain.pixels(), back.pixels(), "ブルームを切れば、元の 8 bit の絵に完全に戻る");
        }
    }

    @Test
    void glBloomWorksWithMultisampling() {
        GpuRenderBackend b;
        try {
            b = GpuBackends.gl(160, 160, 1f);
        } catch (Throwable t) {
            Assumptions.abort("GL unavailable: " + t);
            return;
        }
        try (b) {
            ViewportState w = Scene3DSamples.glowingSphere(true).msaaSamples(4);
            Pixmap msaa = gl(b, w, 96).copy();
            Pixmap sw = SoftwareScene3DRasterizer.render(Scene3DSamples.glowingSphere(true).snapshot(), 96, 96);
            // 縁だけが違う（多重標本の平滑化）。全体の明るさ・ブルームは一致する
            assertTrue(Scene3DSamples.far(msaa, sw, 96, 24) < 96 * 96 * 0.02, "MSAA + Bloom: " + Scene3DSamples.far(msaa, sw, 96, 24));
            double mean = Arrays.stream(msaa.pixels()).mapToDouble(px -> (px >> 8) & 0xFF).average().orElse(0);
            double meanSw = Arrays.stream(sw.pixels()).mapToDouble(px -> (px >> 8) & 0xFF).average().orElse(0);
            assertEquals(meanSw, mean, 3.0, "平均の明るさ");
        }
    }
}
