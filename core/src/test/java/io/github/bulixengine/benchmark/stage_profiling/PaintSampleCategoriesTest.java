package io.github.bulixengine.benchmark.stage_profiling;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 計測の道具 {@link PaintSampleCategories}（BX-294）の分け方: 描画器の {@code render} の中は最も内側のエンジン・LWJGL のフレームで、
 * 外は段で分け、JDK のフレームは呼び手のエンジンのフレームへ入れる。分け方を誤ると BX-294 の判断（走査と記録の割合）が狂うので固定する。
 */
class PaintSampleCategoriesTest {
    private static final String P = "io.github.bulixengine.";

    /** 最も内側（{@code st[0]}）から並べたスタック。 */
    private static StackTraceElement[] stack(String... classDotMethod) {
        StackTraceElement[] st = new StackTraceElement[classDotMethod.length];
        for (int i = 0; i < st.length; i++) {
            String s = classDotMethod[i];
            int dot = s.lastIndexOf('.');
            st[i] = new StackTraceElement(s.substring(0, dot), s.substring(dot + 1), null, -1);
        }
        return st;
    }

    private static final String RENDER = P + "core.l4_paint.ProfilingRenderBackend.render";
    private static final String FRAME = P + "core.l5_host.view_surface.standalone_view.StandaloneHost.frame";

    @Test
    void insideRenderTheInnermostEngineFrameDecides() {
        assertEquals("paint.traverse", PaintSampleCategories.categoryOf(stack(
                "java.util.ArrayList.get", P + "core.l4_paint.scene_traversal.SceneWalker.walk", P + "core.l4_paint.software_renderer.layer_raster.SceneRasterizer.paint", RENDER, FRAME)));
        assertEquals("paint.traverse", PaintSampleCategories.categoryOf(stack(
                P + "core.l4_paint.scene_building.draw_ops.DrawOps.read", P + "core.l4_paint.scene_traversal.SceneWalker.walk", RENDER)));
        assertEquals("paint.pose", PaintSampleCategories.categoryOf(stack(
                P + "core.l4_paint.scene_building.scroll_and_motion.TransformTree.poseOf", P + "core.l4_paint.scene_traversal.SceneWalker.walk", RENDER)));
        assertEquals("paint.pose", PaintSampleCategories.categoryOf(stack(
                P + "core.l1_base.raster.vector_path.Matrix2D.multiply", P + "core.l4_paint.scene_traversal.WalkPoses$Pose.resolve", RENDER)));
        assertEquals("paint.shapes", PaintSampleCategories.categoryOf(stack(
                P + "core.l4_paint.shape_emission.SoftShapes.rect", P + "core.l4_paint.software_renderer.layer_raster.SceneRasterizer.paint", RENDER)));
        assertEquals("paint.raster", PaintSampleCategories.categoryOf(stack(
                P + "core.l4_paint.software_renderer.layer_raster.strip_raster.CpuRaster.fill", P + "core.l4_paint.scene_traversal.SceneWalker.walk", RENDER)));
        assertEquals("paint.raster", PaintSampleCategories.categoryOf(stack(
                P + "core.l1_base.raster.Pixmap.blend", P + "core.l4_paint.software_renderer.layer_raster.strip_raster.CpuRaster.fill", RENDER)));
        assertEquals("paint.gpu-record", PaintSampleCategories.categoryOf(stack(
                P + "core.l4_paint.gpu_renderer.RectStream.add", P + "core.l4_paint.scene_traversal.SceneWalker.walk", RENDER)));
        assertEquals("paint.gpu-record", PaintSampleCategories.categoryOf(stack(
                P + "core.l1_base.primitives.gpu_buffers.GpuRecords.put", RENDER)));
        assertEquals("paint.gpu-api", PaintSampleCategories.categoryOf(stack(
                "org.lwjgl.opengl.GL11C.nglDrawArrays", P + "gl.GlDevice.draw", P + "core.l4_paint.gpu_renderer.GpuRenderBackend.render", RENDER)));
        assertEquals("paint.gpu-api", PaintSampleCategories.categoryOf(stack(
                P + "platform.gpu.GpuFrame.beginPass", RENDER)));
        assertEquals("paint.damage", PaintSampleCategories.categoryOf(stack(
                P + "core.l4_paint.scene_traversal.MotionDamage.add", P + "core.l4_paint.software_renderer.layer_raster.SceneRasterizer.paint", RENDER)));
        assertEquals("paint.damage", PaintSampleCategories.categoryOf(stack(
                P + "core.l4_paint.scene_traversal.damage_tracking.SceneDamage$Walk.visit", RENDER)));
    }

    @Test
    void outsideRenderTheStageDecides() {
        assertEquals("box-tree", PaintSampleCategories.categoryOf(stack(P + "core.l2_document.box_tree.BoxTreeCompiler.compileNode", FRAME)));
        assertEquals("box-tree", PaintSampleCategories.categoryOf(stack(P + "core.l2_document.css.css_syntax.CssSyntax.parse", FRAME)));
        assertEquals("layout", PaintSampleCategories.categoryOf(stack(P + "core.l3_layout.FragmentLayout.layout", FRAME)));
        assertEquals("scene", PaintSampleCategories.categoryOf(stack(P + "core.l4_paint.scene_building.SceneEmitter.emit", FRAME)));
        // 描画の外の時計・ビューの仕事は種類に分けない
        assertEquals("other", PaintSampleCategories.categoryOf(stack("java.lang.Thread.sleep", FRAME)));
        assertEquals("other", PaintSampleCategories.categoryOf(stack(P + "core.l5_host.live_view.EngineView.drain", FRAME)));
    }

    @Test
    void jdkOnlyStacksFallBackToTheEnclosingPhase() {
        assertEquals("paint.other", PaintSampleCategories.categoryOf(stack("java.util.Arrays.fill", RENDER)));
        assertEquals("other", PaintSampleCategories.categoryOf(stack("java.util.Arrays.fill")));
    }

    @Test
    void reportSplitsTheFrameByShare() {
        PaintSampleCategories c = new PaintSampleCategories();
        for (int i = 0; i < 3; i++) c.add(stack(P + "core.l4_paint.scene_traversal.SceneWalker.walk", RENDER));
        c.add(stack(P + "core.l4_paint.software_renderer.layer_raster.strip_raster.CpuRaster.fill", RENDER));
        c.add(new StackTraceElement[0]); // 空の標本は数えない
        String r = c.report(2.0).replaceAll("[ \t]+", " ");
        assertTrue(r.startsWith("CATEGORIES samples=4 frameMs=2.0000"), r);
        assertTrue(r.contains("CAT paint.traverse 3 75.0% ~1.5000 ms"), r);
        assertTrue(r.contains("CAT paint.raster 1 25.0% ~0.5000 ms"), r);
        assertTrue(r.contains("CAT paint.gpu-api 0 0.0% ~0.0000 ms"), r);
    }
}
