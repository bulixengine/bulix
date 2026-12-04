package com.nishiyu.enderframelib.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 計測の道具 {@link PaintSampleCategories}（M3d-10）の分け方: 描画器の {@code render} の中は最も内側のエンジン・LWJGL のフレームで、
 * 外は段で分け、JDK のフレームは呼び手のエンジンのフレームへ入れる。分け方を誤ると M3d-10 の判断（走査と記録の割合）が狂うので固定する。
 */
class PaintSampleCategoriesTest {
    private static final String P = "com.nishiyu.enderframelib.";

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

    private static final String RENDER = P + "core.paint.ProfilingRenderBackend.render";
    private static final String FRAME = P + "common.StandaloneHost.frame";

    @Test
    void insideRenderTheInnermostEngineFrameDecides() {
        assertEquals("paint.traverse", PaintSampleCategories.categoryOf(stack(
                "java.util.ArrayList.get", P + "core.paint.SceneWalker.walk", P + "core.paint.software.SceneRasterizer.paint", RENDER, FRAME)));
        assertEquals("paint.traverse", PaintSampleCategories.categoryOf(stack(
                P + "core.paint.scene.DrawOps.read", P + "core.paint.SceneWalker.walk", RENDER)));
        assertEquals("paint.pose", PaintSampleCategories.categoryOf(stack(
                P + "core.paint.scene.TransformTree.poseOf", P + "core.paint.SceneWalker.walk", RENDER)));
        assertEquals("paint.pose", PaintSampleCategories.categoryOf(stack(
                P + "core.raster.Matrix2D.multiply", P + "core.paint.WalkPoses$Pose.resolve", RENDER)));
        assertEquals("paint.shapes", PaintSampleCategories.categoryOf(stack(
                P + "core.paint.emit.SoftShapes.rect", P + "core.paint.software.SceneRasterizer.paint", RENDER)));
        assertEquals("paint.raster", PaintSampleCategories.categoryOf(stack(
                P + "core.paint.software.CpuRaster.fill", P + "core.paint.SceneWalker.walk", RENDER)));
        assertEquals("paint.raster", PaintSampleCategories.categoryOf(stack(
                P + "core.raster.Pixmap.blend", P + "core.paint.software.CpuRaster.fill", RENDER)));
        assertEquals("paint.gpu-record", PaintSampleCategories.categoryOf(stack(
                P + "core.paint.gpu.RectStream.add", P + "core.paint.SceneWalker.walk", RENDER)));
        assertEquals("paint.gpu-record", PaintSampleCategories.categoryOf(stack(
                P + "core.kernel.gpu.GpuRecords.put", RENDER)));
        assertEquals("paint.gpu-api", PaintSampleCategories.categoryOf(stack(
                "org.lwjgl.opengl.GL11C.nglDrawArrays", P + "core.paint.gl.GlDevice.draw", P + "core.paint.gpu.GpuRenderBackend.render", RENDER)));
        assertEquals("paint.gpu-api", PaintSampleCategories.categoryOf(stack(
                P + "core.kernel.gpu.rhi.GpuFrame.beginPass", RENDER)));
        assertEquals("paint.damage", PaintSampleCategories.categoryOf(stack(
                P + "core.paint.MotionDamage.add", P + "core.paint.software.SceneRasterizer.paint", RENDER)));
        assertEquals("paint.damage", PaintSampleCategories.categoryOf(stack(
                P + "core.paint.SceneDamage$Walk.visit", RENDER)));
    }

    @Test
    void outsideRenderTheStageDecides() {
        assertEquals("box-tree", PaintSampleCategories.categoryOf(stack(P + "core.box.BoxTreeCompiler.compileNode", FRAME)));
        assertEquals("box-tree", PaintSampleCategories.categoryOf(stack(P + "core.css.CssSyntax.parse", FRAME)));
        assertEquals("layout", PaintSampleCategories.categoryOf(stack(P + "core.layout.fragment.FragmentLayout.layout", FRAME)));
        assertEquals("scene", PaintSampleCategories.categoryOf(stack(P + "core.paint.scene.SceneEmitter.emit", FRAME)));
        // 描画の外の時計・ビューの仕事は種類に分けない
        assertEquals("other", PaintSampleCategories.categoryOf(stack("java.lang.Thread.sleep", FRAME)));
        assertEquals("other", PaintSampleCategories.categoryOf(stack(P + "common.EngineView.drain", FRAME)));
    }

    @Test
    void jdkOnlyStacksFallBackToTheEnclosingPhase() {
        assertEquals("paint.other", PaintSampleCategories.categoryOf(stack("java.util.Arrays.fill", RENDER)));
        assertEquals("other", PaintSampleCategories.categoryOf(stack("java.util.Arrays.fill")));
    }

    @Test
    void reportSplitsTheFrameByShare() {
        PaintSampleCategories c = new PaintSampleCategories();
        for (int i = 0; i < 3; i++) c.add(stack(P + "core.paint.SceneWalker.walk", RENDER));
        c.add(stack(P + "core.paint.software.CpuRaster.fill", RENDER));
        c.add(new StackTraceElement[0]); // 空の標本は数えない
        String r = c.report(2.0).replaceAll("[ \t]+", " ");
        assertTrue(r.startsWith("CATEGORIES samples=4 frameMs=2.0000"), r);
        assertTrue(r.contains("CAT paint.traverse 3 75.0% ~1.5000 ms"), r);
        assertTrue(r.contains("CAT paint.raster 1 25.0% ~0.5000 ms"), r);
        assertTrue(r.contains("CAT paint.gpu-api 0 0.0% ~0.0000 ms"), r);
    }
}
