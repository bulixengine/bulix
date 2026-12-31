package io.github.bulixengine.core;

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
    private static final String FRAME = P + "core.l5_host.surface.standalone.StandaloneHost.frame";

    @Test
    void insideRenderTheInnermostEngineFrameDecides() {
        assertEquals("paint.traverse", PaintSampleCategories.categoryOf(stack(
                "java.util.ArrayList.get", P + "core.l4_paint.walk.SceneWalker.walk", P + "core.l4_paint.software.raster.SceneRasterizer.paint", RENDER, FRAME)));
        assertEquals("paint.traverse", PaintSampleCategories.categoryOf(stack(
                P + "core.l4_paint.scene.ops.DrawOps.read", P + "core.l4_paint.walk.SceneWalker.walk", RENDER)));
        assertEquals("paint.pose", PaintSampleCategories.categoryOf(stack(
                P + "core.l4_paint.scene.motion.TransformTree.poseOf", P + "core.l4_paint.walk.SceneWalker.walk", RENDER)));
        assertEquals("paint.pose", PaintSampleCategories.categoryOf(stack(
                P + "core.l1_base.raster.path.Matrix2D.multiply", P + "core.l4_paint.walk.WalkPoses$Pose.resolve", RENDER)));
        assertEquals("paint.shapes", PaintSampleCategories.categoryOf(stack(
                P + "core.l4_paint.emit.SoftShapes.rect", P + "core.l4_paint.software.raster.SceneRasterizer.paint", RENDER)));
        assertEquals("paint.raster", PaintSampleCategories.categoryOf(stack(
                P + "core.l4_paint.software.raster.strip.CpuRaster.fill", P + "core.l4_paint.walk.SceneWalker.walk", RENDER)));
        assertEquals("paint.raster", PaintSampleCategories.categoryOf(stack(
                P + "core.l1_base.raster.Pixmap.blend", P + "core.l4_paint.software.raster.strip.CpuRaster.fill", RENDER)));
        assertEquals("paint.gpu-record", PaintSampleCategories.categoryOf(stack(
                P + "core.l4_paint.gpu.RectStream.add", P + "core.l4_paint.walk.SceneWalker.walk", RENDER)));
        assertEquals("paint.gpu-record", PaintSampleCategories.categoryOf(stack(
                P + "core.l1_base.kernel.gpu.GpuRecords.put", RENDER)));
        assertEquals("paint.gpu-api", PaintSampleCategories.categoryOf(stack(
                "org.lwjgl.opengl.GL11C.nglDrawArrays", P + "gl.GlDevice.draw", P + "core.l4_paint.gpu.GpuRenderBackend.render", RENDER)));
        assertEquals("paint.gpu-api", PaintSampleCategories.categoryOf(stack(
                P + "platform.gpu.GpuFrame.beginPass", RENDER)));
        assertEquals("paint.damage", PaintSampleCategories.categoryOf(stack(
                P + "core.l4_paint.walk.MotionDamage.add", P + "core.l4_paint.software.raster.SceneRasterizer.paint", RENDER)));
        assertEquals("paint.damage", PaintSampleCategories.categoryOf(stack(
                P + "core.l4_paint.walk.damage.SceneDamage$Walk.visit", RENDER)));
    }

    @Test
    void outsideRenderTheStageDecides() {
        assertEquals("box-tree", PaintSampleCategories.categoryOf(stack(P + "core.l2_document.box.BoxTreeCompiler.compileNode", FRAME)));
        assertEquals("box-tree", PaintSampleCategories.categoryOf(stack(P + "core.l2_document.css.syntax.CssSyntax.parse", FRAME)));
        assertEquals("layout", PaintSampleCategories.categoryOf(stack(P + "core.l3_layout.FragmentLayout.layout", FRAME)));
        assertEquals("scene", PaintSampleCategories.categoryOf(stack(P + "core.l4_paint.scene.SceneEmitter.emit", FRAME)));
        // 描画の外の時計・ビューの仕事は種類に分けない
        assertEquals("other", PaintSampleCategories.categoryOf(stack("java.lang.Thread.sleep", FRAME)));
        assertEquals("other", PaintSampleCategories.categoryOf(stack(P + "core.l5_host.view.EngineView.drain", FRAME)));
    }

    @Test
    void jdkOnlyStacksFallBackToTheEnclosingPhase() {
        assertEquals("paint.other", PaintSampleCategories.categoryOf(stack("java.util.Arrays.fill", RENDER)));
        assertEquals("other", PaintSampleCategories.categoryOf(stack("java.util.Arrays.fill")));
    }

    @Test
    void reportSplitsTheFrameByShare() {
        PaintSampleCategories c = new PaintSampleCategories();
        for (int i = 0; i < 3; i++) c.add(stack(P + "core.l4_paint.walk.SceneWalker.walk", RENDER));
        c.add(stack(P + "core.l4_paint.software.raster.strip.CpuRaster.fill", RENDER));
        c.add(new StackTraceElement[0]); // 空の標本は数えない
        String r = c.report(2.0).replaceAll("[ \t]+", " ");
        assertTrue(r.startsWith("CATEGORIES samples=4 frameMs=2.0000"), r);
        assertTrue(r.contains("CAT paint.traverse 3 75.0% ~1.5000 ms"), r);
        assertTrue(r.contains("CAT paint.raster 1 25.0% ~0.5000 ms"), r);
        assertTrue(r.contains("CAT paint.gpu-api 0 0.0% ~0.0000 ms"), r);
    }
}
