package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.CssAnimator;
import com.nishiyu.enderframelib.core.paint.RenderFrame;
import com.nishiyu.enderframelib.core.paint.model.DisplayItem;
import com.nishiyu.enderframelib.core.paint.port.GpuSink;
import com.nishiyu.enderframelib.core.paint.resource.PaintResources;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * テストの道具: GPU の描画器と同じ形で {@link SceneRasterizer} を回す（図形・層をまず偽の画布 {@link GpuSink} へ渡し、
 * 受け取られなかった図形だけを CPU の画素へ描く。M3b-4.28 で {@code SoftwareRenderBackend#renderOnto} を消した代わり）。
 */
final class OverPainter implements AutoCloseable {
    private static final AtomicInteger SESSIONS = new AtomicInteger();

    private final String session = "over-" + SESSIONS.incrementAndGet();
    final SceneRasterizer raster;

    OverPainter(int cssW, int cssH, float dpr) {
        this.raster = new SceneRasterizer(cssW, cssH, dpr, session, new PaintResources(), SceneRasterizer.Switches.DEFAULT);
    }

    /** CPU の画素だけで描く（CPU の描画器と同じ）。 */
    void render(RenderFrame f) {
        raster.paint(raster.prepare(f));
    }

    /** 画布 {@code sink} へ重ねて描く（GPU の描画器と同じ。描画先は塗り直さない）。 */
    void paintOver(List<DisplayItem> items, long nowMs, GpuSink sink) {
        raster.paintOver(raster.prepare(RenderFrame.of(items, nowMs)), sink, false);
    }

    int[] dirtyBounds() { return raster.dirtyBounds(); }

    Pixmap pixmap() { return raster.pixmap(); }

    boolean isRootAllocated() { return raster.isRootAllocated(); }

    @Override
    public void close() { CssAnimator.clearSession(session); }
}
