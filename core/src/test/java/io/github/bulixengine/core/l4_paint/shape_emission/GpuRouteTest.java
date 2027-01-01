package io.github.bulixengine.core.l4_paint.shape_emission;

import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.OverPainter;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l4_paint.shape_emission.GpuRoute;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l4_paint.renderer_ports.GpuClip;
import io.github.bulixengine.core.l4_paint.renderer_ports.GpuSink;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

/** Phase A-2 最終: バックエンドが {@code GpuSink} を保持せず、{@link GpuRoute} だけが向き先を持つ。 */
class GpuRouteTest {

    private static final class NullSink implements GpuSink {
        @Override
        public boolean fillRoundRect(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry,
                                     int argb, GpuClip[] clips, float opacity) { return false; }

        @Override
        public boolean strokeRoundBorder(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry,
                                         float ix0, float iy0, float ix1, float iy1, float[] irx, float[] iry, boolean innerEmpty,
                                         int[] colors, float[] widths, GpuClip[] clips, float opacity) { return false; }
    }

    @Test
    void routeFollowsCpuLayerNesting() {
        GpuSink gpu = new NullSink();
        GpuRoute r = new GpuRoute();
        assertNull(r.current());
        r.begin(gpu);
        assertSame(gpu, r.current());
        r.enterCpuLayer();
        assertNull(r.current(), "CPU の層の中は CPU が描く");
        assertSame(gpu, r.root(), "根の先は残る");
        r.leaveCpuLayer(true);
        assertNull(r.current(), "外にまだ CPU の層があるなら CPU のまま");
        r.leaveCpuLayer(false);
        assertSame(gpu, r.current(), "最後の CPU の層を閉じたら根の先へ戻る");
        r.end();
        assertNull(r.current());
        assertNull(r.root());
    }

    @Test
    void renderingWithAndWithoutSinkGivesSamePixelsWhenSinkRefusesEverything() {
        String html = "<html><body style='margin:0'><div style='width:40px;height:20px;background:#36c;border-radius:6px;opacity:.6'>"
                + "<div style='width:20px;height:10px;background:#c33'></div></div></body></html>";
        io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame items = TestItems.sceneFrame(html, 80, 60);
        int[] a, b;
        try (OverPainter s = new OverPainter(80, 60, 1f)) {
            s.render(items.at(0));
            a = s.pixmap().pixels().clone();
        }
        try (OverPainter s = new OverPainter(80, 60, 1f)) {
            s.paintOver(items.at(0), new NullSink());
            b = s.pixmap().pixels().clone();
        }
        assertArrayEquals(a, b);
    }
}
