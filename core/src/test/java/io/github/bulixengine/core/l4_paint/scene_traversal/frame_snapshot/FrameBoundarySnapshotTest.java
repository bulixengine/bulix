package io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot;

import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.test_support.page_samples.TestItems;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * BX-139 ③: {@code PaintOffsets} のフレーム境界スナップショット契約と、フレームの値 {@link RenderFrame} の写し（{@link RenderFrame#snapshot}）の
 * 凍結・並行描画（BX-113 前提）を検証する（BX-205 で旧 {@code PaintFrame} を置き換えた）。
 */
class FrameBoundarySnapshotTest {

    private static final class NoDrawBackend implements RenderBackend, AutoCloseable {
        @Override public void render(io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame frame) { }
        @Override public Pixmap pixmap() { return null; }
        @Override public float devicePixelRatio() { return 1f; }
        @Override public void close() {}
    }

    @Test
    void committedFramesHoldImmutableOffsetsIsolatedFromLaterMutations() {
        StandaloneHost view = new StandaloneHost(
                "<style>body{margin:0}#box{position:absolute;left:0;top:0;width:80px;height:80px;background:#369}</style><div id='box'>hi</div>",
                120, 120, FontResolver.FALLBACK);
        try (var backend = new NoDrawBackend()) {
            view.frame(1000, backend, true);
            view.ui().setPaintOffset("box", 15f, 25f);
            view.frame(1016, backend, false);
            RenderFrame frame1 = view.committedFrame();
            assertSame(view.ui().paintOffsets(), frame1.offsets(), "確定したフレームはビューの不変の表を共有する");
            assertEquals(15f, frame1.offsets().dx("box"));

            // 後の変更が確定したフレームに影響しない
            view.ui().setPaintOffset("box", 80f, 90f);
            assertEquals(15f, frame1.offsets().dx("box"));
            assertEquals(25f, frame1.offsets().dy("box"));
            view.ui().clearPaintOffset("box");
            assertEquals(15f, frame1.offsets().dx("box"));
            assertEquals(0f, TestItems.offsets(view.ui()).dx("box"));
            assertSame(frame1, view.committedFrame(), "論理の側がフレームを組むまで確定したフレームは替わらない");
        } finally {
            view.close();
        }
    }

    @Test
    void concurrentLogicUpdatesAndRenderThreadConsumptionNeverTearOrThrow() throws Exception {
        StandaloneHost view = new StandaloneHost(
                "<style>body{margin:0}#box{position:absolute;left:0;top:0;width:20px;height:20px;background:#0f0}</style><div id='box'></div>",
                100, 100, FontResolver.FALLBACK);
        try (var noDraw = new NoDrawBackend();
             SoftwareRenderBackend sw = new SoftwareRenderBackend(100, 100, 1f)) {
            view.frame(1000, noDraw, true);
            AtomicReference<RenderFrame> bus = new AtomicReference<>(view.committedFrame());
            CountDownLatch start = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<?> logic = pool.submit(() -> {
                    start.await();
                    for (int i = 1; i <= 300; i++) {
                        float dx = i % 60;
                        view.ui().setPaintOffset("box", dx, dx * 2f);
                        view.requestFrame(1000L + i, false);
                        bus.set(view.committedFrame());
                    }
                    return null;
                });
                Future<?> render = pool.submit(() -> {
                    start.await();
                    for (int i = 0; i < 300; i++) {
                        RenderFrame f = bus.get();

                        float dx = f.offsets().dx("box");
                        float dy = f.offsets().dy("box");
                        assertEquals(dx * 2f, dy, 0.001f, "dx/dy が別フレームの値と混ざらない");
                        sw.render(f.at(1000L + i));
                    }
                    return null;
                });
                start.countDown();
                logic.get();
                render.get();
            } finally {
                pool.shutdownNow();
            }
        } finally {
            view.close();
        }
    }
}
