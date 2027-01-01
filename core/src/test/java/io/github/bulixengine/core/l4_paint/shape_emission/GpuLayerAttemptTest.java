package io.github.bulixengine.core.l4_paint.shape_emission;

import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.OverPainter;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l4_paint.shape_emission.GpuLayerAttempt;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.BlendMode;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.FilterOp;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker.Group;
import io.github.bulixengine.core.l4_paint.renderer_ports.GpuClip;
import io.github.bulixengine.core.l4_paint.renderer_ports.GpuSink;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Phase A-2 最終: 層（グループ・マスク）の GPU 問い合わせを {@link GpuLayerAttempt} へ集約した後の挙動。 */
class GpuLayerAttemptTest {

    private static final class LayerSink implements GpuSink {
        final boolean accept;
        int begins, ends, masks, endMasks;
        float opacity = -1;
        BlendMode blend;
        boolean sawExtras;

        LayerSink(boolean accept) { this.accept = accept; }

        @Override
        public boolean fillRoundRect(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry,
                                     int argb, GpuClip[] clips, float opacity) { return false; }

        @Override
        public boolean strokeRoundBorder(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry,
                                         float ix0, float iy0, float ix1, float iy1, float[] irx, float[] iry, boolean innerEmpty,
                                         int[] colors, float[] widths, GpuClip[] clips, float opacity) { return false; }

        @Override
        public boolean beginGroup(float opacity, List<FilterOp> filters, double[] map, boolean masked, boolean maskLuminance,
                                  BlendMode blend, GroupExtras extras) {
            begins++; this.opacity = opacity; this.blend = blend; sawExtras |= extras != null;
            return accept;
        }

        @Override public void endGroup() { ends++; }
        @Override public boolean beginMask() { masks++; return accept; }
        @Override public void endMask() { endMasks++; }
    }

    private static Group group(float opacity, LayerSpec spec) {
        return new Group(1, 0, 0, opacity, spec, new double[]{1, 0, 0, 1}, false, Matrix2D.IDENTITY, null, true);
    }

    @Test
    void noSinkMeansNothingIsHeldOnTheGpu() {
        Group g = group(0.5f, null);
        assertFalse(GpuLayerAttempt.beginGroup(null, g, null));
        assertFalse(GpuLayerAttempt.beginMask(null));
    }

    @Test
    void groupDetailsReachTheSinkAndAnswerIsPassedBack() {
        LayerSink no = new LayerSink(false), yes = new LayerSink(true);
        Group g = group(0.25f, null);
        assertFalse(GpuLayerAttempt.beginGroup(no, g, null));
        assertTrue(GpuLayerAttempt.beginGroup(yes, g, null));
        assertEquals(0.25f, yes.opacity);
        assertEquals(BlendMode.NORMAL, yes.blend, "spec がなければ通常の混合");
        assertFalse(yes.sawExtras, "クリップも backdrop もなければ extras なし");
        assertFalse(GpuLayerAttempt.beginMask(no));
        assertTrue(GpuLayerAttempt.beginMask(yes));
    }

    @Test
    void endRoutesToGroupOrMask() {
        LayerSink s = new LayerSink(true);
        GpuLayerAttempt.end(s, false);
        GpuLayerAttempt.end(s, true);
        GpuLayerAttempt.end(s, true);
        assertEquals(1, s.ends);
        assertEquals(2, s.endMasks);
    }

    private static final String BLUR = "<html><body style=\"margin:0\"><div style=\"width:40px;height:20px;background:#f00;"
            + "filter:blur(2px)\"></div></body></html>";
    private static final String OPACITY = "<html><body style=\"margin:0\"><div style=\"width:40px;height:20px;opacity:.5\">"
            + "<div style=\"width:30px;height:10px;background:#00f\"></div><div style=\"width:30px;height:10px;"
            + "background:#0c0;margin-top:-5px\"></div></div></body></html>";

    private static int[] cpu(String html, GpuSink sink) {
        io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame items = TestItems.sceneFrame(html, 80, 60);
        try (OverPainter b = new OverPainter(80, 60, 1f)) {
            if (sink == null) b.render(items.at(0)); else b.paintOver(items.at(0), sink);
            return b.pixmap().pixels().clone();
        }
    }

    @Test
    void acceptedLayersAreOpenedAndClosedInBalance() {
        for (String html : new String[]{BLUR, OPACITY}) {
            LayerSink s = new LayerSink(true);
            io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame items = TestItems.sceneFrame(html, 80, 60);
            try (OverPainter b = new OverPainter(80, 60, 1f)) {
                b.paintOver(items.at(0), s);
            }
            assertTrue(s.begins >= 1, "層が GPU へ聞かれる: " + html);
            assertEquals(s.begins, s.ends, "開いた数だけ閉じる: " + html);
        }
    }

    @Test
    void refusedLayersFallBackToTheSamePixelsAsNoSink() {
        for (String html : new String[]{BLUR, OPACITY}) {
            LayerSink s = new LayerSink(false);
            int[] with = cpu(html, s);
            assertTrue(s.begins >= 1, html);
            assertEquals(0, s.ends, "断られた層は GPU に閉じさせない: " + html);
            assertArrayEquals(cpu(html, null), with, html);
        }
    }
}
