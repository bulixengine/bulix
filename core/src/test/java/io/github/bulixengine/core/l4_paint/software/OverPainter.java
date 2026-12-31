package io.github.bulixengine.core.l4_paint.software;

import io.github.bulixengine.core.l4_paint.RenderFrame;
import io.github.bulixengine.core.l5_host.view.TestItem;
import io.github.bulixengine.core.l4_paint.port.GpuSink;
import io.github.bulixengine.core.l4_paint.resource.PaintResources;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import java.util.List;

/**
 * テストの道具: GPU の描画器と同じ形で {@link SceneRasterizer} を回す（図形・層をまず偽の画布 {@link GpuSink} へ渡し、
 * 受け取られなかった図形だけを CPU の画素へ描く。BX-207 で {@code SoftwareRenderBackend#renderOnto} を消した代わり）。
 */
final class OverPainter implements AutoCloseable {
    final SceneRasterizer raster;

    OverPainter(int cssW, int cssH, float dpr) {
        this(cssW, cssH, dpr, new PaintResources());
    }

    OverPainter(int cssW, int cssH, float dpr, PaintResources resources) {
        this.raster = new SceneRasterizer(cssW, cssH, dpr, resources, SceneRasterizer.Switches.DEFAULT);
    }

    /** CPU の画素だけで描く（CPU の描画器と同じ）。 */
    void render(RenderFrame f) {
        raster.paint(raster.prepare(f));
    }

    /** 画布 {@code sink} へ重ねて描く（GPU の描画器と同じ。描画先は塗り直さない。範囲で描かず毎回全面）。 */
    void paintOver(RenderFrame f, GpuSink sink) {
        raster.paintOver(raster.prepare(f), sink, FULL);
    }

    /** 前の画素を残さない描画先（毎回全面で開く。開いても何もしない）。 */
    private static final SceneRasterizer.OverTarget FULL = new SceneRasterizer.OverTarget() {
        @Override public boolean keepsPixels() { return false; }
        @Override public void open(int[] region) { }
    };

    int[] dirtyBounds() { return raster.dirtyBounds(); }

    Pixmap pixmap() { return raster.pixmap(); }

    boolean isRootAllocated() { return raster.isRootAllocated(); }

    @Override
    public void close() { }
}
