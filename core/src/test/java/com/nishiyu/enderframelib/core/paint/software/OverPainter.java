package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.RenderFrame;
import com.nishiyu.enderframelib.common.TestItem;
import com.nishiyu.enderframelib.core.paint.port.GpuSink;
import com.nishiyu.enderframelib.core.paint.resource.PaintResources;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import java.util.List;

/**
 * テストの道具: GPU の描画器と同じ形で {@link SceneRasterizer} を回す（図形・層をまず偽の画布 {@link GpuSink} へ渡し、
 * 受け取られなかった図形だけを CPU の画素へ描く。M3b-4.28 で {@code SoftwareRenderBackend#renderOnto} を消した代わり）。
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
